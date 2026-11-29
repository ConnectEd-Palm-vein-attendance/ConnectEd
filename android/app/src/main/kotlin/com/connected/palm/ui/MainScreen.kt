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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.AttendanceMark
import com.connected.palm.data.AttendanceStatus
import com.connected.palm.data.MarkMethod
import com.connected.palm.data.Student
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmZone
import com.connected.palm.ui.theme.AbsentInk
import com.connected.palm.ui.theme.AbsentSurface
import com.connected.palm.ui.theme.Adjust
import com.connected.palm.ui.theme.Danger
import com.connected.palm.ui.theme.FallbackInk
import com.connected.palm.ui.theme.FallbackSurface
import com.connected.palm.ui.theme.Good
import com.connected.palm.ui.theme.HardwareReady
import com.connected.palm.ui.theme.Idle
import com.connected.palm.ui.theme.VerifiedBorder
import com.connected.palm.ui.theme.VerifiedInk
import com.connected.palm.ui.theme.VerifiedSurface
import android.widget.ImageView
import android.graphics.Bitmap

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

private enum class RosterTab { NotHere, Present }

/**
 * The "Attendance" tab of the bottom nav shell (see [com.connected.palm.ui.ConnectEdApp]),
 * rebuilt to match the Stitch `live_attendance_capture` reference screen: a present-today
 * summary, a focused palm-scanner zone, and a Not-Here/Present learner roster. Roster, marks and
 * summary come from [SessionViewModel] (SQLite, today's session for the active class); scanner
 * connection, live preview and enrolment still come from [PalmViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceScreen(
    vm: PalmViewModel = viewModel(),
    session: SessionViewModel = viewModel(),
    sync: SyncViewModel = viewModel(),
    onOpenSync: () -> Unit = {},
) {
    // Keep the header sync chip current: one cheap grouped COUNT per mark/undo/session change
    // (and again whenever a drain finishes, which refreshes the same counts).
    LaunchedEffect(session.sessionVersion) { sync.refreshCounts() }
    var segment by rememberSaveable { mutableStateOf(AttendanceSegment.Today) }
    // Session attendance for the ACTIVE class, derived only from the stored marks of its current
    // roster -- never from scan events, so rejected/duplicate/other-class/teacher scans can't move it.
    val roster = session.students
    val present = roster.count { session.marks[it.id]?.status == AttendanceStatus.Present }
    val absent = roster.count { session.marks[it.id]?.status == AttendanceStatus.Absent }
    val notMarked = roster.size - present - absent

    // contentWindowInsets zeroed: the top bar owns the status-bar inset, and the outer shell's
    // bottom bar already owns the navigation-bar inset.
    Scaffold(
        topBar = { AttendanceTopBar(vm, session) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SegmentTabs(segment, sync, onOpenSync) { segment = it }
            when (segment) {
                AttendanceSegment.Today -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { AttendanceSummaryCard(present, absent, notMarked, roster.size) }
                    item { SessionControlCard(session, notMarked) }
                    // Scanning only means something inside an open session.
                    if (session.sessionOpen) item { ScannerZoneCard(vm, session) }
                    if (session.attendanceSession != null) item { RosterSection(session, editable = session.sessionOpen) }
                }
                AttendanceSegment.History -> HistoryContent(
                    session = session,
                    modifier = Modifier.fillMaxSize(),
                    onContinue = { segment = AttendanceSegment.Today },
                )
            }
        }
    }
}

private enum class AttendanceSegment(val label: String) { Today("Today"), History("History") }

/** Today | History switch at the top of the Attendance page, plus the sync-status chip
 *  (FR-05): "All synced" / "n waiting to sync" / "Offline - n waiting", from [SyncViewModel]
 *  state; tapping it opens Sync & Stats. */
