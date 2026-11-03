package com.connected.palm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FrontHand
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.data.Student
import com.connected.palm.ui.theme.Danger
import com.connected.palm.ui.theme.VerifiedBorder
import com.connected.palm.ui.theme.VerifiedInk
import com.connected.palm.ui.theme.VerifiedSurface
import kotlinx.coroutines.launch

/** Up to two initials, taken by code point so emoji / other supplementary characters aren't split. */
internal fun initialsOf(name: String): String =
    name.trim().split(" ").filter { it.isNotBlank() }.take(2)
        .joinToString("") { String(Character.toChars(it.codePointAt(0))).uppercase() }

/** "ADM #0413 • Desk 4", dropping the desk part when the teacher left it blank. Rostered learners
 *  show their CSG student_id instead, and flag a generated (demo) name. */
internal fun Student.admissionLine(): String =
    if (csgStudentId != null) csgStudentId + if (nameSimulated) " • simulated name" else ""
    else "ADM #$admissionNo" + if (desk.isNotBlank()) " • $desk" else ""

/**
 * The "Learners" tab: the active class's real roster (from [SessionViewModel]) with which
 * students already have a palm linked. Real: every row, the linked/not-linked badge, and all
 * add/edit/delete actions (SQLite via SessionViewModel). Only learners a teacher added in-app can
 * be edited or removed; seeded demo learners are read-only. "Enrol palm" hands the learner to the
 * New Enrol tab via [onEnrolPalm].
 */
