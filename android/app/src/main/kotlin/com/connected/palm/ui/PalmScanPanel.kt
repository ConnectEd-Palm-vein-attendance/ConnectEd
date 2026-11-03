package com.connected.palm.ui

import android.graphics.Bitmap
import android.widget.ImageView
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FrontHand
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmScanner
import com.connected.palm.palm.PalmZone
import com.connected.palm.ui.theme.Adjust
import com.connected.palm.ui.theme.Good
import com.connected.palm.ui.theme.Idle
import kotlin.math.roundToInt

/*
 * The gamified scan pieces, shared by every place a palm is scanned: New Enrol and the teacher
 * palm-setup step (capture mode: real 5-capture progress) and teacher unlock + the Attendance tab
 * (identify mode: no capture count exists, so none is shown). Each composable's doc says what is
 * driven by real PalmViewModel/SDK state and what is decorative.
 */

/** Real, derived from [PalmZone]'s calibration constants (mm -> cm), same conversion
 *  AttendanceScreen's idle-state copy uses -- not copied literally from the Stitch mock's
 *  "10-15 cm" placeholder text. */
@Composable
internal fun TargetZoneBadge() {
    Row(
        Modifier.clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.TrackChanges, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            "Target Zone: ${(PalmZone.GOOD_MIN_MM / 10).toInt()}–${(PalmZone.GOOD_MAX_MM / 10).toInt()} cm",
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/** Real: [PalmViewModel.enrollCaptures] out of [PalmScanner.ENROLL_CAPTURES_TOTAL], not a
 *  fabricated star count -- see this file's top-level doc comment. */
@Composable
internal fun CapturesBadge(captures: Int) {
    Row(
        Modifier.clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            "$captures/${PalmScanner.ENROLL_CAPTURES_TOTAL} Captures",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Revives the vertical "raise/lower/hold still" distance gauge that lived on the Attendance
 *  tab before its Stitch rebuild (`DistanceMeter` in the pre-restructure MainScreen.kt) --
 *  driven by the same live [PalmViewModel.distanceMm]/[PalmViewModel.palmPosition] the
 *  Attendance tab's own scanner cues use. Real and live during enrolment too: PalmScanner's
 *  `apiListener` is registered once in `openDevice()` and never swapped out for a quieter one
 *  during `startEnroll()` (see the "temporarily takes over that same stream" doc comment on
 *  PalmScanner), and PalmViewModel's `tracking`/`frame` subscriptions in its `init` block are
 *  unconditional -- not gated on `deviceState == Enrolling`. Not verified against physical
 *  hardware in this pass; if a real device shows onDistance() actually going quiet mid-enrol,
 *  this gauge will just look frozen rather than lie, since it always reflects the same
 *  `vm.distanceMm` the rest of the app trusts. */
@Composable
internal fun TargetZoneGauge(distanceMm: Float, position: PalmPosition, modifier: Modifier = Modifier) {
    val dotColor = when (position) {
        PalmPosition.Good -> Good
        PalmPosition.TooClose, PalmPosition.TooFar -> Adjust
        PalmPosition.None -> Idle
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val zoneColor = Good.copy(alpha = 0.25f)
    Column(
        modifier
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Text("Too high", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)

        Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 4.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(color = trackColor, cornerRadius = CornerRadius(size.width / 2))
                val bandBottom = size.height * (1f - PalmZone.goodBandBottomFraction)
                val bandTop = size.height * (1f - (PalmZone.goodBandBottomFraction + PalmZone.goodBandHeightFraction))
                drawRoundRect(
                    color = zoneColor,
                    topLeft = Offset(0f, bandTop),
                    size = Size(size.width, bandBottom - bandTop),
                    cornerRadius = CornerRadius(6.dp.toPx()),
                )
                val fraction = PalmZone.fraction(distanceMm)
                val dotY = size.height * (1f - fraction)
                drawCircle(dotColor, radius = 6.dp.toPx(), center = Offset(size.width / 2, dotY))
            }
        }

        Text("Too low", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
    }
}

/** The Stitch mock's radial SVG progress ring, redrawn with Canvas -- fraction is real
 *  ([PalmViewModel.enrollCaptures] / [PalmScanner.ENROLL_CAPTURES_TOTAL]), not a timer. */
@Composable
internal fun CaptureRing(fraction: Float, modifier: Modifier = Modifier) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
            drawArc(trackColor, startAngle = -90f, sweepAngle = 360f, useCenter = false, style = stroke)
            drawArc(Good, startAngle = -90f, sweepAngle = 360f * fraction.coerceIn(0f, 1f), useCenter = false, style = stroke)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.FrontHand, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    "${(fraction.coerceIn(0f, 1f) * 100).roundToInt()}% Scanned",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

/** Same real [PalmPosition] the Attendance tab's scanner cues use (see `PositionCue` in
 *  MainScreen.kt), just Stitch-flavoured copy -- not a duplicate data source. */
@Composable
internal fun PositionFeedbackPill(position: PalmPosition, distanceMm: Float) {
    val (bg, fg, text) = when (position) {
        PalmPosition.Good -> Triple(Good, Color.White, "Just Right! 🎯 ${(distanceMm / 10).roundToInt()}cm")
        PalmPosition.TooClose -> Triple(Adjust, Color.White, "Raise your palm a little")
        PalmPosition.TooFar -> Triple(Adjust, Color.White, "Lower your palm a little")
        PalmPosition.None -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, "Hold your palm flat over the sensor")
    }
    Row(
        Modifier.clip(MaterialTheme.shapes.extraLarge).background(bg).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

/** 5 real captures (see [PalmScanner.ENROLL_CAPTURES_TOTAL]), not the Stitch mock's 3 fake
 *  passes -- each dot fills in only once [PalmViewModel.enrollCaptures] genuinely reaches it. */
@Composable
internal fun CaptureDotsRow(captures: Int, total: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            for (i in 1..total) {
                val (bg, content) = when {
                    i <= captures -> Good to "done"
                    i == captures + 1 -> Adjust to "current"
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh to "pending"
                }
                Box(Modifier.size(26.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
                    if (content == "done") {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    } else {
                        Text(
                            "$i",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (content == "current") Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        Text(
            "Capture ${captures.coerceAtMost(total)} of $total",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

/** Purely decorative, matches the Stitch mock's tip chips 1:1 -- static coaching copy, no data
 *  behind it (see this file's top doc comment). */
@Composable
internal fun TipChipsRow() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        listOf("🖐️ Spread fingers gently", "🍃 Flat like a leaf").forEach { tip ->
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(tip, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}


/** Cheap AndroidView bridge for a plain Bitmap (avoids re-wrapping into ImageBitmap every frame). */
@Composable
internal fun BitmapView(bitmap: Bitmap, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
        update = { it.setImageBitmap(bitmap) },
    )
}

/**
 * Capture-mode panel (New Enrol's scan step and the teacher palm-setup step). Everything here is
 * real except the tip chips: capture count/ring/dots come from [PalmViewModel.enrollCaptures]
 * (genuine SDK `onEnroll` telemetry), the gauge and pill from live distance/position.
 */
@Composable
internal fun EnrolCapturePanel(vm: PalmViewModel) {
    // Only an enrolment actually in flight has progress; before/after it the panel reads 0.
    val captures = if (vm.deviceState == PalmDeviceState.Enrolling) vm.enrollCaptures else 0
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TargetZoneBadge()
            CapturesBadge(captures)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            TargetZoneGauge(
                distanceMm = vm.distanceMm,
                position = vm.palmPosition,
                modifier = Modifier.width(56.dp).height(200.dp),
            )
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                CaptureRing(
                    fraction = captures / PalmScanner.ENROLL_CAPTURES_TOTAL.toFloat(),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        PositionFeedbackPill(vm.palmPosition, vm.distanceMm)
        CaptureDotsRow(captures, PalmScanner.ENROLL_CAPTURES_TOTAL)
        TipChipsRow()
    }
}

/**
 * Identify-mode panel (teacher unlock, Attendance tab). There is no capture count in 1:N
 * recognition, so none is shown. Real: the distance gauge and Raise/Lower/Just Right pill
 * (live [PalmViewModel.distanceMm]/[PalmViewModel.palmPosition]), the pulsing ring (only while the
 * palm is genuinely in the Good zone), the live preview inside the ring (the sensor's own frame)
 * and the success state ([flash], set by SessionViewModel exactly when a match is accepted, in
 * step with the ding). Decorative: the tip chips and the idle copy.
 */
@Composable
internal fun IdentifyScanPanel(vm: PalmViewModel, flash: MatchFlash?, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TargetZoneBadge()

        Row(verticalAlignment = Alignment.CenterVertically) {
            TargetZoneGauge(
                distanceMm = vm.distanceMm,
                position = vm.palmPosition,
                modifier = Modifier.width(56.dp).height(200.dp),
            )
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                IdentifyRing(
                    position = vm.palmPosition,
                    flash = flash,
                    preview = if (vm.isConnected) vm.previewBitmap else null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        PositionFeedbackPill(vm.palmPosition, vm.distanceMm)
        TipChipsRow()
    }
}

/**
 * The identify-mode ring. Real: its colour/pulse follow [position] (green and pulsing only in the
 * Good zone, amber when Raise/Lower is needed, bare track otherwise); the centre shows the live
 * sensor frame when one is streaming; on [flash] the ring fills solid green with a big check and
 * the matched name for the flash's lifetime (~1.5s). It never fills partially -- identification
 * has no progress to report, so nothing here is a fabricated percentage.
 */
@Composable
internal fun IdentifyRing(position: PalmPosition, flash: MatchFlash?, preview: Bitmap?, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "identify-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulse",
    )
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val ringColor = when {
        flash != null -> if (flash.already) Adjust else Good
        position == PalmPosition.Good -> Good.copy(alpha = pulse)
        position == PalmPosition.TooClose || position == PalmPosition.TooFar -> Adjust.copy(alpha = 0.5f)
        else -> null
    }
    val breathe = if (flash == null && position == PalmPosition.Good) 1f + 0.04f * pulse else 1f
    Box(modifier.graphicsLayer { scaleX = breathe; scaleY = breathe }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
            drawArc(trackColor, startAngle = -90f, sweepAngle = 360f, useCenter = false, style = stroke)
            ringColor?.let { drawArc(it, startAngle = -90f, sweepAngle = 360f, useCenter = false, style = stroke) }
        }
        Box(
            Modifier.fillMaxSize().padding(14.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (preview != null) BitmapView(preview, Modifier.fillMaxSize())
            if (flash != null) {
                Column(
                    Modifier.fillMaxSize().background((if (flash.already) Adjust else Good).copy(alpha = 0.9f)).padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        if (flash.already) Icons.Filled.Info else Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(56.dp),
                    )
                    Text(
                        flash.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                    Text(flash.subtitle, style = MaterialTheme.typography.labelMedium, color = Color.White)
                }
            } else if (preview == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.FrontHand,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        if (position == PalmPosition.Good) "Hold still" else "Hold palm over sensor",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
