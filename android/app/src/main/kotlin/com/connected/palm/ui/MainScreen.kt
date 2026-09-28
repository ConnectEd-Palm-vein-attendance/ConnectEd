package com.connected.palm.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FrontHand
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.EnrolledUser
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmZone
import com.connected.palm.ui.theme.AbsentInk
import com.connected.palm.ui.theme.AbsentSurface
import com.connected.palm.ui.theme.Adjust
import com.connected.palm.ui.theme.Danger
import com.connected.palm.ui.theme.Good
import com.connected.palm.ui.theme.HardwareReady
import com.connected.palm.ui.theme.Idle
import com.connected.palm.ui.theme.VerifiedBorder
import com.connected.palm.ui.theme.VerifiedInk
import com.connected.palm.ui.theme.VerifiedSurface
import android.widget.ImageView
import android.graphics.Bitmap

private fun PalmPosition.brush(): Color = when (this) {
    PalmPosition.Good -> Good
    PalmPosition.TooClose, PalmPosition.TooFar -> Adjust
    PalmPosition.None -> Idle
}

/** Minimum interactive tap target per DESIGN.md ("Minimum tap target 56dp"). */
private val MinTapTarget = 56.dp

/** DESIGN.md "Physical Edge Framing": solid structural border instead of M3 tonal elevation. */
private val StructuralBorderWidth = 2.dp

@Composable
private fun structuralCardColors() =
    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)

@Composable
private fun structuralCardBorder() =
    BorderStroke(StructuralBorderWidth, MaterialTheme.colorScheme.outline)

// --- DEMO ROSTER DATA -------------------------------------------------------------------
// Placeholder only, NOT wired to PalmRepository, PalmDbHelper or any real class-roster model.
// ConnectEd currently has no learner/class data source (see CLAUDE.md: this app resolves a
// scan to a student_id and nothing more); the "Learners" tab that will eventually own real
// roster data is still a placeholder (see PlaceholderScreens.kt). This hardcoded seed exists
// purely so the Attendance tab's layout/interaction can be built and verified against the
// Stitch `live_attendance_capture` mockup. Replace with a real roster data source once one
// exists — nothing here should be mistaken for persisted or synced data.
private data class DemoLearner(
    val id: String,
    val name: String,
    val admissionNo: String,
    val desk: String,
)

private enum class DemoAttendanceStatus { Present, Absent }
private enum class DemoMarkMethod { Palm, Qr }
private data class DemoMark(val status: DemoAttendanceStatus, val method: DemoMarkMethod = DemoMarkMethod.Palm)

private val DemoRosterSeed = listOf(
    DemoLearner("1", "Achieng Odhiambo", "0413", "Desk 4"),
    DemoLearner("2", "Emmanuel Chemweno", "0414", "Desk 7"),
    DemoLearner("3", "Wanjiku Njoroge", "0418", "Desk 11"),
    DemoLearner("4", "Brian Kiptoo", "0421", "Desk 2"),
    DemoLearner("5", "Faith Nasimiyu", "0405", "Desk 9"),
    DemoLearner("6", "Dennis Otieno", "0407", "Desk 5"),
    DemoLearner("7", "Grace Wambui", "0409", "Desk 3"),
    DemoLearner("8", "Peter Mwangi", "0411", "Desk 6"),
    DemoLearner("9", "Mercy Chebet", "0416", "Desk 8"),
    DemoLearner("10", "Samuel Kimani", "0419", "Desk 10"),
    DemoLearner("11", "Joyce Atieno", "0422", "Desk 1"),
    DemoLearner("12", "Collins Barasa", "0424", "Desk 12"),
)

private enum class RosterTab { NotHere, Present }

