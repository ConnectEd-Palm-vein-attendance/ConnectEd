package com.connected.palm.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connected.palm.data.EnrolledUser
import com.connected.palm.data.PalmRepository
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmScanner
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

enum class ResultKind { None, Success, Failure, Info }

class PalmViewModel(application: Application) : AndroidViewModel(application) {

    private val scanner = PalmScanner(application)
    private val repository = PalmRepository(application)

    var deviceState by mutableStateOf(PalmDeviceState.Disconnected); private set
    var sdkVersion by mutableStateOf(""); private set
    var distanceMm by mutableStateOf(0f); private set
    var palmPosition by mutableStateOf(PalmPosition.None); private set
    var previewBitmap by mutableStateOf<Bitmap?>(null); private set
    var palmRect by mutableStateOf<IntArray?>(null); private set

    var isBusy by mutableStateOf(false); private set
    var resultText by mutableStateOf(""); private set
    var resultKind by mutableStateOf(ResultKind.None); private set

    /** Real per-capture progress (0..[PalmScanner.ENROLL_CAPTURES_TOTAL]) for the enrolment
     *  currently in flight -- mirrors [PalmScanner.enrollCaptures], see that field's doc for
     *  why this is genuine SDK telemetry rather than a UI-side estimate. */
    var enrollCaptures by mutableStateOf(0); private set

    private var enrollJob: Job? = null

    val users = mutableStateListOf<EnrolledUser>()
    val activityLog = mutableStateListOf<String>()

    val canEnrol: Boolean get() = deviceState == PalmDeviceState.Ready && !isBusy
    val isConnected: Boolean get() = deviceState != PalmDeviceState.Disconnected && deviceState != PalmDeviceState.Faulted

    init {
        scanner.state.onEach { deviceState = it }.launchIn(viewModelScope)
        scanner.sdkVersion.onEach { sdkVersion = it }.launchIn(viewModelScope)
        scanner.tracking.onEach {
            distanceMm = it.distanceMm
            palmPosition = it.position
        }.launchIn(viewModelScope)
        scanner.frame.onEach {
            if (it.bitmap != null) previewBitmap = it.bitmap
            palmRect = it.palmRect
        }.launchIn(viewModelScope)
        scanner.log.onEach { message -> if (message != null) appendLog(message) }.launchIn(viewModelScope)
        scanner.enrollCaptures.onEach { enrollCaptures = it }.launchIn(viewModelScope)

        scanner.onIdentify = { userId, score ->
            val name = users.firstOrNull { u -> u.userId == userId }?.name ?: "user $userId"
            setResult(ResultKind.Success, "✔ $name  ·  score $score")
        }

        connect()
    }

    fun connect() {
        users.clear()
        users.addAll(repository.getAll())
        scanner.start()
        viewModelScope.launch {
            val ready = scanner.state.first {
                it == PalmDeviceState.Ready || it == PalmDeviceState.Faulted
            } == PalmDeviceState.Ready
            if (!ready) return@launch

            var loaded = 0
            users.filter { it.template.isNotEmpty() }.forEach { user ->
                scanner.addUser(user.userId, user.template)
                loaded++
            }
            appendLog("Loaded $loaded template(s) into the matcher.")
        }
    }

    fun disconnect() {
        scanner.stop()
        users.clear()
    }

    fun enroll(name: String) {
        if (!canEnrol) return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            setResult(ResultKind.Failure, "Enter a name.")
            return
        }
        if (repository.nameExists(trimmed)) {
            setResult(ResultKind.Failure, "“$trimmed” is already enrolled.")
            return
        }

        isBusy = true
        setResult(ResultKind.Info, "Enrolling $trimmed…")
        enrollJob = viewModelScope.launch {
            val outcome = scanner.enroll()
            isBusy = false
            enrollJob = null
            val template = outcome.template
            if (outcome.success && template != null) {
                val user = repository.add(trimmed, template, sdkVersion)
                users.add(user)
                scanner.addUser(user.userId, user.template)
                setResult(ResultKind.Success, "Enrolled $trimmed.")
            } else {
                setResult(ResultKind.Failure, outcome.message)
            }
        }
    }

    /** Cancels the in-flight [enroll] call for real: cancelling this job resumes
     *  [PalmScanner.enroll]'s suspendCancellableCoroutine via its `invokeOnCancellation`
     *  handler, which calls the vendor SDK's `cancelEnroll()` so the hardware actually stops
     *  capturing rather than leaving a background enrolment running after the UI moves on. */
    fun cancelEnroll() {
        val job = enrollJob ?: return
        job.cancel()
        enrollJob = null
        isBusy = false
        setResult(ResultKind.Info, "Enrolment cancelled.")
    }

    fun deleteUser(user: EnrolledUser) {
        repository.remove(user.userId)
        users.remove(user)
        scanner.removeUser(user.userId)
        setResult(ResultKind.Info, "Removed ${user.name}.")
    }

    fun clearAll() {
        repository.clear()
        users.clear()
        scanner.clearUsers()
        setResult(ResultKind.Info, "All enrolments cleared.")
    }

    override fun onCleared() {
        scanner.stop()
        super.onCleared()
    }

    private fun setResult(kind: ResultKind, text: String) {
        resultKind = kind
        resultText = text
        if (text.isNotEmpty()) appendLog(text)
    }

    private fun appendLog(message: String) {
        activityLog.add(0, message)
        while (activityLog.size > 200) activityLog.removeAt(activityLog.size - 1)
    }
}
