package com.connected.palm.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.connected.palm.data.ClassRepository
import com.connected.palm.data.EnrolledUser
import com.connected.palm.data.PalmRepository
import com.connected.palm.palm.PalmDeviceState
import com.connected.palm.palm.PalmMatch
import com.connected.palm.palm.PalmMatchEvent
import com.connected.palm.palm.PalmPosition
import com.connected.palm.palm.PalmScanner
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import android.database.sqlite.SQLiteException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ResultKind { None, Success, Failure, Info }

class PalmViewModel(application: Application) : AndroidViewModel(application) {

    private companion object {
        const val PREVIEW_CLEAR_GRACE_MS = 1_000L
        const val TAG = "PalmVM"
    }

    private val scanner = PalmScanner(application)
    private val repository = PalmRepository(application)
    private val classRepository = ClassRepository(application)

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
    private var enrollGen = 0
    private var saving = false
    private var previewClearJob: Job? = null

    /** Blanks the live preview immediately (called when the app locks). */
    fun clearPreview() {
        previewClearJob?.cancel()
        previewClearJob = null
        previewBitmap = null
    }

    /** Live matches for SessionViewModel. [PalmScanner.onIdentify] fires on the vendor SDK's
     *  thread, repeatedly while a palm is held; tryEmit is thread-safe and non-suspending, and
     *  collectors (ConnectEdApp's LaunchedEffect) receive on the main thread, so no Compose state
     *  is ever touched from the vendor thread. DROP_OLDEST keeps a slow collector from stalling it. */
    private val _matches = MutableSharedFlow<PalmMatchEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val matches: SharedFlow<PalmMatchEvent> = _matches.asSharedFlow()