/**
 * The "Attendance" tab of the bottom nav shell (see [com.connected.palm.ui.ConnectEdApp]),
 * rebuilt to match the Stitch `live_attendance_capture` reference screen: a present-today
 * summary, a focused palm-scanner zone, and a Not-Here/Present learner roster. See the
 * private composables below for how each section maps real [PalmViewModel] state (scanner
 * connection, live preview, scan results, enrolled users, activity log) vs. the clearly
 * marked-placeholder [DemoRosterSeed] roster data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceScreen(vm: PalmViewModel = viewModel()) {
    // Placeholder in-memory presence tracking for DemoRosterSeed above — drives the summary
    // numeral, the roster tab counts and each row's badge/actions. Not persisted anywhere;
    // resets every time this composable is recreated, same as any other remembered UI state.
    val marks = remember {
        mutableStateMapOf<String, DemoMark>().apply {
            put("5", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Palm))
            put("6", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Palm))
            put("7", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Palm))
            put("8", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Palm))
            put("9", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Qr))
            put("10", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Qr))
            put("11", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Palm))
            put("12", DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Palm))
        }
    }
    val presentCount = marks.values.count { it.status == DemoAttendanceStatus.Present }

    Scaffold(topBar = { AttendanceTopBar(vm) }) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { AttendanceSummaryCard(presentCount, DemoRosterSeed.size) }
            item { ScannerZoneCard(vm) }
            item { RosterSection(marks) }
            item { DeviceDataDisclosure(vm) }
            item { ActivityLogDisclosure(vm) }
        }
    }
}

// --- 0. TOP BAR ---------------------------------------------------------------------------

@Composable
private fun AttendanceTopBar(vm: PalmViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.School, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ConnectED", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                    ScannerStatusPill(vm)
                }
                // Placeholder chrome text: this app has no school/class data model yet (see
                // CLAUDE.md — it resolves a scan to a student_id, it does not own roster
                // records), kept purely for Stitch layout parity.
                Text(
                    "Demo School • Demo Class",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Static chrome: this app is offline-first end to end with no backend sync yet
            // (see CLAUDE.md bounded-edge-adapter scope), so there is no real vm flag to bind
            // an "online/offline" pill to — it is always offline-safe by construction.
            Box(
                Modifier
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("Offline Safe", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** Real connectivity, not mock: reflects [PalmViewModel.deviceState] and doubles as the
 *  connect/disconnect control (tap to toggle) since the Stitch mockup has no separate
 *  Connect/Disconnect buttons for this pill to sit next to. */
