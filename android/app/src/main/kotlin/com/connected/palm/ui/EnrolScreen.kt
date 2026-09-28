package com.connected.palm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FrontHand
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.TrackChanges
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmScanner
import com.connected.palm.palm.PalmZone
import com.connected.palm.ui.theme.Adjust
import com.connected.palm.ui.theme.Danger
import com.connected.palm.ui.theme.Good
import com.connected.palm.ui.theme.Idle
import kotlin.math.roundToInt

/**
 * The "New Enrol" tab: a richer, step-by-step capture wizard matching the Stitch
 * `palm_vein_enrollment` reference screen, distinct from the compact `EnrolDisclosure` form
 * that already lives on the Attendance tab (see MainScreen.kt) -- both call the same
 * [PalmViewModel.enroll], this is just a friendlier front door to it.
 *
 * Real vs. cosmetic, read this before changing anything below:
 *  - Real: the name field, the consent checkbox (local/session-only, see [ConsentRow]), scanner
 *    connection state, live distance/position ([TargetZoneGauge]), the capture-progress ring and
 *    5-dot stepper ([CaptureRing]/[CaptureDotsRow] -- driven by [PalmViewModel.enrollCaptures],
 *    which is genuine per-capture SDK telemetry the vendor library already reports via
 *    `JXPalmApiListener.onEnroll`'s `times` argument; see [PalmScanner.enrollCaptures]'s doc),
 *    and the final outcome ([ResultStep] -- straight from [PalmViewModel.resultKind]/resultText).
 *  - Cosmetic, matching the Stitch layout only: the tip chips ("Spread fingers gently" / "Flat
 *    like a leaf") and the coaching copy's exact wording. Nothing here fabricates a percentage,
 *    pass count or star rating that isn't backed by the real capture count above.
 *  - Dropped from the Stitch mock on purpose: a fabricated "Consent on file" verified badge (no
 *    consent system of record exists here -- see CLAUDE.md, this app is a bounded edge adapter)
 *    and the literal "3 passes" framing (the SDK does 5 raw captures per enrol, not 3 -- see
 *    [PalmScanner.ENROLL_CAPTURES_TOTAL] -- so this screen shows that real number instead of a
 *    made-up 3-pass structure).
 */
private enum class EnrolStep(val index: Int, val label: String) {
    Details(1, "Learner Details"),
    Scan(2, "Palm Scan"),
    Result(3, "Result"),
}

@Composable
fun NewEnrolScreen(vm: PalmViewModel = viewModel()) {
    var step by rememberSaveable { mutableStateOf(EnrolStep.Details) }
    var name by rememberSaveable { mutableStateOf("") }
    var consentAcknowledged by rememberSaveable { mutableStateOf(false) }
    // Tracks only the enrol attempt *this screen* triggered, so a stale resultKind/isBusy flip
    // left over from the Attendance tab's own EnrolDisclosure (same shared PalmViewModel, see
    // AppShell.kt) can never fast-forward this wizard to a step it didn't request.
    var attemptInFlight by rememberSaveable { mutableStateOf(false) }

    // vm.enroll() is a single atomic call (see PalmViewModel.kt) -- isBusy flips true right
    // before it starts and false the moment it resolves, success or failure. That's the one
    // real signal this wizard waits on to leave the Scan step.
    LaunchedEffect(vm.isBusy) {
        if (attemptInFlight && !vm.isBusy) {
            attemptInFlight = false
            step = EnrolStep.Result
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            // Same nested-Scaffold-inset fix ComingSoonScreen uses (see PlaceholderScreens.kt):
            // AppShell zeroes contentWindowInsets so each tab reserves the status-bar inset itself.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("New Enrol", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Guided, multi-pass palm enrolment.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        StepProgressHeader(step)

        when (step) {
            EnrolStep.Details -> DetailsStep(
                vm = vm,
                name = name,
                onNameChange = { name = it },
                consentAcknowledged = consentAcknowledged,
                onConsentChange = { consentAcknowledged = it },
                onStart = {
                    vm.enroll(name.trim())
                    if (vm.isBusy) {
                        // Real async path: the scanner is running its 5-capture cycle now.
                        attemptInFlight = true
                        step = EnrolStep.Scan
                    } else {
                        // enroll() validates (blank/duplicate name) synchronously before ever
                        // setting isBusy -- if it's still false here, that validation already
                        // failed and vm.resultText/resultKind hold the real reason why. Skip the
                        // scan step entirely rather than show a capture UI for a scan that never
                        // started.
                        step = EnrolStep.Result
                    }
                },
            )
            EnrolStep.Scan -> ScanStep(
                vm = vm,
                name = name,
                consentAcknowledged = consentAcknowledged,
                onCancel = {
                    attemptInFlight = false
                    vm.cancelEnroll()
                    step = EnrolStep.Details
                },
            )
            EnrolStep.Result -> ResultStep(
                vm = vm,
                onEnrolAnother = {
                    name = ""
                    consentAcknowledged = false
                    step = EnrolStep.Details
                },
            )
        }
    }
}

// --- Shared chrome ---------------------------------------------------------------------

@Composable
private fun enrolCardColors() =
    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)

@Composable
private fun enrolCardBorder() =
    BorderStroke(2.dp, MaterialTheme.colorScheme.outline)

/** Real wizard position (this screen's own local step, not SDK state) -- "Step 2 of 3" is a
 *  true statement about where the user is in *this* flow (details -> scan -> result). */
