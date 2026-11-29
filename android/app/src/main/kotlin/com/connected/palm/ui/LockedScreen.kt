package com.connected.palm.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FrontHand
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.connected.palm.BuildConfig
import com.connected.palm.data.SchoolClass
import com.connected.palm.data.Teacher
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.ui.theme.Danger
import android.database.sqlite.SQLiteException
import kotlinx.coroutines.launch

private enum class LockMode { Home, PinLogin, SetupPick, SetupCreatePin, SetupVerifyPin, SetupPalm }

internal const val PIN_LENGTH = 4

@Composable
private fun lockCardColors() =
    CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)

@Composable
private fun lockCardBorder() =
    BorderStroke(2.dp, MaterialTheme.colorScheme.outline)

/**
 * Shown before the tabs until a teacher unlocks: palm first (matches are routed here by
 * [SessionViewModel.onPalmMatch]), PIN as the fallback, plus a first-time setup flow that sets a
 * PIN and optionally enrols and links the teacher's palm through the same [PalmViewModel.enroll]
 * machinery as New Enrol. Only seeded teachers can be picked -- this app doesn't create people.
 */
@Composable
fun LockedScreen(session: SessionViewModel = viewModel(), palm: PalmViewModel = viewModel()) {
    var mode by rememberSaveable { mutableStateOf(LockMode.Home) }
    var pickedId by rememberSaveable { mutableStateOf(0L) }
    val picked = session.teachers.firstOrNull { it.id == pickedId }

    fun goHome(message: String? = null) {
        mode = LockMode.Home
        pickedId = 0L
        session.lockMessage = message
    }

    // A setup step whose teacher has vanished (e.g. restored state with a stale id) falls back
    // to Home here, as an effect, rather than writing state mid-composition.
    val orphaned = session.teachersLoaded && picked == null &&
        (mode == LockMode.SetupCreatePin || mode == LockMode.SetupVerifyPin || mode == LockMode.SetupPalm)
    LaunchedEffect(orphaned) { if (orphaned) goHome() }

    if (!session.teachersLoaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (mode) {
            LockMode.Home -> HomeContent(
                session = session,
                palm = palm,
                onUsePin = { mode = LockMode.PinLogin },
                onSetup = { mode = LockMode.SetupPick },
            )
            LockMode.PinLogin -> {
                if (picked == null) {
                    TeacherPicker(
                        title = "Who are you?",
                        teachers = session.teachers.filter { it.hasPin },
                        emptyText = "No PINs have been set up yet. Go back and choose “Set up / link my palm”.",
                        onPick = { pickedId = it.id },
                        onBack = { goHome() },
                    )
                } else {
                    PinEntryCard(
                        title = "Enter PIN for ${picked.name}",
                        actionLabel = "Unlock",
                        onSubmit = { pin -> describe(session.loginWithPin(picked.id, pin)) },
                        onBack = { pickedId = 0L },
                    )
                }
            }
            LockMode.SetupPick -> TeacherPicker(
                title = "Set up / link my palm",
                teachers = session.teachers.filter { !it.hasPin || it.palmUserId == null },
                emptyText = "Every teacher already has a PIN and a palm linked.",
                onPick = {
                    pickedId = it.id
                    mode = if (it.hasPin) LockMode.SetupVerifyPin else LockMode.SetupCreatePin
                },
                onBack = { goHome() },
            )
            LockMode.SetupCreatePin -> if (picked != null) CreatePinCard(
                teacherName = picked.name,
                onSave = { pin ->
                    val saved = session.setPin(picked.id, pin)
                    if (saved) mode = LockMode.SetupPalm
                    saved
                },
                onBack = { goHome() },
            )
            LockMode.SetupVerifyPin -> if (picked != null) PinEntryCard(
                title = "Confirm your PIN, ${picked.name}",
                actionLabel = "Continue",
                onSubmit = { pin ->
                    val result = session.verifyPin(picked.id, pin)
                    if (result is PinResult.Ok) mode = LockMode.SetupPalm
                    describe(result)
                },
                onBack = { goHome() },
            )
            LockMode.SetupPalm -> if (picked != null) {
                SetupPalmStep(
                    teacher = picked,
                    session = session,
                    palm = palm,
                    onSkip = { goHome("PIN saved. Choose “Use PIN instead” to unlock.") },
                )
            }
        }
    }
}

