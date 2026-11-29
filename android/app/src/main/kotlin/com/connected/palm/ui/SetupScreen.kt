package com.connected.palm.ui

import android.database.sqlite.SQLiteException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.connected.palm.BuildConfig
import com.connected.palm.data.SimMode
import com.connected.palm.ui.theme.AbsentInk
import kotlinx.coroutines.launch

/**
 * Sync setup, reached by holding the "Sync & Stats" heading (then the teacher's PIN): the cloud
 * service, a manual class-list refresh, technical details and, in debug builds with nothing set up, the
 * simulator controls. Without a setup, debug builds run SimulatedCsgTransport until it is switched off;
 * release builds have no backend. No address or key is built into the APK.
 */
@Composable
fun SetupScreen(
    palm: PalmViewModel,
    session: SessionViewModel,
    sync: SyncViewModel,
    onClose: () -> Unit,
) {
    val classId = session.activeClass?.id
    BackHandler(onBack = onClose)
    // Leaving Setup (or the app locking) abandons an unconfirmed change.
    DisposableEffect(sync) {
        onDispose { sync.cancelServerChange() }
    }
    sync.serverChange?.let { change ->
        ConfirmServerChange(change, session, onCancel = { sync.cancelServerChange() }) { sync.confirmServerChange(classId) }
    }

    LazyColumn(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Setup", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Done") }
            }
        }
        item { CloudCard(sync, session) }
        item { RosterCard(sync, session) }
        if (BuildConfig.DEBUG && sync.cloud == null && sync.outdated == null) item { DevControlsCard(sync) }
        item { DetailsCard(sync, palm) }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun DetailsCard(sync: SyncViewModel, palm: PalmViewModel) {
    StatCard {
        Text("Technical details", style = MaterialTheme.typography.titleMedium)
        val lines = listOfNotNull(
            when {
                // Only a debug build can hold an http address, and only a loopback one.
                sync.cloud?.url?.startsWith("http://") == true ->
                    "Debug build: records are sent over plain HTTP to a test service through this phone's localhost."
                sync.cloud != null -> "Attendance, and learners added on this phone, are sent to AWS AppSync over HTTPS."
                sync.useSimulated -> "Simulator in use: marks stay on this phone."
                else -> "No cloud service is set up."
            },
            sync.lastOutcome?.let { "Last attendance result: $it" },
            sync.blocked?.let { "Refused: $it" },
            if (sync.counts.otherSchool > 0) {
                "${sync.counts.otherSchool} pending for another school; this phone is set up for ${sync.cloud?.schoolId.orEmpty()}."
            } else null,
            palm.sdkVersion.takeIf { it.isNotBlank() }?.let { "Scanner SDK $it" },
        )
        lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        sync.failed.forEach { entry ->
            entry.lastError?.let { Text("${entry.studentRef}: $it", style = MaterialTheme.typography.bodySmall, color = AbsentInk) }
        }
    }
}

/** The cloud service (AWS AppSync): address, API key and the school this phone syncs. The key is
 *  write-only here: it is never shown again, and the field is not kept in saved instance state. */