@Composable
private fun ScannerStatusPill(vm: PalmViewModel) {
    val (dotColor, label) = when (vm.deviceState) {
        PalmDeviceState.Ready -> HardwareReady to "Scanner Ready"
        PalmDeviceState.Connecting -> Adjust to "Connecting…"
        PalmDeviceState.Enrolling -> Adjust to "Enrolling…"
        PalmDeviceState.Disconnected -> Idle to "Scanner Off"
        PalmDeviceState.Faulted -> Danger to "Scanner Fault"
    }
    Row(
        Modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable { if (vm.isConnected) vm.disconnect() else vm.connect() }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}

// --- 1. CLEAN ATTENDANCE SUMMARY --------------------------------------------------------

@Composable
private fun AttendanceSummaryCard(presentCount: Int, total: Int) {
    val turnoutPct = if (total > 0) presentCount * 100 / total else 0
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = structuralCardColors(),
        border = structuralCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "$presentCount",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        " / $total",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        " Present today",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Box(
                    Modifier
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(VerifiedSurface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("$turnoutPct% Turnout", style = MaterialTheme.typography.labelLarge, color = VerifiedInk)
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(MaterialTheme.shapes.extraLarge)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                val fraction = if (total > 0) (presentCount.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

// --- 2. FOCUSED PALM SCANNER ZONE -------------------------------------------------------

@Composable
private fun ScannerZoneCard(vm: PalmViewModel) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = structuralCardColors(),
        border = structuralCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ScannerVisual(vm)
            LastVerifiedRow(vm)
            SecondaryActionsRow()
            EnrolDisclosure(vm)
        }
    }
}

/**
 * The Stitch mockup shows a static icon + instruction card here (no live camera preview in
 * the reference design). This app's live preview and RAISE/LOWER/HOLD STILL position cues are
 * genuinely useful hardware feedback though, so they are kept: the mockup's static look is
 * used as the *idle* state (no frame yet, or hardware not connected), and the real preview +
 * cues (same [BitmapView]/[PositionCue] used before this restructure) take over automatically
 * once the sensor is actually streaming frames.
 */
@Composable
private fun ScannerVisual(vm: PalmViewModel) {
    val bmp = vm.previewBitmap
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        when {
            bmp != null && vm.isConnected -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .border(3.dp, vm.palmPosition.brush(), MaterialTheme.shapes.medium)
                        .clip(MaterialTheme.shapes.medium),
                ) {
                    BitmapView(bmp, Modifier.fillMaxSize())
                    if (vm.isBusy) CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
                    PositionCue(vm.palmPosition)
                }
            }
            // Connecting falls in here too -- not the generic ready-state `else` below -- so a
            // teacher waiting on PalmScanner.start()'s untimed USB-OTG wait (see
            // ScannerConnectPrompt's doc comment) gets the same honest "still looking, here's
            // what to plug in" guidance New Enrol shows, instead of a misleading "Hold palm over
            // sensor" as if a scanner were already present.
            vm.deviceState == PalmDeviceState.Disconnected ||
                vm.deviceState == PalmDeviceState.Faulted ||
                vm.deviceState == PalmDeviceState.Connecting -> {
                ScannerConnectPrompt(state = vm.deviceState, onConnect = { vm.connect() }, asCard = false)
            }
            else -> {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.FrontHand,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Hold palm over sensor", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    // Derived from PalmZone's real calibration constants (mm -> cm), not
                    // copied literally from the mockup's "10-15 cm" placeholder text.
                    Text(
                        "Distance: ${(PalmZone.GOOD_MIN_MM / 10).toInt()}–${(PalmZone.GOOD_MAX_MM / 10).toInt()} cm flat above scanner",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.inversePrimary,
                    )
                }
            }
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
            .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.8f), MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = accent)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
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
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f), MaterialTheme.shapes.medium)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("HOLD STILL", color = Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Mirrors the mockup's "Minimal Recent Scan Card". Real when it matters: only renders from
 * [PalmViewModel.resultText]/[PalmViewModel.resultKind] (an actual scan/enrol outcome) — no
 * fabricated name/photo/timestamp is shown standing in for a scan that did not happen. There is
 * no "Undo" action (unlike the mockup) because PalmViewModel has no operation to undo here yet:
 * a scan result is ephemeral UI feedback, not a persisted attendance mark.
 */
@Composable
private fun LastVerifiedRow(vm: PalmViewModel) {
    if (vm.resultText.isEmpty()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "No scans yet — hold a palm over the sensor to begin.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val (icon, tint) = when (vm.resultKind) {
        ResultKind.Success -> Icons.Filled.CheckCircle to Good
        ResultKind.Failure -> Icons.Filled.Close to Danger
        ResultKind.Info, ResultKind.None -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.primary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Text(vm.resultText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Visual scaffold only, matching the mockup 1:1 — not wired to a real action. Neither a QR
 *  fallback flow nor a manual roll-call flow exists in PalmViewModel yet, and adding one is
 *  out of scope for this restructuring pass (which must not touch PalmViewModel). */
@Composable
private fun SecondaryActionsRow() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {},
            enabled = false,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Switch to QR")
        }
        OutlinedButton(
            onClick = {},
            enabled = false,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.Checklist, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text("Manual Roll Call")
        }
    }
}

/**
 * The Stitch `live_attendance_capture` screen has no enrol form (enrolment has its own "New
 * Enrol" tab — see [NewEnrolScreen]). That tab is still a placeholder though, and the working
 * enrol-by-name flow ([PalmViewModel.enroll]) needs to stay reachable somewhere real, so it
 * lives here as a compact, collapsed-by-default disclosure instead of the full-width form the
 * old layout had — small enough not to compete with the Stitch-matched layout above it.
 */
@Composable
private fun EnrolDisclosure(vm: PalmViewModel) {
    var expanded by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    Column {
        OutlinedButton(
            onClick = { expanded = !expanded },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp),
        ) {
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(if (expanded) "Hide enrol form" else "+ Enrol a new palm")
        }
        if (expanded) {
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name to enrol") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTapTarget),
                )
                Button(
                    onClick = { vm.enroll(name); name = "" },
                    enabled = vm.canEnrol && name.isNotBlank(),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTapTarget),
                ) {
                    Text(if (vm.isBusy) "Enrolling…" else "Enrol palm")
                }
            }
        }
    }
}

// --- 3. CLEAN LEARNER ROSTER (placeholder data — see DemoRosterSeed above) --------------

