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
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.Student
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmScanner
import com.connected.palm.palm.PalmZone
import com.connected.palm.ui.theme.Adjust
import com.connected.palm.ui.theme.Danger
import kotlinx.coroutines.launch
import com.connected.palm.ui.theme.Good
import com.connected.palm.ui.theme.Idle
import kotlin.math.roundToInt

/**
 * The "New Enrol" tab: enrolment ONLY, as a step-by-step capture wizard matching the Stitch
 * `palm_vein_enrollment` reference screen. There is no learner list here: step 1 is one form (or,
 * for an existing learner handed over by the Learners tab's "Enrol palm", one summary card), then
 * consent, then the palm scan. Wizard state lives in [EnrolViewModel] so it survives leaving the
 * tab; the scan itself is [PalmViewModel.enroll].
 *
 * Real vs. cosmetic, read this before changing anything below:
 *  - Real: the form and its validation (SessionViewModel.addStudent), the consent checkbox
 *    (local/session-only, see [ConsentRow]), scanner connection state, live distance/position
 *    ([TargetZoneGauge]), the capture-progress ring and 5-dot stepper ([CaptureRing]/
 *    [CaptureDotsRow] -- driven by [PalmViewModel.enrollCaptures], genuine per-capture SDK
 *    telemetry from `JXPalmApiListener.onEnroll`'s `times` argument; see
 *    [PalmScanner.enrollCaptures]'s doc), and the final outcome ([ResultStep] -- straight from
 *    [PalmViewModel.resultKind]/resultText, reported only after store + link + matcher update).
 *  - Cosmetic, matching the Stitch layout only: the tip chips ("Spread fingers gently" / "Flat
 *    like a leaf") and the coaching copy's exact wording. Nothing here fabricates a percentage,
 *    pass count or star rating that isn't backed by the real capture count above.
 *  - Dropped from the Stitch mock on purpose: a fabricated "Consent on file" verified badge (no
 *    consent system of record exists here -- see CLAUDE.md, this app is a bounded edge adapter)
 *    and the literal "3 passes" framing (the SDK does 5 raw captures per enrol, not 3 -- see
 *    [PalmScanner.ENROLL_CAPTURES_TOTAL]).
 */
