package com.connected.palm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.connected.palm.ui.theme.HardwareReady
import com.connected.palm.ui.theme.VerifiedBorder
import com.connected.palm.ui.theme.VerifiedInk
import com.connected.palm.ui.theme.VerifiedSurface

/**
 * Two destinations that have no backing data model yet (learners/classes, sync telemetry — see
 * CLAUDE.md: this app only resolves a scan to a student_id, it doesn't own rosters or sync
 * history). Rather than empty boxes, each gets a real static shell built from the same
 * design-system tokens as the Attendance tab. The third original placeholder here, New Enrol,
 * is now the real wizard in EnrolScreen.kt.
 */
@Composable
private fun placeholderCardColors() =
    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)

@Composable
private fun placeholderCardBorder() =
    BorderStroke(2.dp, MaterialTheme.colorScheme.outline)

@Composable
private fun ComingSoonScreen(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accentSurface: Color,
    accentBorder: Color,
    accentInk: Color,
    body: String,
) {
    Column(
        Modifier
            .fillMaxSize()
            // The outer ConnectEdApp() Scaffold zeroes its contentWindowInsets so it doesn't
            // double up on AttendanceScreen's own TopAppBar inset (see AppShell.kt). This tab
            // has no TopAppBar of its own, so it has to reserve the status-bar inset itself
            // now, or its content would render under the status bar.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineLarge)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = placeholderCardColors(),
            border = placeholderCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(
                Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(accentSurface),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, contentDescription = null, tint = accentBorder)
                }
                Row(
                    Modifier
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(accentSurface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("COMING SOON", style = MaterialTheme.typography.labelMedium, color = accentInk)
                }
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun LearnersScreen() {
    ComingSoonScreen(
        title = "Learners",
        subtitle = "Class roster and per-learner attendance history.",
        icon = Icons.Filled.Groups,
        accentSurface = VerifiedSurface,
        accentBorder = VerifiedBorder,
        accentInk = VerifiedInk,
        body = "A roster view isn't wired up yet — this app currently resolves a scan to " +
            "a student_id and nothing more. Class and attendance records will need their " +
            "own data model before this tab can show real learners.",
    )
}

// NewEnrolScreen used to be a placeholder here; it's now the real wizard in EnrolScreen.kt
// (see NewEnrolScreen there), matched against the Stitch `palm_vein_enrollment` reference.

@Composable
fun SyncStatsScreen() {
    ComingSoonScreen(
        title = "Sync & Stats",
        subtitle = "Offline queue, sync status and device health.",
        icon = Icons.Filled.Sync,
        accentSurface = MaterialTheme.colorScheme.surfaceContainer,
        accentBorder = HardwareReady,
        accentInk = MaterialTheme.colorScheme.onSurface,
        body = "This tab will surface offline-queue and sync status once the app talks to " +
            "a backend. Today it only resolves scans locally — there is nothing to sync yet.",
    )
}
