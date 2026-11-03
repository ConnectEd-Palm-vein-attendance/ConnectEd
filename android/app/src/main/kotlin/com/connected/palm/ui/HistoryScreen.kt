package com.connected.palm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.AttendanceStatus
import com.connected.palm.data.MarkMethod
import com.connected.palm.data.SessionRosterRow
import com.connected.palm.data.SessionSummary
import com.connected.palm.ui.theme.AbsentInk
import com.connected.palm.ui.theme.AbsentSurface
import com.connected.palm.ui.theme.VerifiedInk
import com.connected.palm.ui.theme.VerifiedSurface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "Mon, 12 Oct 2026" from a yyyy-MM-dd session key (falls back to the raw key). */
internal fun formatDay(key: String): String = runCatching {
    val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(key)!!
    SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(parsed)
}.getOrDefault(key)

internal fun formatTime(millis: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(millis))

/**
 * The "History" segment of the Attendance page: every attendance session of the viewed class,
 * newest first, read-only.
 * Real: all of it comes from the sessions/attendance tables via [SessionViewModel]. Today's
 * in-progress session offers Continue (back to the Today segment); nothing here can write marks,
 * and past days cannot be reopened.
 */
@Composable
fun HistoryContent(
    session: SessionViewModel = viewModel(),
    modifier: Modifier = Modifier,
    onContinue: () -> Unit = {},
) {
    val shown = session.historyClass ?: session.activeClass
    LaunchedEffect(session.sessionVersion, shown?.id) { session.refreshHistory() }

    Column(
        modifier.padding(horizontal = 16.dp).padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (session.classes.size > 1) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                session.classes.forEach { cls ->
                    if (cls.id == shown?.id) {
                        Button(onClick = { session.showHistoryClass(cls) }, shape = MaterialTheme.shapes.small) { Text(cls.name) }
                    } else {
                        OutlinedButton(onClick = { session.showHistoryClass(cls) }, shape = MaterialTheme.shapes.small) { Text(cls.name) }
                    }
                }
            }
        }

        val openSession = session.historyDetailSession
        if (openSession != null) {
            DayDetail(session, openSession)
        } else {
            Text(
                "${shown?.name.orEmpty()} • ${session.history.size} session${if (session.history.size == 1) "" else "s"}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (session.history.isEmpty()) {
                Text(
                    "No attendance sessions yet. Start one from the Attendance tab.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(session.history, key = { it.session.id }) { summary ->
                    val rosterSize = if (shown?.id == session.activeClass?.id) session.students.size else summary.present + summary.absent
                    SessionRow(
                        summary = summary,
                        rosterSize = rosterSize,
                        canContinue = summary.session.isOpen &&
                            summary.session.sessionDate == session.todayKey() &&
                            shown?.id == session.activeClass?.id,
                        onOpen = { session.openHistorySession(summary.session) },
                        onContinue = onContinue,
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionRow(summary: SessionSummary, rosterSize: Int, canContinue: Boolean, onOpen: () -> Unit, onContinue: () -> Unit) {
    val s = summary.session
    val denominator = if (s.isOpen) rosterSize else summary.present + summary.absent
    val turnout = if (denominator > 0) summary.present * 100 / denominator else 0
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatDay(s.sessionDate) + (s.title?.let { " \u2022 $it" } ?: ""),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(inProgress = s.isOpen)
            }
            Text(
                "Started ${formatTime(s.startedAt)}" + (s.endedAt?.let { " • Ended ${formatTime(it)}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Present ${summary.present} • Absent ${summary.absent} • $turnout% turnout",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (canContinue) {
                Button(
                    onClick = onContinue,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.heightIn(min = 44.dp),
                ) { Text("Continue") }
            }
        }
    }
}

@Composable
private fun StatusChip(inProgress: Boolean) {
    Box(
        Modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(if (inProgress) VerifiedSurface else MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            if (inProgress) "In progress" else "Ended",
            style = MaterialTheme.typography.labelMedium,
            color = if (inProgress) VerifiedInk else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Read-only roster of one day: each learner's status, method and time marked. */
@Composable
private fun DayDetail(session: SessionViewModel, detail: com.connected.palm.data.AttendanceSession) {
    TextButton(onClick = { session.closeHistoryDay() }) { Text("← All sessions") }
    Text(formatDay(detail.sessionDate) + (detail.title?.let { " \u2022 $it" } ?: ""), style = MaterialTheme.typography.titleLarge)
    LazyColumn(
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(session.historyDetail, key = { it.student.id }) { row -> DetailRow(row) }
    }
}

@Composable
private fun DetailRow(row: SessionRosterRow) {
    val mark = row.mark
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f, fill = false)) {
            Text(row.student.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                row.student.admissionLine(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            val (label, bg, ink) = when {
                mark == null -> Triple("NOT MARKED", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant)
                mark.status == AttendanceStatus.Present ->
                    Triple(
                        when (mark.method) {
                            MarkMethod.Palm -> "PRESENT (PALM)"
                            MarkMethod.Qr -> "PRESENT (QR)"
                            MarkMethod.Manual -> "PRESENT (MANUAL)"
                        },
                        VerifiedSurface, VerifiedInk,
                    )
                else -> Triple("ABSENT", AbsentSurface, AbsentInk)
            }
            Box(Modifier.clip(MaterialTheme.shapes.extraSmall).background(bg).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = ink)
            }
            if (mark != null) {
                Text(formatTime(mark.markedAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
