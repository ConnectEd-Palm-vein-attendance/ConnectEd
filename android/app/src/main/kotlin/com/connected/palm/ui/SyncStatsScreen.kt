package com.connected.palm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.AttendanceStatus
import com.connected.palm.data.LatencyStats
import com.connected.palm.data.MarkMethod
import com.connected.palm.data.SyncEntry
import com.connected.palm.data.SyncState
import com.connected.palm.data.SyncWording
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.ui.theme.AbsentInk
import com.connected.palm.ui.theme.AbsentSurface
import com.connected.palm.ui.theme.FallbackInk
import com.connected.palm.ui.theme.FallbackSurface
import com.connected.palm.ui.theme.VerifiedInk
import com.connected.palm.ui.theme.VerifiedSurface
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Implements: FR-05 (queue status, sync/retry, offline state), FR-06 (idempotent re-send -- retry keeps the key;
// duplicates reconciled shown in the sync history), FR-10 (audit list: learner, timestamp, method, capture
// status), NFR-02 (queue is persistent); capture-to-synced latency per
// CSG-Alignment/Evaluation-and-Performance-Targets.

/** How long the heading must be held to open Setup. */
private const val SETUP_HOLD_MS = 2_000L

private fun formatDateTime(millis: Long): String =
    SimpleDateFormat("d MMM HH:mm:ss", Locale.getDefault()).format(Date(millis))

private fun formatAgo(millis: Long, now: Long = System.currentTimeMillis()): String {
    val s = (now - millis).coerceAtLeast(0) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        else -> formatDateTime(millis)
    }
}

private fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return when {
        ms < 1000 -> "$ms ms"
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min ${s % 60} s"
        s < 86_400 -> "${s / 3600} h ${(s % 3600) / 60} min"
        else -> "${s / 86_400} d ${(s % 86_400) / 3600} h"
    }
}

private fun MarkMethod.label() = when (this) {
    MarkMethod.Palm -> "Palm vein"
    MarkMethod.Manual -> "Manual"
    MarkMethod.Qr -> "QR"
}

/**
 * Sync & Stats tab, in teacher words. Everything shown is real local data: queue counts/lists/history
 * from `sync_queue` / `sync_runs` via [SyncViewModel], today's tally from [SessionViewModel], scanner
 * state from [PalmViewModel]. One "Sync now" button does everything. Setup lives on [SetupScreen], opened by holding the heading (then the
 * teacher's PIN). While the debug simulator is in use the screen says "practice mode".
 */
