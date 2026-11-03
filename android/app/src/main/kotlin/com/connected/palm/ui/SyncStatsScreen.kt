package com.connected.palm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.AttendanceStatus
import com.connected.palm.data.MarkMethod
import com.connected.palm.BuildConfig
import com.connected.palm.data.LatencyStats
import com.connected.palm.data.SimMode
import com.connected.palm.data.SyncEntry
import com.connected.palm.data.SyncState
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.ui.theme.AbsentInk
import com.connected.palm.ui.theme.AbsentSurface
import com.connected.palm.ui.theme.FallbackInk
import com.connected.palm.ui.theme.FallbackSurface
import com.connected.palm.ui.theme.VerifiedInk
import com.connected.palm.ui.theme.VerifiedSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Implements: FR-05 (queue status, sync/retry, offline state), FR-06 (idempotent re-send -- retry keeps the key;
// duplicates reconciled shown in the sync history), FR-10 (audit list: learner, timestamp, method, capture
// status), NFR-02 (queue is persistent); capture-to-synced latency per
// CSG-Alignment/Evaluation-and-Performance-Targets.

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
 * Sync & Stats tab. Everything shown is real local data: queue counts/lists/history come from
 * `sync_queue` / `sync_runs` via [SyncViewModel]; today's tally from [SessionViewModel]; scanner
 * state from [PalmViewModel]. The user-facing copy is deliberately neutral ("CSG sync"); the
 * backend underneath is still SimulatedCsgTransport (an on-device pretend server, see that file's
 * note) and the debug-only dev card is where that is exposed ("No backend (stub)" is selectable
 * there, and then "Sync now" sends nothing).
 */
@Composable
fun SyncStatsScreen(
    palm: PalmViewModel = viewModel(),
    session: SessionViewModel = viewModel(),
    sync: SyncViewModel = viewModel(),
) {
    val classId = session.activeClass?.id
    // sessionVersion bumps on every mark/undo/session change, so counts and audit stay live.
    LaunchedEffect(session.sessionVersion, classId) { sync.refresh(classId) }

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
                Text("Sync & Stats", style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Offline queue, sync status and device health.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { QueueCard(sync, classId) }
        item { LatencyCard(sync) }
        item { HistoryCard(sync) }
        item { RosterCard(sync, session) }
        if (BuildConfig.DEBUG) item { DevControlsCard(sync) }
        item { TodayCard(session) }
        item { DeviceCard(palm) }
        if (sync.failed.isNotEmpty()) {
            item { SectionTitle("Failed items (${sync.failed.size})") }
            items(sync.failed, key = { "f${it.queueId}" }) { entry ->
                FailedRow(entry) { sync.retryFailed(entry.queueId, classId) }
            }
        }
        item { SectionTitle("Audit trail" + (session.activeClass?.let { " - ${it.name}" } ?: "")) }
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
        item { AboutSyncFooter() }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

/** Quiet footer; the one place the UI says what the sync service is. Deliberately makes no claim about
 *  the current connection state (the status line above does that). */
@Composable
private fun AboutSyncFooter() {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("About sync", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "Sync uses the school's demo sync service.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))

@Composable
private fun StatCard(content: @Composable () -> Unit) {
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

@Composable
private fun QueueCard(sync: SyncViewModel, classId: Long?) {
    StatCard {
        Text("CSG sync", style = MaterialTheme.typography.titleMedium)
        // One status line: syncing progress > offline > connected. All values come from VM state (no DB reads here).
        val progress = sync.progress
        val lastRun = sync.runs.firstOrNull()
        val lastRunHadProblems = lastRun != null && (lastRun.failed > 0 || lastRun.retried > 0 || lastRun.outcome == "Offline")
        val status = when {
            progress != null -> "Syncing ${progress.sent} of ${progress.total}"
            sync.isOffline -> "Offline - ${sync.counts.pending} waiting"
            !sync.useSimulated -> "Sync paused"
            sync.counts.failed > 0 || lastRunHadProblems -> "Last attempt had errors"
            sync.counts.pending > 0 -> "Waiting to sync"
            // "Connected" is only claimed after something really synced and the latest run was clean.
            sync.lastSyncedAt != null && lastRun != null -> "Connected"
            else -> "Ready"
        }
        Text(status, style = MaterialTheme.typography.titleLarge)
        Text(
            sync.lastSyncedAt?.let { "Last synced ${formatAgo(it)}" } ?: "Nothing synced yet",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tile("Pending", sync.counts.pending, FallbackSurface, FallbackInk, Modifier.weight(1f))
            Tile("Synced", sync.counts.synced, VerifiedSurface, VerifiedInk, Modifier.weight(1f))
            Tile("Failed", sync.counts.failed, AbsentSurface, AbsentInk, Modifier.weight(1f))
        }
        sync.lastOutcome?.let {
            Text("Last result: $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (sync.counts.localOnly > 0) {
            Text(
                "Local only: ${sync.counts.localOnly} mark${if (sync.counts.localOnly == 1) "" else "s"} for learners added on this phone " +
                    "(no CSG student ID). They are kept here and not sent.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        sync.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        Text(
            "Syncs automatically while the app is open, and as soon as the connection returns.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { sync.syncNow(classId) }, enabled = !sync.syncing, shape = MaterialTheme.shapes.small) {
                Text(if (sync.syncing) "Syncing..." else "Sync now")
            }
            if (sync.counts.failed > 0) {
                OutlinedButton(
                    onClick = { sync.retryFailed(null, classId) },
                    enabled = !sync.syncing,
                    shape = MaterialTheme.shapes.small,
                ) { Text("Retry all failed") }
            }
        }
    }
}

@Composable
private fun LatencyRow(title: String, stats: LatencyStats?) {
    Text(title, style = MaterialTheme.typography.labelLarge)
    if (stats == null) {
        Text("No synced records yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextTile("Median", formatDuration(stats.medianMs), Modifier.weight(1f))
            TextTile("Worst", formatDuration(stats.worstMs), Modifier.weight(1f))
        }
        Text(
            "${stats.count} synced record${if (stats.count == 1) "" else "s"}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Capture-to-synced time (captured_at -> synced_at); includes any time spent waiting offline. */
@Composable
private fun LatencyCard(sync: SyncViewModel) {
    StatCard {
        Text("Capture to synced", style = MaterialTheme.typography.titleMedium)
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
                    "${formatDateTime(run.startedAt)} - ${run.outcome}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${run.attempted} attempted, ${run.acked} confirmed, " +
                        "${run.duplicates} duplicate${if (run.duplicates == 1) "" else "s"} reconciled, " +
                        "${run.retried} to retry, ${run.failed} failed",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RosterCard(sync: SyncViewModel, session: SessionViewModel) {
    StatCard {
        Text("Roster", style = MaterialTheme.typography.titleMedium)
        Text(
            (session.activeSchool?.let { "${it.name} (${it.schoolId})" } ?: "No school selected") +
                ". Learner names are simulated; student IDs are the real keys.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = { sync.refreshRoster(session.activeSchool?.schoolId) { session.reloadRoster() } },
            enabled = session.activeSchool != null,
            shape = MaterialTheme.shapes.small,
        ) { Text("Refresh roster") }
    }
}

/** Debug builds only: pick the backend and inject failures to exercise retry/duplicate/reject paths. */
@Composable
private fun DevControlsCard(sync: SyncViewModel) {
    StatCard {
        Text("Dev controls (debug build)", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = sync.useSimulated, onCheckedChange = { sync.chooseSimulated(it) })
            Text(if (sync.useSimulated) "Simulated CSG" else "No backend (stub)", modifier = Modifier.weight(1f))
        }
        if (sync.useSimulated) {
            Text("Simulated network mode", style = MaterialTheme.typography.labelLarge)
            SimMode.entries.forEach { mode ->
                FilterChip(
                    selected = sync.simMode == mode,
                    onClick = { sync.chooseSimMode(mode) },
                    label = { Text(mode.label) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Simulated server holds ${sync.serverRecords} record${if (sync.serverRecords == 1) "" else "s"} " +
                    "(${sync.serverMutations} accepted mutation${if (sync.serverMutations == 1) "" else "s"}). ${sync.backendDescription}.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { sync.resetSimServer() }) { Text("Clear simulated server") }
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
        Text("Device", style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (palm.sdkVersion.isNotBlank()) {
            Text(
                "SDK ${palm.sdkVersion}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
                    "${entry.attemptCount} attempt${if (entry.attemptCount == 1) "" else "s"}" +
                        (entry.lastError?.let { " - $it" } ?: ""),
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
        SyncState.Synced -> Triple("Synced", VerifiedSurface, VerifiedInk)
        SyncState.Failed -> Triple("Failed", AbsentSurface, AbsentInk)
        SyncState.Pending -> Triple("Pending", FallbackSurface, FallbackInk)
        SyncState.LocalOnly -> Triple("Local only", FallbackSurface, FallbackInk)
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