@Composable
private fun SegmentTabs(
    selected: AttendanceSegment,
    sync: SyncViewModel,
    onOpenSync: () -> Unit,
    onSelect: (AttendanceSegment) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .weight(1f)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(3.dp),
        ) {
            AttendanceSegment.entries.forEach { seg ->
                val isSelected = seg == selected
                Box(
                    Modifier
                        .weight(1f)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(if (isSelected) MaterialTheme.colorScheme.surfaceContainerLowest else Color.Transparent)
                        .clickable { onSelect(seg) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        seg.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
        SyncChip(sync, onOpenSync)
    }
}

@Composable
private fun SyncChip(sync: SyncViewModel, onClick: () -> Unit) {
    val held = sync.counts.otherSchool
    val waiting = sync.counts.pending - held
    val failed = sync.counts.failed
    val localOnly = sync.counts.localOnly
    // Failures are never hidden: they take priority over "waiting"/"synced" (not set up / blocked /
    // offline stay first since nothing can move until that is sorted out).
    val (state, surface, ink) = when {
        sync.needsAttention -> Triple("Sync needs attention", AbsentSurface, AbsentInk)
        !sync.backendActive -> Triple(if (sync.counts.pending > 0) "Not set up - ${sync.counts.pending} waiting" else "Sync not set up", FallbackSurface, FallbackInk)
        sync.blocked != null -> Triple("Sync needs attention", AbsentSurface, AbsentInk)
        !sync.online -> Triple(if (waiting > 0) "Offline - $waiting waiting" else "Offline", FallbackSurface, FallbackInk)
        failed > 0 -> Triple(if (waiting > 0) "$waiting waiting - $failed failed" else "$failed need attention", AbsentSurface, AbsentInk)
        waiting > 0 -> Triple("$waiting waiting to sync", FallbackSurface, FallbackInk)
        held > 0 -> Triple("$held held: other school", FallbackSurface, FallbackInk)
        localOnly > 0 -> Triple("All synced - $localOnly local only", VerifiedSurface, VerifiedInk)
        else -> Triple("All synced", VerifiedSurface, VerifiedInk)
    }
    // The simulator must never read as a real upload.
    val label = if (sync.useSimulated) "Practice: $state" else state
    // Outer box = >=48dp touch target (the segment control beside it is already about that tall, so the
    // header does not grow); inner pill = the visible chip. Text ellipsizes so ~320dp screens keep the tabs.
    Box(
        Modifier
            .widthIn(max = 150.dp)
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clip(MaterialTheme.shapes.extraLarge)
                .background(surface)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

// --- 0. TOP BAR ---------------------------------------------------------------------------

@Composable
private fun AttendanceTopBar(vm: PalmViewModel, session: SessionViewModel) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            // The shell zeroes Scaffold insets, so this header owns the status-bar inset itself.
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.School, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
        }
        Column(Modifier.weight(1f)) {
            Text("ConnectED", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary, maxLines = 1)
            // Real signed-in teacher + active class; tap to switch class when they have several.
            Text(
                "${session.teacher?.name.orEmpty()} \u2022 ${session.activeClass?.name.orEmpty()}" +
                    (session.activeSchool?.let { " \u2022 ${it.name}" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (session.classes.size > 1) Modifier.clickable { session.selectClass(null) } else Modifier,
            )
        }
        ScannerStatusPill(vm)
        IconButton(
            onClick = { session.lock() },
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Icon(Icons.Filled.Lock, contentDescription = "Lock", tint = MaterialTheme.colorScheme.onSurface)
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
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false)
    }
}

// --- 1. CLEAN ATTENDANCE SUMMARY --------------------------------------------------------

@Composable
private fun AttendanceSummaryCard(presentCount: Int, absentCount: Int, notMarked: Int, total: Int) {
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
                        " Present in this session",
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
            Text(
                "Present $presentCount \u2022 Absent $absentCount \u2022 Not yet marked $notMarked",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Start / end / reopen for the active class's attendance sessions today. A class can have several
 * sessions a day (one per lesson), each started explicitly and starting EMPTY; only one can be
 * open at a time. Real: all of it is SessionViewModel state and DB-backed. No open session ->
 * "Start new session" (palm scans do nothing until then) plus the sessions already ended today
 * (each with Reopen); open -> End (with a confirmation saying how many unmarked learners become
 * Absent). Past days are never offered here (History is read-only).
 */
@Composable
private fun SessionControlCard(session: SessionViewModel, notMarked: Int) {
    var confirmEnd by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var newTitle by remember { mutableStateOf("") }
    val current = session.attendanceSession
    val cls = session.activeClass
    val canReopen = current != null && !current.isOpen && current.sessionDate == session.todayKey()
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = structuralCardColors(),
        border = structuralCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                current == null -> {
                    Text("No session started", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${cls?.name.orEmpty()} \u2022 ${formatDay(session.todayKey())} \u2022 ${session.students.size} learners",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Start a session to take attendance. Palm scans don't mark anyone until you do.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    StartSessionButton { newTitle = session.defaultSessionTitle(); starting = true }
                }
                current.isOpen -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${current.title ?: "Session"} in progress",
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "Started ${formatTime(current.startedAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(
                            onClick = { confirmEnd = true },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("End session") }
                    }
                }
                else -> {
                    Text(
                        "${current.title ?: "Session"} ended ${formatTime(current.endedAt ?: current.startedAt)}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "Marks are locked. Start a new session for the next lesson, or reopen this one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    StartSessionButton { newTitle = session.defaultSessionTitle(); starting = true }
                    // Today's session only (past days are read-only); the repository also checks
                    // class ownership and that no other session is open.
                    if (canReopen) {
                        OutlinedButton(
                            onClick = { session.reopenSession(current.id) },
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth().heightIn(min = MinTapTarget),
                        ) { Text("Reopen this session") }
                    }
                }
            }
            if (current?.isOpen != true) {
                val others = session.todaySessions.filter { it.session.id != current?.id }
                if (others.isNotEmpty()) {
                    Text("Earlier sessions today", style = MaterialTheme.typography.labelLarge)
                    others.forEach { summary ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(summary.session.title ?: "Session", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${formatTime(summary.session.startedAt)} \u2022 Present ${summary.present} \u2022 Absent ${summary.absent}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { session.reopenSession(summary.session.id) }) { Text("Reopen") }
                        }
                    }
                }
            }
        }
    }
    if (starting) {
        AlertDialog(
            onDismissRequest = { starting = false },
            title = { Text("Start new session") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Everyone starts as not yet marked. Name it after the lesson if you like.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it.take(40) },
                        label = { Text("Session name (optional)") },
                        singleLine = true,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { starting = false; session.startSession(newTitle) }) { Text("Start") }
            },
            dismissButton = { TextButton(onClick = { starting = false }) { Text("Cancel") } },
        )
    }
    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End this session?") },
            text = {
                Text(
                    "$notMarked learner${if (notMarked == 1) "" else "s"} not marked will be recorded Absent. " +
                        "You can reopen it later today, or start a new session."
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmEnd = false; session.endSession() }) { Text("End session") }
            },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StartSessionButton(onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = MinTapTarget),
    ) { Text("Start new session") }
}