@Composable
private fun CloudCard(sync: SyncViewModel, session: SessionViewModel) {
    val cloud = sync.cloud
    val old = sync.outdated
    // A change taking effect resets the form.
    var editing by rememberSaveable(sync.serverRevision) { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable(sync.serverRevision) { mutableStateOf<String?>(null) }
    var key by remember(sync.serverRevision) { mutableStateOf("") }
    val savedUrl = cloud?.url ?: old?.url
    val schoolId = chosen ?: cloud?.schoolId ?: old?.schoolId ?: session.activeSchool?.schoolId
    val school = session.schools.firstOrNull { it.schoolId == schoolId }
    StatCard {
        Text("Cloud sync (AWS AppSync)", style = MaterialTheme.typography.titleMedium)
        if (cloud != null) {
            Text(cloud.url, style = MaterialTheme.typography.bodyLarge)
            Text(
                "School: ${cloud.schoolName?.takeIf { it.isNotBlank() } ?: cloud.schoolId} (${cloud.schoolId})",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val showForm = cloud == null || editing || sync.keyUnreadable || sync.blocked != null
        if (showForm) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("GraphQL URL (https://...amazonaws.com/graphql)") },
                placeholder = savedUrl?.let { url -> { Text(url) } },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrect = false),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text(if (old?.apiKey != null) "API key (blank = the saved one)" else "API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrect = false),
                modifier = Modifier.fillMaxWidth(),
            )
            Text("School this phone is for", style = MaterialTheme.typography.labelLarge)
            session.schools.forEach { s ->
                FilterChip(
                    selected = s.schoolId == schoolId,
                    onClick = { chosen = s.schoolId },
                    label = { Text("${s.name} (${s.schoolId})") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Connecting checks the address, key and school with the service. Marks that were only synced in " +
                    "simulation, or to a different server, are then queued and uploaded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = { sync.requestConnect(address.ifBlank { savedUrl.orEmpty() }, key, school?.schoolId, school?.name) },
                enabled = !sync.connecting && school != null && (key.isNotBlank() || old?.apiKey != null) &&
                    (address.isNotBlank() || savedUrl != null),
                shape = MaterialTheme.shapes.small,
            ) { Text(if (sync.connecting) "Connecting..." else "Connect") }
        }
        sync.cloudMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
        if (cloud != null || old != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (cloud != null && !showForm) {
                    OutlinedButton(onClick = { editing = true }, shape = MaterialTheme.shapes.small) {
                        Text("Change")
                    }
                }
                TextButton(onClick = { sync.requestRemove() }, enabled = !sync.connecting) {
                    Text("Remove setup")
                }
            }
        }
    }
}

/** States the host and what will be uploaded before a setup change takes effect. */
@Composable
private fun ConfirmServerChange(change: ServerChange, session: SessionViewModel, onCancel: () -> Unit, onConfirmed: () -> Unit) {
    fun marks(n: Int) = "$n mark${if (n == 1) "" else "s"}"
    ConfirmWithPin(
        key = change,
        title = if (change.remove) "Remove cloud sync?" else "Send records to this cloud service?",
        confirmLabel = if (change.remove) "Remove" else "Send",
        session = session,
        onCancel = onCancel,
        onConfirmed = onConfirmed,
    ) {
        Text(change.host, fontWeight = FontWeight.Bold)
        Text(change.school)
        if (change.remove) {
            Text("Nothing is re-sent. ${marks(change.preview.waiting)} waiting will stay on this phone, unsent.")
        } else {
            Text("${marks(change.preview.resend)} will be re-sent, and ${marks(change.preview.waiting)} already waiting will be sent.")
            val added = change.preview.learners
            if (added > 0) {
                Text("$added learner${if (added == 1) "" else "s"} added on this phone will be sent too (name, class and admission number).")
            }
            if (change.preview.heldOtherSchool > 0) {
                Text("${marks(change.preview.heldOtherSchool)} of other schools will be re-queued but held on this phone.")
            }
            Text("Palm data, PINs and teacher details are never sent.")
        }
    }
}

/** A confirmation that also asks for the signed-in teacher's PIN (the lock screen's check, with its
 *  lockout). A teacher with no PIN set only gets the confirmation. [key] resets the entry. */
@Composable
internal fun ConfirmWithPin(
    key: Any,
    title: String,
    confirmLabel: String,
    session: SessionViewModel,
    onCancel: () -> Unit,
    onConfirmed: () -> Unit,
    details: @Composable ColumnScope.() -> Unit,
) {
    val teacher = session.teacher
    val needsPin = teacher?.hasPin == true
    var pin by remember(key) { mutableStateOf("") }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var checking by remember(key) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                details()
                if (needsPin) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { input -> pin = input.filter { it.isDigit() }.take(PIN_LENGTH); error = null },
                        label = { Text("Your $PIN_LENGTH-digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                error?.let { Text(it, color = AbsentInk) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = teacher != null && !checking && (!needsPin || pin.length == PIN_LENGTH),
                onClick = {
                    if (teacher == null) return@TextButton
                    if (!needsPin) {
                        onConfirmed()
                        return@TextButton
                    }
                    val attempt = pin
                    pin = ""
                    checking = true
                    scope.launch {
                        try {
                            when (val result = session.verifyPin(teacher.id, attempt)) {
                                PinResult.Ok -> onConfirmed()
                                is PinResult.Wrong -> error = "Wrong PIN. ${result.attemptsLeft} attempts left."
                                is PinResult.LockedOut -> error = "Too many attempts. Try again in ${result.seconds} s."
                                PinResult.NoPin -> error = "No PIN is set for this teacher. Lock the app and sign in again."
                            }
                        } catch (e: SQLiteException) {
                            error = "Couldn't check the PIN."
                        } finally {
                            checking = false
                        }
                    }
                },
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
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
            enabled = session.activeSchool != null && !sync.refreshingRoster,
            shape = MaterialTheme.shapes.small,
        ) { Text("Refresh roster") }
        sync.setupMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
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
