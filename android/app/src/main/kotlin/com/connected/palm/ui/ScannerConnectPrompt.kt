package com.connected.palm.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.FrontHand
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.ui.theme.Danger

/**
 * Shared instructional prompt for the three "no live scanner yet" states of [PalmDeviceState]
 * -- Connecting, Disconnected, Faulted -- shown on both the Attendance tab's `ScannerVisual`
 * (MainScreen.kt) and New Enrol's Details step (EnrolScreen.kt).
 *
 * Exists because `PalmScanner.start()` (see Palm Scanner.kt) sets state to Connecting and then
 * waits indefinitely for a USB-OTG device-arrived + permission event -- there is no timeout. With
 * no physical PV915 plugged in via a USB-OTG adapter (common during UI-only testing, only the
 * phone-to-PC debug cable attached), the app sits in Connecting forever. Before this, both
 * screens either hid the problem entirely (EnrolScreen's old `ScannerNotReadyCard` only showed
 * for `!isConnected`, and `isConnected` is true during Connecting) or actively lied about it
 * (MainScreen's `ScannerVisual` fell into its ready-state `else` branch during Connecting,
 * showing "Hold palm over sensor" as if a scanner were present). Each state below gets distinct,
 * honest copy -- never collapsed into one generic "not connected" message -- per the actual
 * teacher confusion this was built to fix.
 *
 * [asCard] switches only the chrome, not the copy/logic: `true` (New Enrol's Details step) draws
 * the same bordered "surface" card convention already used by the other Details-step cards in
 * EnrolScreen.kt. `false` (Attendance tab's `ScannerVisual`) renders bare, tuned to sit directly
 * on that box's solid `primaryContainer` background exactly like the pre-existing "Scanner
 * Unplugged" treatment did -- wrapping a second bordered card inside that already-colored,
 * fixed-aspect-ratio box would both look like a card-in-a-card and risk clipping against the
 * box's fixed height.
 */
@Composable
fun ScannerConnectPrompt(
    state: PalmDeviceState,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
    asCard: Boolean = true,
) {
    val isFault = state == PalmDeviceState.Faulted
    val isConnecting = state == PalmDeviceState.Connecting

    val title = when (state) {
        PalmDeviceState.Connecting -> "Looking for the palm scanner…"
        PalmDeviceState.Faulted -> "Scanner connection failed"
        else -> "Scanner not connected"
    }
    val body = when (state) {
        PalmDeviceState.Connecting ->
            "Plug the USB-OTG adapter into your phone's charging port, then connect the palm scanner to it."
        PalmDeviceState.Faulted ->
            "Check the USB-OTG cable is firmly connected, then try again."
        else ->
            "Plug the USB-OTG adapter into your phone, then connect the palm scanner. Tap Connect once it's plugged in."
    }
    val buttonLabel = if (isFault) "Reconnect" else "Connect"

    val titleColor = if (asCard) MaterialTheme.colorScheme.onSurface else Color.White
    val bodyColor = if (asCard) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.85f)
    val chainTint = if (asCard) MaterialTheme.colorScheme.onSurfaceVariant else Color.White

    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isFault) {
                Icon(Icons.Filled.Warning, contentDescription = null, tint = Danger, modifier = Modifier.size(28.dp))
            } else {
                ConnectIconChain(pulsing = isConnecting, tint = chainTint)
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = if (isFault) Danger else titleColor,
                textAlign = TextAlign.Center,
            )
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = bodyColor,
                textAlign = TextAlign.Center,
            )
            if (!isConnecting) {
                Button(
                    onClick = onConnect,
                    shape = MaterialTheme.shapes.small,
                    colors = if (asCard) {
                        ButtonDefaults.buttonColors()
                    } else {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(buttonLabel) }
            }
        }
    }

    if (asCard) {
        Card(
            modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(2.dp, if (isFault) Danger else MaterialTheme.colorScheme.outline),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) { content() }
    } else {
        Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

/**
 * Phone -> USB-OTG cable -> scanner, in icons: reads left-to-right as "your phone, plugged
 * through a USB connector, into the palm scanner" ([Icons.Filled.FrontHand] is the same icon this
 * app already uses elsewhere to mean "the palm scanner", e.g. `ScannerNotReadyCard`/`CaptureRing`
 * in EnrolScreen.kt). While [pulsing] (the Connecting state, actively searching), the connector
 * icon breathes using the same `rememberInfiniteTransition`/`animateFloat` pulse pattern
 * `HoldStillCue` already uses in MainScreen.kt, for a consistent animation vocabulary rather than
 * a new one -- honest that the app is actively looking, not stuck.
 */
@Composable
private fun ConnectIconChain(pulsing: Boolean, tint: Color) {
    val transition = rememberInfiniteTransition(label = "scanner-connect-pulse")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (pulsing) 1.25f else 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "scale",
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Filled.PhoneAndroid, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = tint.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
        Icon(
            Icons.Filled.Usb,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(22.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale },
        )
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = tint.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
        Icon(Icons.Filled.FrontHand, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
    }
}