@Composable
private fun RosterSection(marks: SnapshotStateMap<String, DemoMark>) {
    var tab by remember { mutableStateOf(RosterTab.NotHere) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var notHereExpanded by remember { mutableStateOf(false) }

    val notHere = DemoRosterSeed.filter { marks[it.id]?.status != DemoAttendanceStatus.Present }
    val present = DemoRosterSeed.filter { marks[it.id]?.status == DemoAttendanceStatus.Present }

    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = structuralCardColors(),
        border = structuralCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(3.dp),
                ) {
                    RosterTabChip("Not Here (${notHere.size})", tab == RosterTab.NotHere) { tab = RosterTab.NotHere }
                    RosterTabChip("Present (${present.size})", tab == RosterTab.Present) { tab = RosterTab.Present }
                }
                IconButton(
                    onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Search roster")
                }
            }
            if (searchOpen) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search learners") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val base = if (tab == RosterTab.NotHere) notHere else present
            val filtered = if (query.isBlank()) base else base.filter { it.name.contains(query, ignoreCase = true) }
            val visible = if (tab == RosterTab.NotHere && !notHereExpanded) filtered.take(3) else filtered

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visible.forEach { learner ->
                    RosterRow(
                        learner = learner,
                        mark = marks[learner.id],
                        onScan = { marks[learner.id] = DemoMark(DemoAttendanceStatus.Present, DemoMarkMethod.Qr) },
                        onAbsent = { marks[learner.id] = DemoMark(DemoAttendanceStatus.Absent) },
                        onUndo = { marks.remove(learner.id) },
                    )
                }
            }

            val remaining = filtered.size - visible.size
            if (tab == RosterTab.NotHere && remaining > 0) {
                OutlinedButton(
                    onClick = { notHereExpanded = true },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("View $remaining More Unmarked Learner${if (remaining == 1) "" else "s"}")
                }
            }
        }
    }
}

@Composable
private fun RosterTabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent
    val fg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
        )
    }
}

/** DESIGN.md "Attendance Roster Item Card": avatar/initials, name + admission/desk, and a
 *  right-hand state badge (Verified/Absent semantic triples from Theme.kt) or, for an
 *  as-yet-unmarked learner, the Scan/Absent action pair from the Stitch mockup's Not Here rows. */
@Composable
private fun RosterRow(
    learner: DemoLearner,
    mark: DemoMark?,
    onScan: () -> Unit,
    onAbsent: () -> Unit,
    onUndo: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f, fill = false),
        ) {
            RosterAvatar(learner.name)
            Column {
                Text(learner.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    "ADM #${learner.admissionNo} • ${learner.desk}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when (mark?.status) {
            DemoAttendanceStatus.Present -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val methodLabel = if (mark.method == DemoMarkMethod.Qr) "PRESENT (QR)" else "PRESENT (PALM)"
                    Row(
                        Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(VerifiedSurface)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = VerifiedBorder, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(methodLabel, style = MaterialTheme.typography.labelMedium, color = VerifiedInk)
                    }
                    TextButtonUndo(onUndo)
                }
            }
            DemoAttendanceStatus.Absent -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(AbsentSurface)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("ABSENT", style = MaterialTheme.typography.labelMedium, color = AbsentInk)
                    }
                    TextButtonUndo(onUndo)
                }
            }
            null -> {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onScan,
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Scan", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = onAbsent,
                        colors = ButtonDefaults.buttonColors(containerColor = AbsentSurface, contentColor = AbsentInk),
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Absent", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun TextButtonUndo(onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Text("Undo", style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun RosterAvatar(name: String) {
    val initials = name.trim().split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }
    Box(
        Modifier
            .size(40.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// --- DEVICE DATA (real, not mock) — enrolled users + activity log, tucked below the fold ---

/**
 * The Stitch mockup has no enrolled-user management UI on this screen (that belongs to a
 * roster/device-admin surface this app doesn't have yet). The old layout's enrolled-user list
 * and "Clear all" were real, working device-storage management though, so rather than delete
 * that capability they move into a collapsed-by-default disclosure here — reachable, but not
 * competing with the Stitch-matched layout above it.
 */
@Composable
private fun DeviceDataDisclosure(vm: PalmViewModel) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = structuralCardColors(),
        border = structuralCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Enrolled on this device · ${vm.users.size}", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "SDK ${vm.sdkVersion.ifBlank { "—" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                )
            }
            if (expanded) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    vm.users.forEach { user -> DeviceUserRow(user, vm) }
                }
                if (vm.users.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { vm.clearAll() },
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.heightIn(min = MinTapTarget),
                    ) { Text("Clear all") }
                }
            }
        }
    }
}

@Composable
private fun DeviceUserRow(user: EnrolledUser, vm: PalmViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(user.name, style = MaterialTheme.typography.bodyMedium)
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

/** The Stitch screen has no activity log. It is real, useful audit/debug output though, so it
 *  is kept — collapsed by default so it doesn't compete with the Stitch-matched layout above. */
@Composable
private fun ActivityLogDisclosure(vm: PalmViewModel) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = structuralCardColors(),
        border = structuralCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Activity log", style = MaterialTheme.typography.labelLarge)
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                )
            }
            if (expanded) {
                Spacer(Modifier.height(4.dp))
                Column(Modifier.height(160.dp)) {
                    vm.activityLog.take(30).forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }
        }
    }
}