// --- 2. FOCUSED PALM SCANNER ZONE -------------------------------------------------------

@Composable
private fun ScannerZoneCard(vm: PalmViewModel, session: SessionViewModel) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = structuralCardColors(),
        border = structuralCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // FR-03: QR mode swaps the palm zone for the camera; palm events still reach
            // SessionViewModel if the scanner is plugged in.
            if (session.qrMode) {
                QrScanPanel(onCode = { session.onQrScan(it) }, onClose = { session.showQrScanner(false) })
            } else {
                ScannerVisual(vm, session)
            }
            LastVerifiedRow(session)
            SecondaryActionsRow(session)
        }
    }
}

/**
 * The scanner zone. Connected (Ready/Enrolling): the gamified [IdentifyScanPanel] -- live
 * distance gauge, Raise/Lower/Just Right pill, a ring that pulses in the Good zone with the
 * sensor's live preview inside it, and a green check + name when [SessionViewModel.matchFlash]
 * fires on an accepted match. Not connected (Disconnected/Connecting/Faulted): the same honest
 * [ScannerConnectPrompt] as before, never a misleading "hold your palm" for a scanner that isn't
 * there (see ScannerConnectPrompt's doc comment for the untimed USB-OTG wait).
 */
@Composable
private fun ScannerVisual(vm: PalmViewModel, session: SessionViewModel) {
    when (vm.deviceState) {
        PalmDeviceState.Disconnected, PalmDeviceState.Faulted, PalmDeviceState.Connecting -> {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                ScannerConnectPrompt(state = vm.deviceState, onConnect = { vm.connect() }, asCard = false)
            }
        }
        else -> IdentifyScanPanel(vm, session.matchFlash)
    }
}