/** User-facing text for a PIN attempt, or null when it succeeded. */
private fun describe(result: PinResult): String? = when (result) {
    PinResult.Ok -> null
    PinResult.NoPin -> "No PIN set for this teacher."
    is PinResult.Wrong -> "Wrong PIN. ${result.attemptsLeft} attempt${if (result.attemptsLeft == 1) "" else "s"} left."
    is PinResult.LockedOut -> "Too many wrong PINs. Try again in ${result.seconds}s."
}

@Composable
private fun HomeContent(session: SessionViewModel, palm: PalmViewModel, onUsePin: () -> Unit, onSetup: () -> Unit) {
    Spacer(Modifier.size(8.dp))
    Text("ConnectED", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
    Text(
        "Place your palm to unlock your classes",
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )

    when (palm.deviceState) {
        PalmDeviceState.Connecting, PalmDeviceState.Disconnected, PalmDeviceState.Faulted -> {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(36.dp))
            }
            ScannerConnectPrompt(state = palm.deviceState, onConnect = { palm.connect() })
        }
        // Gamified identify panel; turns green with the teacher's name on a real palm match
        // (SessionViewModel.matchFlash), just before the tabs replace this screen.
        else -> Card(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = lockCardColors(),
            border = lockCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Column(Modifier.padding(16.dp)) { IdentifyScanPanel(palm, session.matchFlash) }
        }
    }

    session.lockMessage?.let { message ->
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Filled.FrontHand, contentDescription = null, tint = Danger)
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }

    Button(
        onClick = onUsePin,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text("Use PIN instead") }
    OutlinedButton(
        onClick = onSetup,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) { Text("Set up / link my palm") }
}

@Composable
private fun TeacherPicker(
    title: String,
    teachers: List<Teacher>,
    emptyText: String,
    onPick: (Teacher) -> Unit,
    onBack: () -> Unit,
) {
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.fillMaxWidth())
    if (teachers.isEmpty()) {
        Text(emptyText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    teachers.forEach { t ->
        Card(
            Modifier.fillMaxWidth().clickable { onPick(t) },
            shape = MaterialTheme.shapes.medium,
            colors = lockCardColors(),
            border = lockCardBorder(),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    when {
                        t.hasPin && t.palmUserId != null -> "PIN + palm"
                        t.hasPin -> "PIN only"
                        else -> "Not set up"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
}

@Composable
private fun PinField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = { input -> onChange(input.filter { it.isDigit() }.take(PIN_LENGTH)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    )
}

/** [onSubmit] returns an error message to show, or null on success (the caller has moved on). */
@Composable
private fun PinEntryCard(title: String, actionLabel: String, onSubmit: suspend (String) -> String?, onBack: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = lockCardColors(),
        border = lockCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            PinField(pin, { pin = it; error = null }, "$PIN_LENGTH-digit PIN")
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Danger) }
            Button(
                onClick = {
                    val attempt = pin
                    pin = ""
                    checking = true
                    // PBKDF2 + DB run off the main thread inside SessionViewModel.
                    scope.launch {
                        try {
                            error = onSubmit(attempt)
                        } catch (e: SQLiteException) {
                            error = "Couldn't check the PIN (database error). Try again."
                        } finally {
                            checking = false
                        }
                    }
                },
                enabled = pin.length == PIN_LENGTH && !checking,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(actionLabel) }
        }
    }
    TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
}

@Composable
private fun CreatePinCard(teacherName: String, onSave: suspend (String) -> Boolean, onBack: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val mismatch = pin.length == PIN_LENGTH && confirm.length == PIN_LENGTH && pin != confirm
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = lockCardColors(),
        border = lockCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Choose a PIN, $teacherName", style = MaterialTheme.typography.titleMedium)
            Text(
                "Used to unlock when your palm isn't linked or can't be read.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            PinField(pin, { pin = it }, "$PIN_LENGTH-digit PIN")
            PinField(confirm, { confirm = it }, "Enter it again")
            if (mismatch) Text("PINs don't match.", style = MaterialTheme.typography.bodySmall, color = Danger)
            if (saveFailed) {
                Text(
                    "Couldn't save the PIN -- this teacher already has one. Go back and choose “Set up / link my palm” again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Danger,
                )
            }
            Button(
                onClick = {
                    saving = true
                    saveFailed = false
                    scope.launch {
                        try {
                            saveFailed = !onSave(pin)
                        } catch (e: SQLiteException) {
                            saveFailed = true
                        } finally {
                            saving = false
                        }
                    }
                },
                enabled = pin.length == PIN_LENGTH && pin == confirm && !saving,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text("Save PIN") }
        }
    }
    TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
}