    /** Bumped whenever a device user is linked to / unlinked from a teacher or student, so
     *  SessionViewModel knows to reload its cached roster. */
    var linksVersion by mutableStateOf(0); private set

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
            // No palm over the sensor: drop the last frame after a short grace (so a brief
            // flicker doesn't blank it), so a previous person's palm never lingers on screen.
            if (it.position == PalmPosition.None) {
                if (previewClearJob == null) {
                    previewClearJob = viewModelScope.launch {
                        delay(PREVIEW_CLEAR_GRACE_MS)
                        previewBitmap = null
                    }
                }
            } else {
                previewClearJob?.cancel()
                previewClearJob = null
            }
        }.launchIn(viewModelScope)
        scanner.frame.onEach {
            // A null bitmap means the device closed (PalmScanner.closeDevice); frames with no
            // palm in range aren't shown at all.
            if (it.bitmap == null) previewBitmap = null
            else if (palmPosition != PalmPosition.None) previewBitmap = it.bitmap
            palmRect = it.palmRect
        }.launchIn(viewModelScope)
        scanner.log.onEach { message -> if (message != null) appendLog(message) }.launchIn(viewModelScope)
        scanner.enrollCaptures.onEach { enrollCaptures = it }.launchIn(viewModelScope)

        scanner.onIdentify = { userId, score -> _matches.tryEmit(PalmMatchEvent(userId, score)) }

        connect()
    }

    fun connect() {
        viewModelScope.launch {
            // DB open/migration and Keystore template decryption happen off the main thread.
            val stored = withContext(Dispatchers.IO) { repository.getAll() }
            users.clear()
            users.addAll(stored)
            scanner.start()
            val ready = scanner.state.first {
                it == PalmDeviceState.Ready || it == PalmDeviceState.Faulted
            } == PalmDeviceState.Ready
            if (!ready) return@launch

            // JNI calls (dbAdd) run off the main thread; failures are counted, not silently dropped.
            // dbAdd returns nothing, so the check is the matcher's own count afterwards.
            val toLoad = users.filter { it.template.isNotEmpty() }
            val inMatcher = withContext(Dispatchers.IO) {
                toLoad.forEach { user -> scanner.addUser(user.userId, user.template) }
                scanner.matcherCount()
            }
            val loaded = if (inMatcher < 0) toLoad.size else minOf(inMatcher, toLoad.size)
            val failed = toLoad.size - loaded
            appendLog("Loaded $loaded template(s) into the matcher" + if (failed > 0) " ($failed rejected)." else ".")
        }
    }

    fun disconnect() {
        scanner.stop()
        clearPreview()
        users.clear()
    }

    /**
     * Starts an enrolment. Returns true if it started (isBusy is then true until EVERYTHING is
     * done: capture, duplicate-palm check, store, link, matcher update, verification, final
     * result), false if it was rejected -- in which case a Failure result has already been set,
     * so callers never show a stale one.
     *
     * [onEnrolled] (suspend, main thread) must link the new device user to a teacher/student and
     * return whether that committed; if not, the stored palm is removed and the enrolment fails.
     * [fallbackName] is the device-user label used when [name] is already taken (e.g. "Faith
     * Wanjiru (ADM 0405)"), so real rosters with duplicate names can still enrol.
     */
    fun enroll(name: String, fallbackName: String? = null, onEnrolled: (suspend (EnrolledUser) -> Boolean)? = null): Boolean {
        if (!canEnrol) {
            setResult(
                ResultKind.Failure,
                if (isBusy) "Another enrolment is still finishing." else "The scanner isn't ready. Check the connection."
            )
            return false
        }
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            setResult(ResultKind.Failure, "Enter a name.")
            return false
        }

        // Each attempt starts from a clean slate so a previous outcome can never be re-shown.
        resultKind = ResultKind.None
        resultText = ""
        isBusy = true
        val gen = ++enrollGen
        trace("enrol: start name='$trimmed' matcherCount=${scanner.matcherCount()}")
        enrollJob = viewModelScope.launch {
            try {
                val label = withContext(Dispatchers.IO) {
                    val alt = fallbackName?.trim()?.takeIf { it.isNotEmpty() }
                    when {
                        !repository.nameExists(trimmed) -> trimmed
                        alt != null && !repository.nameExists(alt) -> alt
                        else -> null
                    }
                }
                if (label == null) {
                    setResult(ResultKind.Failure, "\u201c$trimmed\u201d is already enrolled.")
                    return@launch
                }
                setResult(ResultKind.Info, "Enrolling $trimmed\u2026")
                val outcome = scanner.enroll()
                val template = outcome.template
                if (!outcome.success || template == null) {
                    trace("enrol: capture failed: ${outcome.message}")
                    setResult(ResultKind.Failure, outcome.message)
                    return@launch
                }
                // Past the point of no return: a late Cancel must not leave a half-stored palm.
                saving = true
                withContext(NonCancellable) { finishEnrol(label, trimmed, template, outcome.verTemplate, onEnrolled) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "enrol: unexpected failure", e)
                setResult(ResultKind.Failure, "Enrolment failed unexpectedly (${e.javaClass.simpleName}). Try again.")
            } finally {
                saving = false
                // A cancelEnroll()/newer attempt has already reset the flags for its own run.
                if (gen == enrollGen) {
                    isBusy = false
                    enrollJob = null
                }
            }
        }
        return true
    }

    /**
     * Duplicate-palm check -> store -> link (awaited) -> prime matcher -> verify by identifying.
     * Rolls back only on a CLEAR failure (a DB/link error, or the new template identifying as
     * somebody else); an inconclusive verification is logged as a warning and the palm is kept.
     */
    private suspend fun finishEnrol(
        label: String,
        shownName: String,
        template: ByteArray,
        verTemplate: ByteArray?,
        onEnrolled: (suspend (EnrolledUser) -> Boolean)?,
    ) {
        // (b) The same palm must not be enrolled twice (under another learner, or as a teacher).
        if (verTemplate != null) {
            val dup = withContext(Dispatchers.IO) { scanner.identify(verTemplate) }
            if (dup.matched && dup.userId != null) {
                val owner = withContext(Dispatchers.IO) { ownerName(dup.userId) }
                trace("enrol: palm already enrolled as '$owner' (id=${dup.userId}, score=${dup.score}); nothing stored")
                setResult(ResultKind.Failure, "This palm is already enrolled as $owner.")
                return
            }
            trace("enrol: duplicate check clear (score=${dup.score}, id=${dup.userId})")
        } else {
            Log.w(TAG, "enrol: no verification template from the SDK; duplicate check skipped")
        }

        var stored: EnrolledUser? = null
        try {
            val version = sdkVersion
            val user = withContext(Dispatchers.IO) { repository.add(label, template, version) }
            stored = user
            trace("enrol: stored id=${user.userId} label='${user.name}' len=${template.size}")

            val linked = onEnrolled?.invoke(user) ?: true
            trace("enrol: link committed=$linked")
            if (!linked) {
                rollback(user.userId)
                setResult(ResultKind.Failure, "Couldn't link the palm to the learner, so nothing was kept. Try again.")
                return
            }

            // Linked before the matcher is primed: the moment this palm becomes matchable, the
            // roster already knows whose it is. dbAdd is void, so success is judged by identifying.
            withContext(Dispatchers.IO) { scanner.addUser(user.userId, user.template) }
            if (verTemplate != null) {
                val check = withContext(Dispatchers.IO) { scanner.identify(verTemplate) }
                when {
                    check.matched && check.userId == user.userId ->
                        trace("enrol: verified -- new template identifies as itself (score=${check.score})")
                    check.matched && check.userId != user.userId -> {
                        trace("enrol: CLEAR FAILURE -- new template identifies as ${check.userId} (score=${check.score})")
                        rollback(user.userId)
                        setResult(ResultKind.Failure, "The scanner confused this palm with another user. Try again.")
                        return
                    }
                    else -> Log.w(
                        TAG,
                        "enrol: verification inconclusive (score=${check.score}, id=${check.userId}, " +
                            "threshold=${PalmMatch.IDENTIFY_THRESHOLD}); keeping the palm"
                    )
                }
            }
            users.add(user)
            linksVersion++
            trace("enrol: done id=${user.userId} matcherCount=${scanner.matcherCount()}")
            setResult(ResultKind.Success, "Enrolled $shownName.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "enrol: finish failed", e)
            stored?.let { rollback(it.userId) }
            setResult(ResultKind.Failure, "Couldn't save the palm (${e.javaClass.simpleName}). Try again.")
        }
    }

    private suspend fun rollback(userId: String) {
        val ok = removePalmUser(userId)
        trace("enrol: rollback of $userId ${if (ok) "done" else "FAILED"}")
    }

    /** Who a matched device-user id belongs to, for the "already enrolled as ..." message. */
    private fun ownerName(userId: String): String =
        classRepository.studentByPalmUserId(userId)?.name
            ?: classRepository.teacherByPalmUserId(userId)?.name
            ?: users.firstOrNull { it.userId == userId }?.name
            ?: "another user"

    private fun trace(message: String) {
        Log.i(TAG, message)
        appendLog(message)
    }

    /** Cancels the in-flight [enroll] call for real: cancelling this job resumes
     *  [PalmScanner.enroll]'s suspendCancellableCoroutine via its `invokeOnCancellation`
     *  handler, which calls the vendor SDK's `cancelEnroll()` so the hardware actually stops
     *  capturing rather than leaving a background enrolment running after the UI moves on. */
    fun cancelEnroll() {
        val job = enrollJob ?: return
        // Capture is over and the palm is being stored/linked: let that finish (it's quick).
        if (saving) return
        enrollGen++
        job.cancel()
        enrollJob = null
        isBusy = false
        setResult(ResultKind.Info, "Enrolment cancelled.")
    }

    /** Removes one device palm user everywhere by id -- DB row, roster links, matcher, in-memory
     *  list -- without needing it to be in [users]. False if the DB refused (nothing is claimed
     *  removed then). */
    suspend fun removePalmUser(userId: String): Boolean {
        val ok = try {
            withContext(Dispatchers.IO) {
                repository.remove(userId)
                classRepository.unlinkPalm(userId)
            }
            true
        } catch (e: SQLiteException) {
            false
        }
        if (!ok) return false
        scanner.removeUser(userId)
        users.removeAll { it.userId == userId }
        linksVersion++
        return true
    }

    fun deleteUser(user: EnrolledUser) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.remove(user.userId)
                classRepository.unlinkPalm(user.userId)
            }
            linksVersion++
            users.remove(user)
            scanner.removeUser(user.userId)
            setResult(ResultKind.Info, "Removed ${user.name}.")
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repository.clear()
                classRepository.unlinkAllPalms()
            }
            linksVersion++
            users.clear()
            scanner.clearUsers()
            setResult(ResultKind.Info, "All enrolments cleared.")
        }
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