@Composable
fun SyncStatsScreen(
    palm: PalmViewModel = viewModel(),
    session: SessionViewModel = viewModel(),
    sync: SyncViewModel = viewModel(),
) {
    val classId = session.activeClass?.id
    // Neither is saved: leaving the tab or locking the app closes Setup.
    var askForSetup by remember { mutableStateOf(false) }
    var setupOpen by remember { mutableStateOf(false) }
    if (setupOpen) {
        SetupScreen(palm, session, sync) { setupOpen = false }
        return
    }
    // sessionVersion bumps on every mark/undo/session change, so counts and audit stay live.
    LaunchedEffect(session.sessionVersion, classId) { sync.refresh(classId) }
    if (askForSetup) {
        ConfirmWithPin(
            key = "setup",
            title = "Open setup?",
            confirmLabel = "Open",
            session = session,
            onCancel = { askForSetup = false },
            onConfirmed = { askForSetup = false; setupOpen = true },
        ) { Text("Setup changes where this phone sends its records.") }
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            // AppShell zeroes the outer Scaffold's contentWindowInsets, so this tab (no TopAppBar)
            // reserves the status-bar inset itself or content would draw under the status bar.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Sync & Stats",
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            // Still held when the time is up (a release or a scroll ends the wait first).
                            if (withTimeoutOrNull(SETUP_HOLD_MS) { tryAwaitRelease() } == null) askForSetup = true
                        })
                    },
                )
                Text(
                    "What has been uploaded and what is waiting.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            SyncCard(sync) {
                sync.syncEverything(classId, session.activeSchool?.schoolId) { session.reloadRoster() }
            }
        }
        item { LatencyCard(sync) }
        item { HistoryCard(sync) }
        item { TodayCard(session) }
        item { DeviceCard(palm) }
        if (sync.failed.isNotEmpty()) {
            item { SectionTitle("Not accepted (${sync.failed.size})") }
            items(sync.failed, key = { "f${it.queueId}" }) { entry ->
                FailedRow(entry) { sync.retryFailed(entry.queueId, classId) }
            }
        }
        item { SectionTitle("Recent records" + (session.activeClass?.let { " - ${it.name}" } ?: "")) }
        if (sync.audit.isEmpty()) {
            item {
                Text(
                    "No attendance records yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(sync.audit, key = { "a${it.queueId}" }) { AuditRow(it) }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))

@Composable
internal fun StatCard(content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Tile(label: String, value: Int, surface: Color, ink: Color, modifier: Modifier) {
    Column(
        modifier
            .background(surface, MaterialTheme.shapes.small)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value.toString(), style = MaterialTheme.typography.headlineMedium, color = ink)
        Text(label, style = MaterialTheme.typography.labelMedium, color = ink)
    }
}

@Composable
private fun TextTile(label: String, value: String, modifier: Modifier) {
    Column(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.small)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Status, counts and the one button. */
@Composable
private fun SyncCard(sync: SyncViewModel, onSyncNow: () -> Unit) {
    val attendance = sync.backendActive
    val practice = sync.useSimulated
    val counts = sync.counts
    val waiting = counts.pending - counts.otherSchool
    val refused = attendance && sync.blocked != null
    val broken = sync.needsAttention
    val configured = attendance || broken
    StatCard {
        Text("Sync", style = MaterialTheme.typography.titleMedium)
        if (practice) {
            Text(
                "Practice mode - attendance is not really sent",
                style = MaterialTheme.typography.labelMedium,
                color = FallbackInk,
                modifier = Modifier
                    .background(FallbackSurface, MaterialTheme.shapes.extraLarge)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        val progress = sync.progress
        val status = when {
            progress != null -> "Syncing ${progress.sent} of ${progress.total}"
            // Not for idle background passes: those have nothing to show.
            sync.syncingAll -> "Syncing..."
            !configured -> "Sync isn't set up on this phone"
            broken || refused -> "Sync needs attention"
            attendance && !sync.online -> "No connection - $waiting waiting"
            attendance && (counts.failed > 0 || sync.learnerProblems.isNotEmpty()) -> "Some records were not accepted"
            attendance && waiting + counts.awaitingLearner > 0 -> "Waiting to upload"
            practice -> "Practice mode"
            !attendance -> "Attendance sync isn't set up on this phone"
            // "Up to date" is only claimed once something has really been uploaded.
            sync.lastSyncedAt != null -> "Up to date"
            else -> "Ready"
        }
        Text(status, style = MaterialTheme.typography.titleLarge)
        val note = when {
            !configured -> "Attendance is saved on this phone. Ask your administrator to set up sync."
            sync.outdated != null -> "Sync needs to be set up again after the app update. Ask your administrator. Nothing is lost."
            broken -> "Sync needs to be set up again. Close and reopen the app, or ask your administrator. Nothing is lost."
            refused -> "This phone isn't allowed to upload. Ask your administrator to check the setup. Nothing is lost."
            !attendance -> "Attendance is saved on this phone but not uploaded."
            sync.serviceUnreachable && waiting > 0 -> "The upload service couldn't be reached. It will try again automatically."
            else -> null
        }
        note?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = if (refused || broken) AbsentInk else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (attendance && !practice) {
            Text(
                sync.lastSyncedAt?.let { "Last uploaded ${formatAgo(it)}" } ?: "Nothing uploaded yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Waiting", counts.pending, FallbackSurface, FallbackInk, Modifier.weight(1f))
            if (practice) {
                Tile("Practised", counts.practice + counts.synced, FallbackSurface, FallbackInk, Modifier.weight(1f))
            } else {
                Tile("Uploaded", counts.synced, VerifiedSurface, VerifiedInk, Modifier.weight(1f))
            }
            Tile("Failed", counts.failed, AbsentSurface, AbsentInk, Modifier.weight(1f))
        }
        val extra = listOfNotNull(
            if (!practice && counts.practice > 0) "${counts.practice} marks were only practised and haven't been uploaded." else null,
            (counts.awaitingLearner + counts.heldForLearner).let {
                if (it > 0) "$it marks will upload once their new learner has been added." else null
            },
            if (counts.localOnly - counts.awaitingLearner > 0) {
                "${counts.localOnly - counts.awaitingLearner} marks for learners added on this phone stay on this phone."
            } else null,
            if (counts.otherSchool > 0) "${counts.otherSchool} waiting marks belong to another school." else null,
        )
        extra.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        sync.learnerProblems.forEach { Text("${it.name}: ${it.reason}", style = MaterialTheme.typography.bodyMedium, color = AbsentInk) }
        sync.report.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        sync.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        if (attendance) {
            Text(
                "Syncs automatically while the app is open.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = onSyncNow,
            enabled = !sync.syncingAll && configured,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (sync.syncingAll) "Syncing..." else "Sync now") }
    }
}

@Composable
private fun LatencyRow(title: String, stats: LatencyStats?) {
    Text(title, style = MaterialTheme.typography.labelLarge)
    if (stats == null) {
        Text("Nothing uploaded yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextTile("Median", formatDuration(stats.medianMs), Modifier.weight(1f))
            TextTile("Worst", formatDuration(stats.worstMs), Modifier.weight(1f))
        }
        Text(
            "${stats.count} record${if (stats.count == 1) "" else "s"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Capture-to-synced time (captured_at -> synced_at); includes any time spent waiting offline. */
@Composable
private fun LatencyCard(sync: SyncViewModel) {
    StatCard {
        Text(if (sync.useSimulated) "Upload time (practice)" else "Time from marking to upload", style = MaterialTheme.typography.titleMedium)
        LatencyRow("Today", sync.latencyToday)
        LatencyRow("Last 7 days", sync.latencyWeek)
    }
}

/** Recent sync runs (persisted in sync_runs); FR-06 duplicates reconciled shown per run. */
@Composable
private fun HistoryCard(sync: SyncViewModel) {
    StatCard {
        Text("Sync history", style = MaterialTheme.typography.titleMedium)
        if (sync.runs.isEmpty()) {
            Text("No sync runs yet.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        sync.runs.forEach { run ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "${formatDateTime(run.startedAt)} - ${SyncWording.runOutcome(run.outcome, run.practice)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${run.attempted} tried, ${run.acked} ${if (run.practice) "processed on this phone" else "received"}" +
                        (if (run.duplicates > 0) " (${run.duplicates} already there)" else "") +
                        ", ${run.retried} to try again, ${run.failed} not accepted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TodayCard(session: SessionViewModel) {
    val present = session.todaySessions.sumOf { it.present }
    val absent = session.todaySessions.sumOf { it.absent }
    StatCard {
        Text("Today - ${session.activeClass?.name.orEmpty()}", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Present", present, VerifiedSurface, VerifiedInk, Modifier.weight(1f))
            Tile("Absent", absent, AbsentSurface, AbsentInk, Modifier.weight(1f))
        }
        val n = session.todaySessions.size
        Text(
            if (n == 0) "No session started today." else "Marks summed over $n session${if (n == 1) "" else "s"} today.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DeviceCard(palm: PalmViewModel) {
    val label = when (palm.deviceState) {
        PalmDeviceState.Ready -> "Scanner ready"
        PalmDeviceState.Connecting -> "Scanner connecting"
        PalmDeviceState.Enrolling -> "Scanner enrolling"
        PalmDeviceState.Disconnected -> "Scanner not connected"
        PalmDeviceState.Faulted -> "Scanner fault"
    }
    StatCard {
        Text("Scanner", style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun FailedRow(entry: SyncEntry, onRetry: () -> Unit) {
    StatCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(entry.studentName ?: entry.studentRef, fontWeight = FontWeight.SemiBold)
                Text(
                    "${entry.status.name} - ${entry.method.label()} - ${formatDateTime(entry.capturedAt)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    SyncWording.markReason(entry.lastError),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AbsentInk,
                )
            }
            TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
private fun AuditRow(entry: SyncEntry) {
    val (stateLabel, surface, ink) = when (entry.state) {
        SyncState.Synced -> Triple("Uploaded", VerifiedSurface, VerifiedInk)
        SyncState.Failed -> Triple("Failed", AbsentSurface, AbsentInk)
        SyncState.Pending -> Triple("Waiting", FallbackSurface, FallbackInk)
        SyncState.LocalOnly -> Triple("This phone only", FallbackSurface, FallbackInk)
        SyncState.Practice -> Triple("Practice", FallbackSurface, FallbackInk)
    }
    StatCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(entry.studentName ?: entry.studentRef, fontWeight = FontWeight.SemiBold)
                Text(
                    "${entry.studentRef} - ${formatDateTime(entry.capturedAt)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "${entry.method.label()} - ${if (entry.status == AttendanceStatus.Present) "Present" else "Absent"}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                stateLabel,
                style = MaterialTheme.typography.labelMedium,
                color = ink,
                modifier = Modifier
                    .background(surface, MaterialTheme.shapes.extraLarge)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