@Composable
fun LearnersScreen(
    session: SessionViewModel = viewModel(),
    palm: PalmViewModel = viewModel(),
    onEnrolPalm: (studentId: Long) -> Unit = {},
) {
    val linked = session.students.count { it.palmUserId != null }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Student?>(null) }
    var deleting by remember { mutableStateOf<Pair<Student, Int>?>(null) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    var removingPalm by remember { mutableStateOf<Student?>(null) }
    val qrSharer = rememberQrCardSharer(session)
    // Live search over name, admission no. and desk; survives rotation/recomposition.
    var query by rememberSaveable { mutableStateOf("") }
    val needle = query.trim().lowercase()
    val visible = remember(session.students.toList(), needle) {
        if (needle.isEmpty()) session.students.toList()
        else session.students.filter {
            it.name.lowercase().contains(needle) || it.admissionNo.lowercase().contains(needle) || it.desk.lowercase().contains(needle)
        }
    }
    val scope = rememberCoroutineScope()

    Column(
        Modifier
            .fillMaxSize()
            // Same nested-Scaffold-inset fix SyncStatsScreen uses (see SyncStatsScreen.kt).
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Learners", style = MaterialTheme.typography.headlineLarge)
            Button(
                onClick = { adding = true },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add learner")
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(60) },
            placeholder = { Text("Search name, admission no. or desk") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear search") }
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        )
        Text(
            "${session.activeClass?.name.orEmpty()}" + (session.activeSchool?.let { " (${it.name})" } ?: "") + " • " +
                (if (needle.isEmpty()) "${session.students.size} learners" else "${visible.size} of ${session.students.size} learners") +
                " • $linked with a palm linked",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        deleteError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }
        qrSharer.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }
        // FR-03: one PDF sheet of QR cards (6 per page) for the whole active class.
        OutlinedButton(
            onClick = { qrSharer.share(session.students.toList()) },
            enabled = session.students.isNotEmpty() && !qrSharer.busy,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Filled.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (qrSharer.busy) "Preparing cards…" else "Print class QR cards")
        }
        Card(
            Modifier.fillMaxWidth().weight(1f),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (visible.isEmpty() && needle.isNotEmpty()) {
                    item(key = "no-match") {
                        Text(
                            "No learners match",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        )
                    }
                }
                items(visible, key = { it.id }) { student ->
                    LearnerRow(
                        student = student,
                        onEnrolPalm = { onEnrolPalm(student.id) },
                        onQrCard = { qrSharer.share(listOf(student)) },
                        onRemovePalm = { removingPalm = student },
                        onEdit = { editing = student },
                        onDelete = {
                            scope.launch { deleting = student to session.attendanceCount(student) }
                        },
                    )
                }
            }
        }
    }

    if (adding) {
        LearnerDialog(
            title = "Add learner",
            initial = null,
            session = session,
            onDismiss = { adding = false },
            onSaved = { saved, enrolNow ->
                adding = false
                if (enrolNow) onEnrolPalm(saved.id)
            },
        )
    }
    editing?.let { target ->
        LearnerDialog(
            title = "Edit learner",
            initial = target,
            session = session,
            onDismiss = { editing = null },
            onSaved = { _, _ -> editing = null },
        )
    }
    // The deliberate escape hatch for re-enrolment: unlink + delete the template, then enrol is allowed again.
    removingPalm?.let { target ->
        AlertDialog(
            onDismissRequest = { removingPalm = null },
            title = { Text("Remove ${target.name}'s palm?") },
            text = { Text("The enrolled palm is deleted from this device. ${target.name} stays on the roster and can be enrolled again.") },
            confirmButton = {
                TextButton(onClick = {
                    removingPalm = null
                    scope.launch {
                        val id = target.palmUserId
                        if (id != null && !palm.removePalmUser(id)) {
                            deleteError = "Couldn't remove ${target.name}'s palm. Try again."
                        } else {
                            deleteError = null
                        }
                    }
                }) { Text("Remove palm", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { removingPalm = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { (target, records) ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Remove ${target.name}?") },
            text = {
                Text(
                    buildString {
                        if (records > 0) append("This also deletes $records attendance record${if (records == 1) "" else "s"}. ")
                        if (target.palmUserId != null) append("Their enrolled palm is removed from this device. ")
                        append("This can't be undone.")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    // One coroutine, in order: palm user (by id, straight from the DB/matcher),
                    // then the student row. Never claims the palm was removed unless it was.
                    scope.launch {
                        var palmRemoved = false
                        val palmId = target.palmUserId
                        if (palmId != null) {
                            palmRemoved = palm.removePalmUser(palmId)
                            if (!palmRemoved) {
                                deleteError = "Couldn't remove ${target.name}'s palm, so the learner was kept."
                                return@launch
                            }
                        }
                        if (!session.deleteStudent(target)) {
                            deleteError = (if (palmRemoved) "${target.name}'s palm was removed, but " else "") +
                                "${target.name} couldn't be deleted. Try again."
                        }
                    }
                }) { Text("Remove", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** Name / admission no. / optional desk. Shared by the add + edit dialogs here and New Enrol's
 *  inline "Add new learner" form. */
@Composable
internal fun LearnerFormFields(
    name: String,
    onName: (String) -> Unit,
    admissionNo: String,
    onAdmissionNo: (String) -> Unit,
    desk: String,
    onDesk: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = onName,
            label = { Text("Full name") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        )
        OutlinedTextField(
            value = admissionNo,
            onValueChange = onAdmissionNo,
            label = { Text("Admission no.") },
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Text),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        )
        OutlinedTextField(
            value = desk,
            onValueChange = onDesk,
            label = { Text("Desk (optional)") },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        )
    }
}

/** Add (initial == null) or edit one learner of the active class. [onSaved] gets the saved
 *  learner and whether "Save & enrol palm" was chosen. */
@Composable
private fun LearnerDialog(
    title: String,
    initial: Student?,
    session: SessionViewModel,
    onDismiss: () -> Unit,
    onSaved: (Student, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var admissionNo by remember { mutableStateOf(initial?.admissionNo.orEmpty()) }
    var desk by remember { mutableStateOf(initial?.desk.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun save(enrolNow: Boolean) {
        saving = true
        error = null
        scope.launch {
            val result = if (initial == null) session.addStudent(name, admissionNo, desk)
            else session.updateStudent(initial, name, admissionNo, desk)
            saving = false
            when (result) {
                is StudentEdit.Ok -> onSaved(result.student, enrolNow)
                is StudentEdit.Invalid -> error = result.message
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LearnerFormFields(name, { name = it }, admissionNo, { admissionNo = it }, desk, { desk = it })
                error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initial == null) {
                    TextButton(onClick = { save(true) }, enabled = !saving) { Text("Save & enrol palm") }
                }
                TextButton(onClick = { save(false) }, enabled = !saving) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") } },
    )
}

@Composable
private fun LearnerRow(student: Student, onEnrolPalm: () -> Unit, onQrCard: () -> Unit, onRemovePalm: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val initials = initialsOf(student.name)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f, fill = false),
            ) {
                Box(
                    Modifier.size(40.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(initials, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column {
                    Text(student.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(
                        student.admissionLine(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (student.palmUserId != null) {
                Row(
                    Modifier.clip(MaterialTheme.shapes.extraSmall).background(VerifiedSurface).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = VerifiedBorder, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("PALM LINKED", style = MaterialTheme.typography.labelMedium, color = VerifiedInk)
                }
            } else {
                Box(
                    Modifier.clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text("NO PALM", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        run {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (student.palmUserId == null) {
                    OutlinedButton(
                        onClick = onEnrolPalm,
                        shape = MaterialTheme.shapes.small,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Icon(Icons.Filled.FrontHand, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Enrol palm", style = MaterialTheme.typography.labelMedium)
                    }
                }
                IconButton(onClick = onQrCard) { Icon(Icons.Filled.QrCode2, contentDescription = "Print QR card for ${student.name}") }
                if (student.palmUserId != null) {
                    TextButton(onClick = onRemovePalm) { Text("Remove palm", color = Danger) }
                }
                if (student.addedByTeacher) {
                    IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = "Edit ${student.name}") }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove ${student.name}", tint = Danger)
                    }
                }
            }
        }
    }
}
