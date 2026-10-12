package com.connected.palm.ui

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.util.Log
import com.connected.palm.data.AttendanceMark
import com.connected.palm.data.AttendanceSession
import com.connected.palm.data.SessionRosterRow
import com.connected.palm.data.SessionSummary
import com.connected.palm.data.AttendanceStatus
import com.connected.palm.data.ClassRepository
import com.connected.palm.data.DemoSeeder
import com.connected.palm.data.MarkMethod
import com.connected.palm.data.PinHasher
import com.connected.palm.data.SchoolClass
import com.connected.palm.data.Student
import com.connected.palm.data.Teacher
import com.connected.palm.palm.PalmMatchEvent
import kotlinx.coroutines.Dispatchers
import android.database.sqlite.SQLiteException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Last attendance-scan outcome, rendered by LastVerifiedRow. */
data class ScanEvent(val kind: ResultKind, val text: String)

/** A real, just-accepted match (a learner marked present, or a teacher unlocked by palm), shown
 *  by IdentifyRing for ~1.5s in step with the ding. */
data class MatchFlash(val title: String, val subtitle: String)

/** Outcome of adding/editing a learner. */
sealed interface StudentEdit {
    data class Ok(val student: Student) : StudentEdit
    data class Invalid(val message: String) : StudentEdit
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val attemptsLeft: Int) : PinResult
    data class LockedOut(val seconds: Int) : PinResult
    data object NoPin : PinResult
}

/**
 * Who is signed in on this phone, which class they're taking, and today's attendance for it.
 * Palm matches arrive via [onPalmMatch] (main thread; see PalmViewModel.matches) and are routed
 * to teacher login while locked, or to attendance once a teacher + class are active.
 *
 * Threading: Compose state is only ever written on the main thread, but every DB call and PIN
 * hash runs on Dispatchers.IO. All of it is serialised through [dbLock] (a fair Mutex, so FIFO):
 * rapid match events, manual marks and reloads can't interleave, and a held palm that fires many
 * events just queues cheap in-memory checks. Functions suffixed `Locked` assume the lock is held.
 *
 * This is local session state for a shared classroom phone, not authentication in the Cognito
 * sense -- the app stays a bounded edge adapter; see CLAUDE.md.
 */
class SessionViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val IDLE_LOCK_MS = 5 * 60_000L
        private const val FAILURES_PER_TIER = 5
        private const val BASE_COOLDOWN_MS = 30_000L
        private const val MAX_COOLDOWN_MS = 10 * 60_000L
        /** Same unknown/other-class palm re-announced at most this often, so a held palm doesn't
         *  spam the reject tone on every repeated onMatch. */
        private const val REJECT_DEBOUNCE_MS = 4_000L
        /** After Undo, a palm that's still held mustn't instantly re-mark the student. */
        private const val UNDO_COOLDOWN_MS = 3_000L
        private const val HIGHLIGHT_MS = 2_500L
        private const val FLASH_MS = 1_500L
        private const val MAX_NAME = 60
        private const val MAX_ADMISSION = 16
        private const val MAX_DESK = 16
        private const val MAX_SESSION_TITLE = 40
        private const val SESSION_ENDED = "Session locked -- unlock and try again."
        /** How long the lock screen shows the green success state before the tabs appear. */
        private const val UNLOCK_FLASH_MS = 1_200L
        private const val TAG = "PalmVM"
        private const val NO_SESSION_KEY = "\u0000no-session"
    }

    private val repo = ClassRepository(application)
    private val sounds = AttendanceSounds(application)
    private val dbLock = Mutex()

    val teachers = mutableStateListOf<Teacher>()
    var teacher by mutableStateOf<Teacher?>(null); private set
    val classes = mutableStateListOf<SchoolClass>()
    var activeClass by mutableStateOf<SchoolClass?>(null); private set
    val students = mutableStateListOf<Student>()
    /** studentId -> today's mark for the active class (absent key = not yet marked). */
    val marks = mutableStateMapOf<Long, AttendanceMark>()

    /** The session the Today segment shows for the active class: its OPEN session if there is
     *  one, else the most recent one ended today, else null (nothing started today). Marks are only
     *  accepted while it [AttendanceSession.isOpen]; locking does NOT end it (it lives in the DB
     *  and resumes after the next unlock). A class can have several sessions per day. */
    var attendanceSession by mutableStateOf<AttendanceSession?>(null); private set
    /** Every session of the active class dated today, newest first (with tallies). */
    val todaySessions = mutableStateListOf<SessionSummary>()
    val sessionOpen: Boolean get() = attendanceSession?.isOpen == true
    /** Bumped on any session/mark change so the History tab knows to reload. */
    var sessionVersion by mutableStateOf(0); private set

    // History tab (read-only): class being viewed (null = the active class), its sessions
    // newest first, and the day opened for detail.
    var historyClass by mutableStateOf<SchoolClass?>(null)
    val history = mutableStateListOf<SessionSummary>()
    var historyDetailSession by mutableStateOf<AttendanceSession?>(null); private set
    val historyDetail = mutableStateListOf<SessionRosterRow>()

    var lastScan by mutableStateOf<ScanEvent?>(null); private set
    var highlightedStudentId by mutableStateOf<Long?>(null); private set
    var matchFlash by mutableStateOf<MatchFlash?>(null); private set
    /** Set by the Learners tab's "Enrol palm" action; New Enrol consumes it to preselect. */
    var pendingEnrolStudentId by mutableStateOf<Long?>(null)
    /** Lock-screen feedback for palm login attempts (wrong person, not a teacher...). */
    var lockMessage by mutableStateOf<String?>(null)

    /** The lock screen turns this off while a teacher is enrolling their palm, so matches of
     *  already-enrolled palms during setup don't trigger a login. */
    var palmLoginEnabled = true

    private var lastActivityMs = SystemClock.elapsedRealtime()
    private var sessionDate = today()
    private var highlightJob: Job? = null
    private var flashJob: Job? = null
    private var unlockPending = false
    private var lastRejectKey: String? = null
    private var lastRejectAt = 0L
    private val undoCooldownUntil = HashMap<Long, Long>()
    /** Bumped by [lock] so queued/in-flight work started in an earlier session drops its result. */
    private var epoch = 0

    val isUnlocked: Boolean get() = teacher != null

    /** False until the first seed + teacher load finishes, so the lock screen doesn't flash
     *  empty teacher lists on a cold start. */
    var teachersLoaded by mutableStateOf(false); private set

    init {
        launchLocked {
            try {
                io {
                    DemoSeeder.seedIfNeeded(repo)
                    // Anything still open from an earlier day is closed out (unmarked -> Absent).
                    repo.endStaleSessions(today(), System.currentTimeMillis())
                }
                refreshTeachersLocked()
            } catch (e: SQLiteException) {
                lockMessage = "Couldn't open the local database."
            } finally {
                teachersLoaded = true
            }
        }
    }

    private fun launchLocked(block: suspend () -> Unit) {
        viewModelScope.launch { dbLock.withLock { block() } }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    // --- idle / lock --------------------------------------------------------------------------

    /** Called on real pointer events and genuine attendance marks -- not on every palm match, so
     *  an unattended phone with a hand/teacher palm hovering still idles out. */
    fun touch() {
        lastActivityMs = SystemClock.elapsedRealtime()
    }

    /** Polled every few seconds and on ON_RESUME; locks at once if idle > 5 min, else rolls the
     *  session over at midnight. */
    fun checkIdleLock() {
        if (teacher == null) return
        if (SystemClock.elapsedRealtime() - lastActivityMs > IDLE_LOCK_MS) lock()
        else launchLocked { ensureTodayLocked() }
    }

    fun lock() {
        epoch++
        teacher = null
        activeClass = null
        classes.clear()
        students.clear()
        marks.clear()
        lastScan = null
        highlightedStudentId = null
        highlightJob?.cancel()
        flashJob?.cancel()
        matchFlash = null
        unlockPending = false
        pendingEnrolStudentId = null
        undoCooldownUntil.clear()
        attendanceSession = null
        todaySessions.clear()
        historyClass = null
        history.clear()
        historyDetailSession = null
        historyDetail.clear()
        palmLoginEnabled = true
    }

    // --- teacher login ------------------------------------------------------------------------

    private suspend fun refreshTeachersLocked() {
        val fresh = io { repo.teachers() }
        teachers.clear()
        teachers.addAll(fresh)
        teacher?.let { current -> teacher = teachers.firstOrNull { it.id == current.id } }
    }

    fun unlock(t: Teacher) {
        launchLocked { unlockLocked(t) }
    }

    private suspend fun unlockLocked(t: Teacher, viaPalm: Boolean = false) {
        // One unlock at a time, and never over an already-signed-in teacher.
        if (teacher != null || unlockPending) return
        val e = epoch
        val cs = io { repo.classesFor(t.id) }
        if (e != epoch) return
        classes.clear()
        classes.addAll(cs)
        // Roster is loaded before `teacher` is set, so the UI goes straight from the lock screen
        // to the tabs (or the class picker) without flashing an empty state.
        selectClassLocked(cs.singleOrNull(), e)
        if (e != epoch) return
        if (viaPalm) {
            // Let the lock screen's ring turn green (and ding) before the tabs replace it. The
            // wait happens OUTSIDE dbLock (PIN checks, other work keep flowing); `unlockPending`
            // refuses any second unlock meanwhile, and a lock() in between bumps `epoch` so the
            // commit below is dropped.
            flash("Welcome, ${t.name}", "Unlocked")
            sounds.ding()
            unlockPending = true
            viewModelScope.launch {
                delay(UNLOCK_FLASH_MS)
                dbLock.withLock {
                    if (e == epoch && teacher == null) commitUnlock(t)
                    if (e == epoch) unlockPending = false
                }
            }
            return
        }
        commitUnlock(t)
    }

    private fun commitUnlock(t: Teacher) {
        // The "Welcome" flash belongs to the lock screen; never carry it onto the Attendance tab.
        flashJob?.cancel()
        matchFlash = null
        touch()
        lockMessage = null
        teacher = t
    }

    /** null returns to the class picker (or stays there for a teacher with several classes). */
    fun selectClass(cls: SchoolClass?) {
        val requestedEpoch = epoch
        launchLocked { selectClassLocked(cls, requestedEpoch) }
    }

    private suspend fun selectClassLocked(cls: SchoolClass?, e: Int = epoch) {
        if (e != epoch) return
        // History belongs to a class: never keep listing the previous one.
        historyClass = null
        history.clear()
        historyDetailSession = null
        historyDetail.clear()
        if (cls == null) {
            activeClass = null
            students.clear()
            marks.clear()
            attendanceSession = null
            todaySessions.clear()
            lastScan = null
            highlightedStudentId = null
            return
        }
        val snapshot = readClassState(cls)
        if (e != epoch) return
        applySnapshot(snapshot)
        lastScan = null
        highlightedStudentId = null
        activeClass = cls
    }

    /** Re-reads the active class's students, today's marks and session (e.g. after a palm link). */
    fun reloadRoster() {
        launchLocked {
            refreshTeachersLocked()
            loadRosterLocked()
        }
    }

    private class ClassSnapshot(
        val date: String,
        val roster: List<Student>,
        val marks: Map<Long, AttendanceMark>,
        val session: AttendanceSession?,
        val todaySessions: List<SessionSummary>,
    )

    /** One IO pass: close stale open sessions (rollover), then read roster, marks and session for today. */
    private suspend fun readClassState(cls: SchoolClass): ClassSnapshot {
        val date = today()
        return io {
            repo.endStaleSessions(date, System.currentTimeMillis())
            val todays = repo.sessionSummaries(cls.id, date)
            // Open session first; otherwise the newest one ended today (list is newest first).
            val current = (todays.firstOrNull { it.session.isOpen } ?: todays.firstOrNull())?.session
            ClassSnapshot(
                date, repo.studentsIn(cls.id),
                current?.let { repo.attendanceFor(it.id) } ?: emptyMap(),
                current, todays,
            )
        }
    }

    private fun applySnapshot(snapshot: ClassSnapshot) {
        sessionDate = snapshot.date
        students.clear()
        students.addAll(snapshot.roster)
        marks.clear()
        marks.putAll(snapshot.marks)
        attendanceSession = snapshot.session
        todaySessions.clear()
        todaySessions.addAll(snapshot.todaySessions)
        sessionVersion++
    }

    private suspend fun loadRosterLocked() {
        val e = epoch
        val cls = activeClass ?: return
        val snapshot = readClassState(cls)
        if (e != epoch) return
        applySnapshot(snapshot)
    }

    private suspend fun ensureTodayLocked() {
        if (today() != sessionDate) loadRosterLocked()
    }

    /**
     * Checks a PIN against the persisted lockout state. 5 wrong tries lock the teacher out for
     * 30s; every further 5 doubles that, capped at 10 min; success resets. Persisted so killing
     * the app doesn't clear it (wall-clock based, so a clock change can shorten it). Shared by
     * PIN login and setup verification.
     */
    suspend fun verifyPin(teacherId: Long, pin: String): PinResult = dbLock.withLock {
        io {
            val state = repo.pinState(teacherId) ?: return@io PinResult.NoPin
            val now = System.currentTimeMillis()
            if (now < state.lockedUntil) {
                // A lockout can never legitimately exceed the cap; a larger remainder means the
                // wall clock moved backwards since it was written. Clamp (and persist the clamp)
                // so the UI never shows an absurd wait.
                val remaining = state.lockedUntil - now
                if (remaining > MAX_COOLDOWN_MS) repo.recordPinFailure(teacherId, state.failures, now + MAX_COOLDOWN_MS)
                return@io PinResult.LockedOut((remaining.coerceAtMost(MAX_COOLDOWN_MS) + 999).div(1000).toInt())
            }
            if (PinHasher.verify(pin, state.salt, state.hash)) {
                if (state.failures > 0 || state.lockedUntil > 0) repo.resetPinFailures(teacherId)
                return@io PinResult.Ok
            }
            val failures = state.failures + 1
            if (failures % FAILURES_PER_TIER == 0) {
                val tier = failures / FAILURES_PER_TIER
                val cooldown = (BASE_COOLDOWN_MS shl (tier - 1).coerceAtMost(16)).coerceAtMost(MAX_COOLDOWN_MS)
                repo.recordPinFailure(teacherId, failures, now + cooldown)
                PinResult.LockedOut((cooldown / 1000).toInt())
            } else {
                repo.recordPinFailure(teacherId, failures, 0L)
                PinResult.Wrong(FAILURES_PER_TIER - failures % FAILURES_PER_TIER)
            }
        }
    }

    suspend fun loginWithPin(teacherId: Long, pin: String): PinResult {
        val result = verifyPin(teacherId, pin)
        if (result is PinResult.Ok) teachers.firstOrNull { it.id == teacherId }?.let { unlock(it) }
        else sounds.reject()
        return result
    }

    /** First-time setup only. Returns false if the teacher already has a PIN (the repository
     *  refuses to overwrite one) or doesn't exist. */
    suspend fun setPin(teacherId: Long, pin: String): Boolean = dbLock.withLock {
        val saved = try {
            io {
                val salt = PinHasher.newSalt()
                repo.setPin(teacherId, PinHasher.hash(pin, salt), salt)
            }
        } catch (e: SQLiteException) {
            return@withLock false
        }
        // The PIN is already committed: refresh even if the caller (a composable scope) was
        // cancelled meanwhile, so the teacher list never lags behind the DB.
        withContext(NonCancellable) { refreshTeachersLocked() }
        saved
    }

    /** Links a freshly enrolled device user to a teacher. True only if the row was updated. */
    suspend fun linkTeacherPalm(teacherId: Long, palmUserId: String): Boolean = dbLock.withLock {
        val rows = try { io { repo.linkTeacherPalm(teacherId, palmUserId) } } catch (e: SQLiteException) { 0 }
        if (rows > 0) refreshTeachersLocked()
        rows > 0
    }

    /** Links a freshly enrolled device user to a student and reloads the roster before returning,
     *  so the caller can treat "true" as "the next palm scan will resolve to this learner". False
     *  (0 rows, e.g. the student was deleted meanwhile) makes the enrolment clean up its palm. */
    suspend fun linkStudentPalm(studentId: Long, palmUserId: String): Boolean = dbLock.withLock {
        val rows = try { io { repo.linkStudentPalm(studentId, palmUserId) } } catch (e: SQLiteException) { 0 }
        if (rows > 0) loadRosterLocked()
        rows > 0
    }

    // --- palm matches -------------------------------------------------------------------------

    /** Main thread. Fires repeatedly while a palm is held, so everything below is idempotent. */
    fun onPalmMatch(match: PalmMatchEvent) {
        val e = epoch
        launchLocked {
            // Dropped if the session was locked while this was queued.
            if (e != epoch) return@launchLocked
            val t = teacher
            if (t == null) onLoginMatchLocked(match) else onAttendanceMatchLocked(match, t)
        }
    }

    private suspend fun onLoginMatchLocked(match: PalmMatchEvent) {
        if (!palmLoginEnabled || unlockPending || recentlyRejected(match.userId)) return
        val e = epoch
        val found = io { repo.teacherByPalmUserId(match.userId) }
        if (e != epoch) return
        if (found != null) {
            unlockLocked(found, viaPalm = true)
            return
        }
        val isStudent = io { repo.studentByPalmUserId(match.userId) != null }
        if (e != epoch) return
        markRejected(match.userId)
        lockMessage = if (isStudent) {
            "That palm belongs to a learner, not a teacher."
        } else {
            "Palm not linked to a teacher. Use your PIN or set up your palm."
        }
        sounds.reject()
    }

    private suspend fun onAttendanceMatchLocked(match: PalmMatchEvent, t: Teacher) {
        val e = epoch
        val cls = activeClass ?: return
        // The signed-in teacher's own palm (still over the sensor after unlocking) is not an
        // event: no beep, no banner.
        if (match.userId == t.palmUserId) return
        ensureTodayLocked()
        if (e != epoch) return
        val inClass = students.firstOrNull { it.palmUserId == match.userId }
        Log.i(TAG, "attendance match: id=${match.userId} score=${match.score} -> " +
            (inClass?.let { "student '${it.name}' (#${it.id})" } ?: "no student in ${cls.name}") +
            " sessionOpen=$sessionOpen")
        // No open session: scans never mark anyone. Neutral hint only -- no ding, no reject tone.
        if (!sessionOpen) {
            neutralNoSession()
            return
        }
        if (inClass != null) {
            applyStudentMatchLocked(inClass, match.score)
            return
        }
        if (recentlyRejected(match.userId)) return
        val (other, otherClassName, isTeacher) = io {
            val s = repo.studentByPalmUserId(match.userId)
            Triple(s, s?.let { repo.classById(it.classId)?.name }, s == null && repo.teacherByPalmUserId(match.userId) != null)
        }
        if (e != epoch) return
        markRejected(match.userId)
        val text = when {
            other != null -> "${other.name} is in ${otherClassName ?: "another class"}, not ${cls.name}."
            isTeacher -> "Teacher palm -- not a learner."
            else -> "Palm not recognised as a learner."
        }
        lastScan = ScanEvent(ResultKind.Failure, text)
        sounds.reject()
    }

    /** Shared by real matches and the debug simulated scan, once a palm has resolved to a
     *  student of the active class. */
    private suspend fun applyStudentMatchLocked(student: Student, score: Int?) {
        if (!sessionOpen) {
            neutralNoSession()
            return
        }
        // Already present: ignore repeats silently (no re-ding, no banner churn). A manual
        // Absent is overwritten -- the learner's palm is proof they're here.
        if (marks[student.id]?.status == AttendanceStatus.Present) return
        if (SystemClock.elapsedRealtime() < (undoCooldownUntil[student.id] ?: 0L)) return
        if (!recordMarkLocked(student, AttendanceStatus.Present, MarkMethod.Palm)) return
        sounds.ding()
        highlight(student.id)
        flash(student.name, "Present")
        lastScan = ScanEvent(
            ResultKind.Success,
            "✔ ${student.name}  ·  Present (Palm)" + (score?.let { "  ·  score $it" } ?: "  ·  simulated")
        )
    }

    /** Debug-only entry (button gated on BuildConfig.DEBUG): runs the post-resolution path for
     *  the seeded sample student, so ding/mark/roster flow can be demoed without a scanner. */
    fun simulateSampleScan() {
        launchLocked {
            val sample = students.firstOrNull { it.name == DemoSeeder.SAMPLE_STUDENT_NAME }
            if (sample == null) {
                lastScan = ScanEvent(ResultKind.Info, "Sample Student isn't in this class -- switch to the first class.")
            } else {
                applyStudentMatchLocked(sample, null)
            }
        }
    }

    private fun neutralNoSession() {
        if (recentlyRejected(NO_SESSION_KEY)) return
        markRejected(NO_SESSION_KEY)
        lastScan = ScanEvent(ResultKind.Info, "Start a session to take attendance.")
    }

    private fun recentlyRejected(key: String): Boolean =
        key == lastRejectKey && SystemClock.elapsedRealtime() - lastRejectAt < REJECT_DEBOUNCE_MS

    private fun markRejected(key: String) {
        lastRejectKey = key
        lastRejectAt = SystemClock.elapsedRealtime()
    }

    private fun flash(title: String, subtitle: String) {
        flashJob?.cancel()
        matchFlash = MatchFlash(title, subtitle)
        flashJob = viewModelScope.launch {
            delay(FLASH_MS)
            matchFlash = null
        }
    }

    private fun highlight(studentId: Long) {
        highlightJob?.cancel()
        highlightedStudentId = studentId
        highlightJob = viewModelScope.launch {
            delay(HIGHLIGHT_MS)
            highlightedStudentId = null
        }
    }

    // --- teacher-added learners ---------------------------------------------------------------

    /** Adds a learner to the ACTIVE class (flagged added_by_teacher). Only reachable once a
     *  teacher session is unlocked -- every tab sits behind the lock screen. */
    suspend fun addStudent(name: String, admissionNo: String, desk: String): StudentEdit = dbLock.withLock {
        val e = epoch
        val cls = activeClass ?: return@withLock StudentEdit.Invalid("No class selected.")
        val n = name.trim()
        val adm = admissionNo.trim()
        val d = desk.trim()
        validateLearner(n, adm, d)?.let { return@withLock StudentEdit.Invalid(it) }
        val id = try {
            io { if (repo.admissionExists(cls.id, adm)) -1L else repo.insertStudent(n, adm, d, cls.id, addedByTeacher = true) }
        } catch (e: SQLiteException) {
            return@withLock StudentEdit.Invalid("Couldn't save the learner (database error).")
        }
        if (id < 0) return@withLock StudentEdit.Invalid("Admission no. $adm is already used in this class.")
        withContext(NonCancellable) { loadRosterLocked() }
        if (e != epoch) return@withLock StudentEdit.Invalid(SESSION_ENDED)
        students.firstOrNull { it.id == id }?.let { StudentEdit.Ok(it) }
            ?: StudentEdit.Invalid("Saved, but the roster didn't refresh. Reopen the tab.")
    }

    suspend fun updateStudent(student: Student, name: String, admissionNo: String, desk: String): StudentEdit = dbLock.withLock {
        val e = epoch
        val cls = activeClass ?: return@withLock StudentEdit.Invalid("No class selected.")
        if (student.classId != cls.id) return@withLock StudentEdit.Invalid("That learner isn't in the active class.")
        val n = name.trim()
        val adm = admissionNo.trim()
        validateLearner(n, adm, desk.trim())?.let { return@withLock StudentEdit.Invalid(it) }
        val saved = try {
            io {
                if (repo.admissionExists(cls.id, adm, student.id)) null
                else repo.updateStudent(student.id, n, adm, desk.trim())
            }
        } catch (e: SQLiteException) {
            return@withLock StudentEdit.Invalid("Couldn't save the learner (database error).")
        }
        if (saved == null) return@withLock StudentEdit.Invalid("Admission no. $adm is already used in this class.")
        if (saved == false) return@withLock StudentEdit.Invalid("That learner can't be edited.")
        withContext(NonCancellable) { loadRosterLocked() }
        if (e != epoch) return@withLock StudentEdit.Invalid(SESSION_ENDED)
        students.firstOrNull { it.id == student.id }?.let { StudentEdit.Ok(it) }
            ?: StudentEdit.Invalid("That learner can't be edited.")
    }

    /** Attendance rows that deleting [student] would also remove (0 when safe to delete quietly). */
    suspend fun attendanceCount(student: Student): Int = dbLock.withLock {
        try { io { repo.attendanceCount(student.id) } } catch (e: SQLiteException) { 0 }
    }

    /** Deletes a teacher-added learner and their attendance rows. The caller removes the device
     *  palm user first (PalmViewModel.deleteUser), which also nulls palm_user_id links. */
    suspend fun deleteStudent(student: Student): Boolean = dbLock.withLock {
        val deleted = try { io { repo.deleteStudent(student.id) } } catch (e: SQLiteException) { false }
        withContext(NonCancellable) { loadRosterLocked() }
        deleted
    }

    private fun validateLearner(name: String, admissionNo: String, desk: String): String? = when {
        name.isBlank() -> "Enter the learner's name."
        admissionNo.isBlank() -> "Enter an admission number."
        name.length > MAX_NAME -> "Name is too long (max $MAX_NAME characters)."
        admissionNo.length > MAX_ADMISSION -> "Admission no. is too long (max $MAX_ADMISSION characters)."
        desk.length > MAX_DESK -> "Desk is too long (max $MAX_DESK characters)."
        else -> null
    }

    // --- manual marks -------------------------------------------------------------------------

    fun markManual(student: Student, status: AttendanceStatus) {
        launchLocked { recordMarkLocked(student, status, MarkMethod.Manual) }
    }

    fun undo(student: Student) {
        launchLocked {
            val current = attendanceSession ?: return@launchLocked
            ensureTodayLocked()
            val e = epoch
            val cleared = io { repo.clearMarkInOpenSession(student.id, current.id, today()) }
            if (e != epoch) return@launchLocked
            if (!cleared) {
                // Session closed (or the day rolled over) behind our back: resync, no silent edit.
                lastScan = ScanEvent(ResultKind.Info, "That session is closed -- nothing was changed.")
                loadRosterLocked()
                return@launchLocked
            }
            marks.remove(student.id)
            sessionVersion++
            undoCooldownUntil[student.id] = SystemClock.elapsedRealtime() + UNDO_COOLDOWN_MS
            touch()
        }
    }

    /** Writes the mark -- only into the OPEN session dated today (enforced again in the repository) --
     *  then publishes it to [marks]. False if there is no open session or the session ended meanwhile. */
    private suspend fun recordMarkLocked(student: Student, status: AttendanceStatus, method: MarkMethod): Boolean {
        val e = epoch
        if (activeClass == null) return false
        ensureTodayLocked()
        if (e != epoch) return false
        val current = attendanceSession
        if (current == null || !current.isOpen) {
            neutralNoSession()
            return false
        }
        val mark = AttendanceMark(status, method, System.currentTimeMillis())
        val written = io { repo.markInOpenSession(student.id, current.id, today(), mark) }
        if (e != epoch) return false
        if (!written) {
            lastScan = ScanEvent(ResultKind.Info, "That session is closed -- nothing was changed.")
            loadRosterLocked()
            return false
        }
        marks[student.id] = mark
        sessionVersion++
        touch()
        return true
    }

    // --- attendance sessions --------------------------------------------------------------------

    /** The suggested name for the next session today: "Session N". */
    fun defaultSessionTitle(): String = "Session ${todaySessions.size + 1}"

    /** The signed-in teacher explicitly starts a NEW session for the active class (one per lesson).
     *  It starts empty: nobody is pre-marked from earlier sessions. Refused while one is open. */
    fun startSession(title: String?) {
        launchLocked {
            val t = teacher ?: return@launchLocked
            val cls = activeClass ?: return@launchLocked
            ensureTodayLocked()
            val name = title?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_SESSION_TITLE) ?: defaultSessionTitle()
            val id = try {
                io { repo.startSession(cls.id, today(), t.id, name, System.currentTimeMillis()) }
            } catch (e: SQLiteException) {
                -1L
            }
            loadRosterLocked()
            touch()
            lastScan = if (id > 0) null else ScanEvent(ResultKind.Info, "End the current session before starting a new one.")
        }
    }

    /** Ends the open session: every unmarked learner is recorded Absent, then ended_at is set. */
    fun endSession() {
        launchLocked {
            val current = attendanceSession ?: return@launchLocked
            ensureTodayLocked()
            val absent = try { io { repo.endSession(current.id, System.currentTimeMillis()) } } catch (e: SQLiteException) { -1 }
            loadRosterLocked()
            touch()
            lastScan = if (absent >= 0) ScanEvent(ResultKind.Info, "Session ended. $absent learner${if (absent == 1) "" else "s"} recorded Absent.")
            else ScanEvent(ResultKind.Info, "There is no open session to end.")
        }
    }

    /** Reopens one session ENDED TODAY (the class's owner, no other session open). Past days stay read-only. */
    fun reopenSession(sessionId: Long) {
        launchLocked {
            val t = teacher ?: return@launchLocked
            ensureTodayLocked()
            val ok = try { io { repo.reopenSession(sessionId, today(), t.id) } } catch (e: SQLiteException) { false }
            loadRosterLocked()
            touch()
            lastScan = if (ok) null
            else ScanEvent(ResultKind.Info, "Couldn't reopen it. End the open session first; only today's sessions can be reopened.")
        }
    }

    // --- history (read-only) ---------------------------------------------------------------------

    fun showHistoryClass(cls: SchoolClass) {
        historyClass = cls
        historyDetailSession = null
        historyDetail.clear()
        refreshHistory()
    }

    /** (Re)loads the session list for the viewed class -- and the open session's detail, if any. */
    fun refreshHistory() {
        launchLocked { loadHistoryLocked() }
    }

    private suspend fun loadHistoryLocked() {
        val e = epoch
        val cls = historyClass ?: activeClass ?: return
        val detailSession = historyDetailSession
        val (list, detail) = io { repo.sessionSummaries(cls.id) to detailSession?.let { repo.sessionRoster(it) } }
        if (e != epoch) return
        history.clear()
        history.addAll(list)
        historyDetail.clear()
        if (detail != null) historyDetail.addAll(detail)
    }

    fun openHistorySession(session: AttendanceSession) {
        historyDetailSession = session
        refreshHistory()
    }

    fun closeHistoryDay() {
        historyDetailSession = null
        historyDetail.clear()
    }

    /** Device date as yyyy-MM-dd -- the only date a session may be written for. */
    fun todayKey(): String = today()

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    override fun onCleared() {
        sounds.release()
        super.onCleared()
    }
}