/**
 * Mirrors the mockup's "Minimal Recent Scan Card". Real when it matters: only renders from
 * [SessionViewModel.lastScan] (an actual match outcome -- success, or a rejected palm) -- no
 * fabricated name/photo/timestamp is shown standing in for a scan that did not happen. Undo
 * lives on the roster row itself, where it writes through to the DB.
 */
@Composable
private fun LastVerifiedRow(session: SessionViewModel) {
    val scan = session.lastScan
    if (scan == null) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "No scans yet — hold a palm over the sensor, or switch to QR.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val (icon, tint) = when (scan.kind) {
        ResultKind.Success -> Icons.Filled.CheckCircle to Good
        ResultKind.Failure -> Icons.Filled.Close to Danger
        ResultKind.Already -> Icons.Filled.Info to Adjust
        ResultKind.Info, ResultKind.None -> Icons.Filled.CheckCircle to MaterialTheme.colorScheme.primary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(
                when (scan.kind) {
                    ResultKind.Success -> VerifiedSurface
                    ResultKind.Already -> FallbackSurface
                    else -> MaterialTheme.colorScheme.surfaceContainer
                }
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Text(
            scan.text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (scan.kind == ResultKind.Already) FallbackInk else MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** "Switch to QR" opens the FR-03 camera mode (usable whether or not the palm scanner is
 *  connected, and for learners with no palm enrolled). "Manual Roll Call" is still a visual
 *  scaffold from the mockup -- manual marking happens on the roster rows below. */
@Composable
private fun SecondaryActionsRow(session: SessionViewModel) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { session.showQrScanner(true) },
            enabled = !session.qrMode,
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

// --- 3. CLEAN LEARNER ROSTER (today's session, from SessionViewModel) --------------------

@Composable
private fun RosterSection(session: SessionViewModel, editable: Boolean) {
    var tab by remember { mutableStateOf(RosterTab.NotHere) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var notHereExpanded by remember { mutableStateOf(false) }

    val marks = session.marks
    val notHere = session.students.filter { marks[it.id]?.status != AttendanceStatus.Present }
    val present = session.students.filter { marks[it.id]?.status == AttendanceStatus.Present }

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
                        highlighted = session.highlightedStudentId == learner.id,
                        editable = editable,
                        onScan = { session.markManual(learner, AttendanceStatus.Present) },
                        onAbsent = { session.markManual(learner, AttendanceStatus.Absent) },
                        onUndo = { session.undo(learner) },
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
    learner: Student,
    mark: AttendanceMark?,
    highlighted: Boolean,
    editable: Boolean,
    onScan: () -> Unit,
    onAbsent: () -> Unit,
    onUndo: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(if (highlighted) VerifiedSurface else MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (highlighted) Modifier.border(2.dp, VerifiedBorder, MaterialTheme.shapes.small) else Modifier)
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
                    learner.admissionLine(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when (mark?.status) {
            AttendanceStatus.Present -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val methodLabel = when (mark.method) {
                        MarkMethod.Manual -> "PRESENT (MANUAL)"
                        MarkMethod.Qr -> "PRESENT (QR)"
                        MarkMethod.Palm -> "PRESENT (PALM)"
                    }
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
                    if (editable) TextButtonUndo(onUndo)
                }
            }
            AttendanceStatus.Absent -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(AbsentSurface)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("ABSENT", style = MaterialTheme.typography.labelMedium, color = AbsentInk)
                    }
                    if (editable) TextButtonUndo(onUndo)
                }
            }
            null -> if (!editable) {
                Box(
                    Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text("NOT MARKED", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onScan,
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Present", style = MaterialTheme.typography.labelMedium)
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
    val initials = initialsOf(name)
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