@Composable
fun NewEnrolScreen(
    vm: PalmViewModel = viewModel(),
    session: SessionViewModel = viewModel(),
    enrol: EnrolViewModel = viewModel(),
    onGoToAttendance: () -> Unit = {},
) {
    val student = session.students.firstOrNull { it.id == enrol.studentId }
    val displayName = student?.name ?: enrol.name.trim()

    // "Enrol palm" on a Learners row hands its learner over here: preselect it and start fresh.
    LaunchedEffect(session.pendingEnrolStudentId) {
        session.pendingEnrolStudentId?.let { id ->
            enrol.preselect(id)
            session.pendingEnrolStudentId = null
        }
    }

    // A remembered learner that has since been deleted (or isn't in this class) falls back to
    // the blank form, with a visible note.
    val stale = enrol.studentId != null && student == null && session.activeClass != null && session.students.isNotEmpty()
    LaunchedEffect(stale) { if (stale) enrol.dropStale() }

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
            "Follow the three steps below, in order.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        StepProgressHeader(enrol.step)

        when (enrol.step) {
            EnrolStep.Details -> DetailsStep(
                vm = vm,
                existing = student,
                name = enrol.name,
                onName = { enrol.name = it },
                admissionNo = enrol.admissionNo,
                onAdmissionNo = { enrol.admissionNo = it },
                desk = enrol.desk,
                onDesk = { enrol.desk = it },
                error = enrol.formError,
                notice = enrol.notice,
                creating = enrol.creating,
                onChangeLearner = { enrol.changeLearner() },
                consentAcknowledged = enrol.consentAcknowledged,
                onConsentChange = { enrol.consentAcknowledged = it },
                onStart = { enrol.start(vm, session) },
            )
            EnrolStep.Scan -> ScanStep(
                vm = vm,
                name = displayName,
                consentAcknowledged = enrol.consentAcknowledged,
                onCancel = { enrol.cancel(vm) },
            )
            EnrolStep.Result -> ResultStep(
                vm = vm,
                learnerName = displayName,
                onRetry = { enrol.retry() },
                onEnrolAnother = { enrol.reset() },
                onGoToAttendance = {
                    enrol.reset()
                    onGoToAttendance()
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

/** Real wizard position (this screen's own local step, not SDK state): a numbered stepper so the
 *  order -- details, then scan, then result -- is obvious at a glance. Finished steps show a tick,
 *  the current step is filled and bold, upcoming steps are outlined and muted. */
@Composable
private fun StepProgressHeader(step: EnrolStep) {
    val steps = EnrolStep.entries
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.outlineVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            steps.forEachIndexed { i, s ->
                val done = s.index < step.index
                val current = s == step
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (done || current) primary else MaterialTheme.colorScheme.surface)
                        .border(2.dp, if (done || current) primary else muted, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) {
                        Icon(Icons.Filled.Check, contentDescription = "Done", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                    } else {
                        Text(
                            "${s.index}",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (i < steps.lastIndex) {
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .padding(horizontal = 6.dp)
                            .clip(MaterialTheme.shapes.extraLarge)
                            .background(if (done) primary else muted),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            steps.forEach { s ->
                val current = s == step
                Text(
                    s.label,
                    style = if (current) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
                    color = if (current) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = when (s) {
                        steps.first() -> TextAlign.Start
                        steps.last() -> TextAlign.End
                        else -> TextAlign.Center
                    },
                    modifier = Modifier.weight(1f),
                )
            }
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

/**
 * One focused form -- no learner list. New learner: name, admission no., optional desk (same
 * validation and limits as SessionViewModel.addStudent, errors shown inline), plus consent. An
 * existing learner (handed over by the Learners tab, or the row a failed scan already created)
 * replaces the fields with a single summary card, so a retry reuses that row. All real; the
 * consent box is the same session-only gate as before (see [ConsentRow]).
 */
@Composable
private fun DetailsStep(
    vm: PalmViewModel,
    existing: Student?,
    name: String,
    onName: (String) -> Unit,
    admissionNo: String,
    onAdmissionNo: (String) -> Unit,
    desk: String,
    onDesk: (String) -> Unit,
    error: String?,
    notice: String?,
    creating: Boolean,
    onChangeLearner: () -> Unit,
    consentAcknowledged: Boolean,
    onConsentChange: (Boolean) -> Unit,
    onStart: () -> Unit,
) {
    val alreadyLinked = existing?.palmUserId != null
    val haveLearner = existing != null || (name.isNotBlank() && admissionNo.isNotBlank())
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
                if (existing != null) {
                    LearnerSummary(existing)
                    if (alreadyLinked) {
                        Text(
                            "This learner already has a palm enrolled. Remove it from the Learners tab first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Danger,
                        )
                    }
                    TextButton(onClick = onChangeLearner) { Text("Enrol a different learner") }
                } else {
                    LearnerFormFields(name, onName, admissionNo, onAdmissionNo, desk, onDesk)
                }
                notice?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }
                ConsentRow(consentAcknowledged, onConsentChange)
            }
        }

        Button(
            onClick = onStart,
            enabled = vm.canEnrol && haveLearner && !alreadyLinked && consentAcknowledged && !creating,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Text(if (vm.isBusy || creating) "Enrolling\u2026" else "Start Palm Scan")
        }

        DisabledQrFallbackLink()
    }
}

/** Name, ADM and desk of the one learner being enrolled -- real roster data. */
@Composable
private fun LearnerSummary(student: Student) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(initialsOf(student.name), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column {
            Text(student.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
            Text(student.admissionLine(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
                EnrolCapturePanel(vm)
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
            val initials = initialsOf(name).ifEmpty { "?" }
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

/** Real: reflects [PalmViewModel.deviceState] and the same real capture fraction as
 *  [CaptureRing], not a copy of the Stitch mock's static "75%". */
@Composable
private fun ScanStatusBar(vm: PalmViewModel) {
    val pct = (vm.enrollCaptures * 100 / PalmScanner.ENROLL_CAPTURES_TOTAL)
    val label = when {
        vm.deviceState == PalmDeviceState.Enrolling && vm.palmPosition == PalmPosition.Good -> "Holding Steady • Capturing ($pct%)"
        vm.deviceState == PalmDeviceState.Enrolling -> "Position Your Palm • Capturing ($pct%)"
        vm.isBusy -> "Saving\u2026"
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
 *  "complete" state layered over a real failure. On success the learner is already linked and in
 *  the matcher, so "Go to Attendance" can scan them straight away; on failure the learner row is
 *  kept ("no palm yet") and Try again reuses it. */
@Composable
private fun ResultStep(
    vm: PalmViewModel,
    learnerName: String,
    onRetry: () -> Unit,
    onEnrolAnother: () -> Unit,
    onGoToAttendance: () -> Unit,
) {
    // isBusy stays true until store + link + matcher update are all done, so a failure (or a
    // success) is never shown early; in the meantime this reads as "finishing".
    if (vm.isBusy) {
        Text(
            "Finishing\u2026 saving ${learnerName.ifBlank { "the palm" }}.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
            textAlign = TextAlign.Center,
        )
        return
    }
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
            if (success) "Palm enrolled" else "Enrolment failed",
            style = MaterialTheme.typography.headlineSmall,
        )
        if (learnerName.isNotBlank()) {
            Text(learnerName, style = MaterialTheme.typography.titleMedium)
        }
        Text(
            vm.resultText.ifBlank { if (success) "Palm enrolled." else "Something went wrong." },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (success) {
            Button(
                onClick = onGoToAttendance,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Go to Attendance") }
            OutlinedButton(
                onClick = onEnrolAnother,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Enrol another learner") }
        } else {
            Button(
                onClick = onRetry,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Try again") }
            OutlinedButton(
                onClick = onEnrolAnother,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Enrol another learner") }
        }
    }
}