/** Optional last step of setup: enrol the teacher's palm via [PalmViewModel.enroll] and write
 *  `teachers.palm_user_id` once it succeeds. Skippable -- PIN alone is enough to log in. */
@Composable
private fun SetupPalmStep(teacher: Teacher, session: SessionViewModel, palm: PalmViewModel, onSkip: () -> Unit) {
    // Matches of already-enrolled palms must not log anyone in while this teacher is enrolling.
    DisposableEffect(Unit) {
        session.palmLoginEnabled = false
        onDispose { session.palmLoginEnabled = true }
    }
    val linked = teacher.palmUserId != null
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = lockCardColors(),
        border = lockCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Link your palm, ${teacher.name}", style = MaterialTheme.typography.titleMedium)
            if (linked) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = com.connected.palm.ui.theme.Good)
                    Spacer(Modifier.width(8.dp))
                    Text("Palm linked. You can unlock with it next time.", style = MaterialTheme.typography.bodyMedium)
                }
                Button(
                    onClick = { session.unlock(teacher) },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                ) { Text("Continue") }
            } else {
                when (palm.deviceState) {
                    PalmDeviceState.Connecting, PalmDeviceState.Disconnected, PalmDeviceState.Faulted ->
                        ScannerConnectPrompt(state = palm.deviceState, onConnect = { palm.connect() })
                    else -> Unit
                }
                if (palm.deviceState == PalmDeviceState.Ready || palm.deviceState == PalmDeviceState.Enrolling) {
                    // Same gamified capture panel as New Enrol: real capture count, gauge and ring.
                    EnrolCapturePanel(palm)
                }
                if (palm.isBusy) {
                    TextButton(onClick = { palm.cancelEnroll() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel scan") }
                } else {
                    if (palm.resultKind == ResultKind.Failure) {
                        Text(palm.resultText, style = MaterialTheme.typography.bodySmall, color = Danger)
                    }
                    Button(
                        onClick = { palm.enroll(teacher.name) { user -> session.linkTeacherPalm(teacher.id, user.userId) } },
                        enabled = palm.canEnrol,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) { Text("Start palm scan") }
                }
            }
        }
    }
    if (!linked) {
        TextButton(onClick = onSkip, enabled = !palm.isBusy, modifier = Modifier.fillMaxWidth()) {
            Text("Skip — use PIN only")
        }
    }
}

/** After unlock, for teachers with more than one class. */
@Composable
fun ClassPickerScreen(session: SessionViewModel = viewModel()) {
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Hello, ${session.teacher?.name.orEmpty()}", style = MaterialTheme.typography.headlineLarge)
        Text(
            if (session.classes.isEmpty()) "No classes are assigned to you yet." else "Which class are you taking?",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        session.activeSchool?.let { school ->
            Text(
                school.name + if (school.type.isNotBlank()) " (${school.type})" else "",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        session.classes.forEach { cls -> ClassCard(cls) { session.selectClass(cls) } }
        // Demo-only school switcher (debug builds only; SessionViewModel.switchSchool also refuses in release): rosters for five schools are bundled; each teacher is dealt a
        // few classes of whichever school is selected. A real deployment has one school per teacher.
        if (BuildConfig.DEBUG && session.schools.size > 1) {
            Text(
                "Demo: switch school",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            session.schools.forEach { school ->
                FilterChip(
                    selected = school.schoolId == session.activeSchool?.schoolId,
                    onClick = { session.switchSchool(school) },
                    label = { Text("${school.schoolId} • ${school.name}", maxLines = 1) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        OutlinedButton(
            onClick = { session.lock() },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Lock")
        }
    }
}

@Composable
private fun ClassCard(cls: SchoolClass, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        colors = lockCardColors(),
        border = lockCardBorder(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(16.dp), contentAlignment = Alignment.CenterStart) {
            Text(cls.name, style = MaterialTheme.typography.titleMedium)
        }
    }
}
