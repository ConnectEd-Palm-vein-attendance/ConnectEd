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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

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
fun ConnectEdApp(
    palm: PalmViewModel = viewModel(),
    session: SessionViewModel = viewModel(),
    enrol: EnrolViewModel = viewModel(),
    sync: SyncViewModel = viewModel(),
) {
    // Upload straight after a learner is added or edited.
    LaunchedEffect(session.learnersVersion) { if (session.learnersVersion > 0) sync.kick() }
    // A learner just got a server ID (or a web edit reached the phone): reload the roster on screen.
    LaunchedEffect(sync.learnersChanged) { if (sync.learnersChanged > 0) session.reloadRoster() }
    // Palm matches come off the vendor thread via PalmViewModel.matches; collecting here delivers
    // them on the main thread to whichever of login / attendance applies.
    LaunchedEffect(palm, session) { palm.matches.collect { session.onPalmMatch(it) } }
    // A locked phone must not keep showing the last person's palm image.
    // Locking also abandons any enrolment in flight (and clears the wizard's half-filled form).
    LaunchedEffect(session.teacher) {
        if (session.teacher == null) {
            palm.clearPreview()
            enrol.reset()
            palm.cancelEnroll()
        }
    }
    // Re-run the cached roster whenever a palm gets linked/unlinked (enrol wizard, device delete).
    LaunchedEffect(palm.linksVersion) { session.reloadRoster() }
    // Auto-lock after 5 idle minutes (SessionViewModel.touch() is reset by any pointer event or scan).
    LaunchedEffect(session.teacher) {
        while (session.teacher != null) {
            delay(10_000)
            // A hand on the sensor mid-scan is activity, even with no touches.
            if (palm.isBusy) session.touch()
            session.checkIdleLock()
        }
    }

    // The delay loop above doesn't tick while the app is backgrounded, so check on return too.
    val lifecycleOwner = LocalLifecycleOwner.current
    // FR-05: the sync VM drains the offline queue on a timer while the app is in the foreground
    // (created here, not in the Sync tab, so it runs whichever tab is showing -- or while locked).
    DisposableEffect(lifecycleOwner, session, palm, sync) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (palm.isBusy) session.touch()
                session.checkIdleLock()
                sync.setForeground(true)
            } else if (event == Lifecycle.Event.ON_PAUSE) {
                sync.setForeground(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            sync.setForeground(false)
        }
    }

    // Root surface paints the theme background and sets the default content colour, so the
    // lock screen and class picker (which sit outside any Scaffold) never fall through to the
    // window's own background -- which is dark on a dark-mode phone while this app's palette is
    // always light (see ConnectEdPalmTheme), leaving dark-green text on dark grey.
    // The pointer observer uses the Initial pass and never consumes: it sees every touch
    // without interfering with children.
    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        session.touch()
                    }
                }
            },
    ) {
        when {
            session.teacher == null -> LockedScreen(session, palm)
            session.activeClass == null -> ClassPickerScreen(session)
            else -> MainTabs()
        }
    }
}

@Composable
private fun MainTabs(session: SessionViewModel = viewModel()) {
    var selected by rememberSaveable { mutableStateOf(AppDestination.Attendance) }

    Scaffold(
        // Nested-Scaffold fix: the default `contentWindowInsets` (WindowInsets.safeDrawing)
        // would otherwise hand the status-bar inset to this Box's padding *and* to
        // AttendanceScreen's own inner Scaffold/TopAppBar (which reserves that same inset
        // itself), doubling the gap above its TopAppBar. Zeroing it here means each tab's
        // own content owns real insets — AttendanceScreen already does via its TopAppBar;
        // the non-Attendance tabs (Learners, New Enrol, Sync & Stats) apply their own top inset. The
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
                        label = {
                            Text(
                                destination.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        },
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
                AppDestination.Attendance -> AttendanceScreen(onOpenSync = { selected = AppDestination.SyncStats })
                AppDestination.Learners -> LearnersScreen(onEnrolPalm = { studentId ->
                    session.pendingEnrolStudentId = studentId
                    selected = AppDestination.NewEnrol
                })
                AppDestination.NewEnrol -> NewEnrolScreen(onGoToAttendance = { selected = AppDestination.Attendance })
                AppDestination.SyncStats -> SyncStatsScreen()
            }
        }
    }
}