@Composable
private fun StepProgressHeader(step: EnrolStep) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "Step ${step.index} of 3 • ${step.label}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(step.index / 3f)
                    .height(6.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

/** Matches AttendanceScreen's disabled "Switch to QR" convention (see SecondaryActionsRow in
 *  MainScreen.kt): no QR/print capability exists yet, so this stays visibly inert rather than
 *  pretending to do something. */
@Composable
private fun DisabledQrFallbackLink() {
    TextButton(onClick = {}, enabled = false) {
        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Can't scan? Print QR Card instead", style = MaterialTheme.typography.labelMedium)
    }
}

// --- Step 1: Learner Details ------------------------------------------------------------

@Composable
private fun DetailsStep(
    vm: PalmViewModel,
    name: String,
    onNameChange: (String) -> Unit,
    consentAcknowledged: Boolean,
    onConsentChange: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (vm.deviceState) {
            PalmDeviceState.Connecting, PalmDeviceState.Disconnected, PalmDeviceState.Faulted ->
                ScannerConnectPrompt(state = vm.deviceState, onConnect = { vm.connect() })
            else -> Unit
        }

        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = enrolCardColors(),
            border = enrolCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Learner details", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text("Full name") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                )
                ConsentRow(consentAcknowledged, onConsentChange)
            }
        }

        Button(
            onClick = onStart,
            enabled = vm.canEnrol && name.isNotBlank() && consentAcknowledged,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(if (vm.isBusy) "Enrolling…" else "Start Palm Scan")
        }

        DisabledQrFallbackLink()
    }
}

/** Local, session-only confirmation -- not persisted anywhere, not a real consent record. This
 *  app is a bounded edge adapter (see CLAUDE.md): a system of record for actual consent belongs
 *  elsewhere, not here. This checkbox exists only to gate the capture button on a deliberate
 *  human acknowledgement rather than none at all. */
@Composable
private fun ConsentRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(
            "I confirm verbal consent for biometric enrolment was given by the learner or guardian.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

// --- Step 2: Palm Scan -------------------------------------------------------------------

@Composable
private fun ScanStep(
    vm: PalmViewModel,
    name: String,
    consentAcknowledged: Boolean,
    onCancel: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LearnerInfoRow(name, consentAcknowledged)

        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = enrolCardColors(),
            border = enrolCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TargetZoneBadge()
                    CapturesBadge(vm.enrollCaptures)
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
                            fraction = vm.enrollCaptures / PalmScanner.ENROLL_CAPTURES_TOTAL.toFloat(),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }

                PositionFeedbackPill(vm.palmPosition, vm.distanceMm)
                CaptureDotsRow(vm.enrollCaptures, PalmScanner.ENROLL_CAPTURES_TOTAL)
                TipChipsRow()
            }
        }

        ScanStatusBar(vm)

        TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        DisabledQrFallbackLink()
    }
}

/** The learner name really was entered on Step 1; the consent pill reflects the checkbox the
 *  user really did check to get here this session -- not a fabricated persisted record (see
 *  [ConsentRow]). */
@Composable
private fun LearnerInfoRow(name: String, consentAcknowledged: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val initials = name.trim().split(" ").filter { it.isNotBlank() }.take(2)
                .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(initials, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Text(name.ifBlank { "Unnamed learner" }, style = MaterialTheme.typography.bodyLarge)
        }
        if (consentAcknowledged) {
            Row(
                Modifier.clip(MaterialTheme.shapes.extraLarge).background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Good, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Consent confirmed", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Real, derived from [PalmZone]'s calibration constants (mm -> cm), same conversion
 *  AttendanceScreen's idle-state copy uses -- not copied literally from the Stitch mock's
 *  "10-15 cm" placeholder text. */
@Composable
private fun TargetZoneBadge() {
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
private fun CapturesBadge(captures: Int) {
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
private fun TargetZoneGauge(distanceMm: Float, position: PalmPosition, modifier: Modifier = Modifier) {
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
private fun CaptureRing(fraction: Float, modifier: Modifier = Modifier) {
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
private fun PositionFeedbackPill(position: PalmPosition, distanceMm: Float) {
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
private fun CaptureDotsRow(captures: Int, total: Int) {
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
private fun TipChipsRow() {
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

/** Real: reflects [PalmViewModel.deviceState] and the same real capture fraction as
 *  [CaptureRing], not a copy of the Stitch mock's static "75%". */
@Composable
private fun ScanStatusBar(vm: PalmViewModel) {
    val pct = (vm.enrollCaptures * 100 / PalmScanner.ENROLL_CAPTURES_TOTAL)
    val label = when {
        vm.deviceState == PalmDeviceState.Enrolling && vm.palmPosition == PalmPosition.Good -> "Holding Steady • Capturing ($pct%)"
        vm.deviceState == PalmDeviceState.Enrolling -> "Position Your Palm • Capturing ($pct%)"
        else -> "Waiting for scanner…"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.primary)
            .padding(vertical = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.FrontHand, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimary)
    }
}

// --- Step 3: Result ------------------------------------------------------------------------

/** Straight from [PalmViewModel.resultKind]/[PalmViewModel.resultText] -- the real outcome of
 *  the single atomic [PalmViewModel.enroll] call, success or failure, never a fabricated
 *  "complete" state layered over a real failure. */
@Composable
private fun ResultStep(vm: PalmViewModel, onEnrolAnother: () -> Unit) {
    val success = vm.resultKind == ResultKind.Success
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (success) Icons.Filled.CheckCircle else Icons.Filled.Close,
                contentDescription = null,
                tint = if (success) Good else Danger,
                modifier = Modifier.size(40.dp),
            )
        }
        Text(
            if (success) "Enrolment complete" else "Enrolment failed",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            vm.resultText.ifBlank { if (success) "Palm enrolled." else "Something went wrong." },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(
            onClick = onEnrolAnother,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text("Enrol another palm")
        }
    }
}
