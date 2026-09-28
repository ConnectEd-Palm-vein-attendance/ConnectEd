package com.connected.palm.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HowToReg
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * The four destinations of the bottom nav bar, matching the Stitch reference export's
 * `learners_class_roster` / `live_attendance_*` / `palm_vein_enrollment` / `sync_hardware_status`
 * screens (same label + Material Symbol on all four of those exports' nav bars).
 */
enum class AppDestination(val label: String, val icon: ImageVector) {
    Attendance("Attendance", Icons.Filled.HowToReg),
    Learners("Learners", Icons.Filled.Groups),
    NewEnrol("New Enrol", Icons.Filled.PersonAdd),
    SyncStats("Sync & Stats", Icons.Filled.Sync),
}

/**
 * Nav shell root: a bottom [NavigationBar] over four destinations, each backed by simple
 * in-memory tab-selection state rather than `androidx.navigation:navigation-compose` — this
 * app has no back-stack, deep-link, or multi-screen-per-tab needs yet, and the Gradle deps
 * don't already pull in the nav library, so a `when` on a remembered enum is the smaller
 * addition for four flat, sibling tabs. Revisit if a tab ever grows its own multi-step flow
 * that needs a real back stack (e.g. New Enrol becoming a wizard beyond the Attendance tab's
 * existing capture screen).
 */
@Composable
fun ConnectEdApp() {
    var selected by rememberSaveable { mutableStateOf(AppDestination.Attendance) }

    Scaffold(
        // Nested-Scaffold fix: the default `contentWindowInsets` (WindowInsets.safeDrawing)
        // would otherwise hand the status-bar inset to this Box's padding *and* to
        // AttendanceScreen's own inner Scaffold/TopAppBar (which reserves that same inset
        // itself), doubling the gap above its TopAppBar. Zeroing it here means each tab's
        // own content owns real insets — AttendanceScreen already does via its TopAppBar;
        // the three placeholder tabs apply their own top inset in ComingSoonScreen. The
        // bottomBar below still gets its real measured height reserved regardless of this.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            // DESIGN.md "Physical Edge Framing": a solid top border instead of tonal
            // elevation/shadow, matching the structural-card convention used elsewhere.
            HorizontalDivider(thickness = 2.dp, color = MaterialTheme.colorScheme.outline)
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                AppDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = selected == destination,
                        onClick = { selected = destination },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            indicatorColor = Color.Transparent,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (selected) {
                AppDestination.Attendance -> AttendanceScreen()
                AppDestination.Learners -> LearnersScreen()
                AppDestination.NewEnrol -> NewEnrolScreen()
                AppDestination.SyncStats -> SyncStatsScreen()
            }
        }
    }
}
