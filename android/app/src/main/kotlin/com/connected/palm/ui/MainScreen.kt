package com.connected.palm.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.EnrolledUser
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmZone
import com.connected.palm.ui.theme.Adjust
import com.connected.palm.ui.theme.Danger
import com.connected.palm.ui.theme.Good
import com.connected.palm.ui.theme.Idle
import android.widget.ImageView
import android.graphics.Bitmap

private fun PalmPosition.brush(): Color = when (this) {
    PalmPosition.Good -> Good
    PalmPosition.TooClose, PalmPosition.TooFar -> Adjust
    PalmPosition.None -> Idle
}

private fun PalmPosition.action(): String = when (this) {
    PalmPosition.None -> ""
    PalmPosition.TooClose -> "RAISE"
    PalmPosition.TooFar -> "LOWER"
    PalmPosition.Good -> "HOLD STILL"
}

private fun PalmPosition.guidance(): String = when (this) {
    PalmPosition.None -> "Hold your palm flat over the sensor."
    PalmPosition.TooClose -> "Too close — raise your palm."
    PalmPosition.TooFar -> "Too far — lower your palm."
    PalmPosition.Good -> "In position — hold still."
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: PalmViewModel = viewModel()) {
    Scaffold(
        topBar = { TopAppBar(title = { Text("ConnectEd — Palm Vein") }) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ScannerStatusCard(vm) }
            item { PositionCard(vm) }
            item { PreviewCard(vm) }
            item { EnrollRow(vm) }
            if (vm.resultText.isNotEmpty()) item { ResultBanner(vm) }
            item {
                Text(
                    "Enrolled · ${vm.users.size}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            items(vm.users, key = { it.userId }) { user -> UserRow(user, vm) }
            if (vm.users.isNotEmpty()) {
                item {
                    OutlinedButton(onClick = { vm.clearAll() }) { Text("Clear all") }
                }
            }
            item { ActivityLogCard(vm) }
        }
    }
}

@Composable
private fun ScannerStatusCard(vm: PalmViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("SCANNER", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(vm.deviceState.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "SDK ${vm.sdkVersion.ifBlank { "—" }}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.connect() }, enabled = !vm.isConnected) { Text("Connect") }
                OutlinedButton(onClick = { vm.disconnect() }, enabled = vm.isConnected) { Text("Disconnect") }
            }
        }
    }
}

@Composable
private fun PositionCard(vm: PalmViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            DistanceMeter(vm.distanceMm, vm.palmPosition, Modifier.width(56.dp).height(180.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    if (vm.distanceMm > 0) "${vm.distanceMm.toInt()} mm" else "— —",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                val action = vm.palmPosition.action()
                if (action.isNotEmpty()) {
                    Text(action, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = vm.palmPosition.brush())
                }
                Text(vm.palmPosition.guidance(), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun DistanceMeter(distanceMm: Float, position: PalmPosition, modifier: Modifier = Modifier) {
    val fraction = PalmZone.fraction(distanceMm)
    val dotColor = position.brush()
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val trackColor = Color(0x20808080)
            val zoneColor = Color(0x332F9E44)
            drawRoundRect(color = trackColor, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width / 2))

            val bandBottom = size.height * (1f - PalmZone.goodBandBottomFraction)
            val bandTop = size.height * (1f - (PalmZone.goodBandBottomFraction + PalmZone.goodBandHeightFraction))
            drawRoundRect(
                color = zoneColor,
                topLeft = Offset(0f, bandTop),
                size = androidx.compose.ui.geometry.Size(size.width, bandBottom - bandTop),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
            )

            val dotY = size.height * (1f - fraction)
            drawLine(dotColor, Offset(0f, dotY), Offset(size.width, dotY), strokeWidth = 4.dp.toPx())
            drawCircle(dotColor, radius = 8.dp.toPx(), center = Offset(size.width / 2, dotY))
        }
    }
}

@Composable
private fun PreviewCard(vm: PalmViewModel) {
    val borderColor = vm.palmPosition.brush()
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFF0B0B0D))) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(480f / 640f)
                .border(3.dp, borderColor, RoundedCornerShape(12.dp))
                .clip(RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = vm.previewBitmap
            if (bmp != null) {
                BitmapView(bmp, Modifier.fillMaxSize())
            } else {
                Text("No signal", color = Color.White.copy(alpha = 0.35f))
            }

            if (vm.isBusy) {
                CircularProgressIndicator(color = Color.White)
            }

            PositionCue(vm.palmPosition)
        }
    }
}

/** Cheap AndroidView bridge for a plain Bitmap (avoids re-wrapping into ImageBitmap every frame). */
@Composable
private fun BitmapView(bitmap: Bitmap, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
        update = { it.setImageBitmap(bitmap) },
    )
}

@Composable
private fun BoxScope.PositionCue(position: PalmPosition) {
    when (position) {
        PalmPosition.TooClose -> CueBubble(Icons.Filled.KeyboardArrowUp, "RAISE YOUR PALM", Alignment.TopCenter, Adjust)
        PalmPosition.TooFar -> CueBubble(Icons.Filled.KeyboardArrowDown, "LOWER YOUR PALM", Alignment.BottomCenter, Adjust)
        PalmPosition.Good -> HoldStillCue()
        PalmPosition.None -> CueBubble(null, "Hold your palm flat over the sensor", Alignment.Center, Color.White)
    }
}

@Composable
private fun BoxScope.CueBubble(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    text: String,
    align: Alignment,
    accent: Color,
) {
    Row(
        Modifier
            .align(align)
            .padding(16.dp)
            .background(Color(0xCC1A1A1A), RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = accent)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BoxScope.HoldStillCue() {
    val transition = rememberInfiniteTransition(label = "hold-pulse")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "scale",
    )
    Row(
        Modifier
            .align(Alignment.Center)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .background(Color(0xCC0F3D1B), RoundedCornerShape(12.dp))
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("HOLD STILL", color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EnrollRow(vm: PalmViewModel) {
    var name by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name to enrol") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = { vm.enroll(name); name = "" },
                enabled = vm.canEnrol && name.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (vm.isBusy) "Enrolling…" else "Enrol palm")
            }
        }
    }
}

@Composable
private fun ResultBanner(vm: PalmViewModel) {
    val color = when (vm.resultKind) {
        ResultKind.Success -> Good
        ResultKind.Failure -> Danger
        ResultKind.Info -> MaterialTheme.colorScheme.primary
        ResultKind.None -> Color.Transparent
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(color, RoundedCornerShape(8.dp))
            .padding(14.dp),
    ) {
        Text(vm.resultText, color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun UserRow(user: EnrolledUser, vm: PalmViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(user.name, fontWeight = FontWeight.SemiBold)
                Text(
                    "enrolled ${user.createdLocal}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.deleteUser(user) }) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete ${user.name}")
            }
        }
    }
}

@Composable
private fun ActivityLogCard(vm: PalmViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Activity", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(4.dp))
            Column(Modifier.height(160.dp)) {
                vm.activityLog.take(30).forEach { line ->
                    Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
            }
        }
    }
}
