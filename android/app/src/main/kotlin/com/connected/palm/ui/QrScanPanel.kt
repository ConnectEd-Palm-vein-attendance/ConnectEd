package com.connected.palm.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

// Implements: FR-03 (QR identification fallback) -- the camera view that replaces the palm
// scanner zone on the Attendance tab. It only hands decoded text to [onCode]; resolving it to a
// learner (active class only), the tones and the mark all live in SessionViewModel.onQrScan.

private enum class CameraPermission { Granted, NotAsked, Denied }

/**
 * Camera permission gate + live QR preview. No camera frame is stored or sent anywhere; the
 * analyzer reads QR codes only and passes the text on. [onCode] may fire on every frame while a
 * card is held in view -- debouncing is the ViewModel's job.
 */
@Composable
fun QrScanPanel(onCode: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    fun current() =
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            CameraPermission.Granted else CameraPermission.NotAsked
    var permission by remember { mutableStateOf(current()) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permission = if (granted) CameraPermission.Granted else CameraPermission.Denied
    }
    // Coming back from system Settings after granting it there.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && current() == CameraPermission.Granted) permission = CameraPermission.Granted
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (permission) {
            CameraPermission.Granted -> {
                QrCameraPreview(onCode)
                Text(
                    "Hold the learner's QR card in the frame.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            else -> PermissionPrompt(
                denied = permission == CameraPermission.Denied,
                onAllow = { launcher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                },
            )
        }
        OutlinedButton(
            onClick = onClose,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text("Back to palm scanner") }
    }
}

@Composable
private fun PermissionPrompt(denied: Boolean, onAllow: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            if (denied) "Camera access is off" else "Camera needed for QR cards",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            if (denied) {
                "Without the camera, QR cards can't be scanned. Palm and manual roll call still work. " +
                    "You can allow the camera again, or turn it on in Settings."
            } else {
                "ConnectEd uses the camera only to read the QR code on a learner's card. " +
                    "Nothing is photographed or saved."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAllow, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (denied) "Try again" else "Allow camera")
        }
        if (denied) {
            OutlinedButton(onClick = onOpenSettings, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("Open Settings")
            }
        }
    }
}

@Composable
private fun QrCameraPreview(onCode: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // Always call the latest lambda without rebinding the camera when it changes.
    val latestOnCode by rememberUpdatedState(onCode)
    var cameraError by remember { mutableStateOf<String?>(null) }

    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }

    // The executor and scanner are created INSIDE the effect and keyed with the lifecycle owner, so
    // they are torn down together with the camera binding and a new owner always gets fresh ones
    // (never a shut-down executor / closed scanner). `disposed` stops a provider callback that
    // arrives after dispose from binding a camera nobody will unbind.
    DisposableEffect(lifecycleOwner) {
        var disposed = false
        val analysisExecutor = Executors.newSingleThreadExecutor()
        // Bundled model, QR only (a narrower format set is faster and gives fewer false reads).
        val scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        )
        var analysisUseCase: ImageAnalysis? = null
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        providerFuture.addListener({
            if (disposed) return@addListener
            try {
                val p = providerFuture.get()
                if (disposed) return@addListener
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { a ->
                        a.setAnalyzer(analysisExecutor) { proxy ->
                            if (disposed) proxy.close()
                            else analyze(scanner, proxy) { code -> previewView.post { if (!disposed) latestOnCode(code) } }
                        }
                    }
                analysisUseCase = analysis
                p.unbindAll()
                p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                cameraError = null
            } catch (e: Exception) {
                cameraError = "Couldn't start the camera. Go back to the palm scanner and try again."
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            disposed = true
            providerFuture.cancel(false) // no-op if it already completed
            analysisUseCase?.clearAnalyzer()
            provider?.unbindAll()
            analysisExecutor.shutdown()
            scanner.close()
        }
    }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.inverseSurface),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        cameraError?.let {
            Text(it, color = MaterialTheme.colorScheme.inverseOnSurface, textAlign = TextAlign.Center, modifier = Modifier.padding(16.dp))
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun analyze(scanner: BarcodeScanner, proxy: ImageProxy, onCode: (String) -> Unit) {
    val media = proxy.image
    if (media == null) {
        proxy.close()
        return
    }
    val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
    try {
        scanner.process(input)
            .addOnSuccessListener { codes -> codes.firstNotNullOfOrNull { it.rawValue }?.let(onCode) }
            .addOnCompleteListener { proxy.close() }
    } catch (e: Exception) {
        // Scanner already closed (panel left while a frame was in flight): drop the frame.
        proxy.close()
    }
}
