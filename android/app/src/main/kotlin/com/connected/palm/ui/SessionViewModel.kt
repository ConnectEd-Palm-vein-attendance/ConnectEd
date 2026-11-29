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
import com.connected.palm.BuildConfig
import com.connected.palm.data.AttendanceMark
import com.connected.palm.data.AttendanceSession
import com.connected.palm.data.SessionRosterRow
import com.connected.palm.data.SessionSummary
import com.connected.palm.data.AttendanceStatus
import com.connected.palm.data.ClassRepository
import com.connected.palm.data.DemoSeeder
import com.connected.palm.data.MarkMethod
import com.connected.palm.data.MarkOutcome
import com.connected.palm.data.PinHasher
import com.connected.palm.data.School
import com.connected.palm.data.SchoolClass
import com.connected.palm.data.Student
import com.connected.palm.data.Teacher
import com.connected.palm.qr.QrPayload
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
data class MatchFlash(val title: String, val subtitle: String, val already: Boolean = false)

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
        private const val ALREADY_DEBOUNCE_MS = 3_000L
        /** A QR card held in frame is decoded every few frames. The same code is ignored until it has
         *  been out of view this long (each sighting extends the window), so one card marks once. */
        private const val QR_DEBOUNCE_MS = 2_500L
        /** How many distinct recent codes the debounce remembers (alternating cards, a small stack). */
        private const val QR_RECENT_MAX = 8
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
    /** Imported schools (demo school switcher) and the one whose classes teachers see. */
    val schools = mutableStateListOf<School>()
    var activeSchool by mutableStateOf<School?>(null); private set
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
    /** Bumped when a learner is added or edited, so sync uploads straight away. */
    var learnersVersion by mutableStateOf(0); private set

    // History tab (read-only): class being viewed (null = the active class), its sessions
    // newest first, and the day opened for detail.
    var historyClass by mutableStateOf<SchoolClass?>(null)
    val history = mutableStateListOf<SessionSummary>()
    var historyDetailSession by mutableStateOf<AttendanceSession?>(null); private set
    val historyDetail = mutableStateListOf<SessionRosterRow>()

    var lastScan by mutableStateOf<ScanEvent?>(null); private set
    var highlightedStudentId by mutableStateOf<Long?>(null); private set
    var matchFlash by mutableStateOf<MatchFlash?>(null); private set
    /** FR-03: the Attendance tab shows the QR camera instead of the palm scanner zone. */
    var qrMode by mutableStateOf(false); private set
    fun showQrScanner(on: Boolean) { qrMode = on; if (on) touch() }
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
    /** Recently seen QR texts -> elapsed-realtime of the last sighting, oldest first (small LRU). */
    private val recentQr = LinkedHashMap<String, Long>()
    private var installTokenCache: String? = null
    private val undoCooldownUntil = HashMap<Long, Long>()
    private val alreadyAnnouncedAt = HashMap<Long, Long>()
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
                    DemoSeeder.seedIfNeeded(getApplication(), repo)
                    // Anything still open from an earlier day is closed out (unmarked -> Absent).
                    repo.endStaleSessions(today(), System.currentTimeMillis())
                }
                refreshTeachersLocked()
                refreshSchoolsLocked()
            } catch (e: SQLiteException) {
                lockMessage = "Couldn't open the local database."
            } catch (e: org.json.JSONException) {
                lockMessage = "Couldn't read the school rosters."
            } catch (e: IllegalStateException) {
                lockMessage = "Couldn't set up the school rosters."
            } catch (e: java.io.IOException) {
                lockMessage = "Couldn't load the school rosters."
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
        // QR card PDFs carry learner names: do not leave them in the cache across a logout.
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { com.connected.palm.qr.QrCards.clearCache(app) }
        epoch++
        teacher = null
        activeClass = null
        classes.clear()
        students.clear()
        marks.clear()
        lastScan = null
        qrMode = false
        recentQr.clear()
        highlightedStudentId = null
        highlightJob?.cancel()
        flashJob?.cancel()
        matchFlash = null
        unlockPending = false
        pendingEnrolStudentId = null
        undoCooldownUntil.clear()
        alreadyAnnouncedAt.clear()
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

    private suspend fun refreshSchoolsLocked() {
        val (all, activeId) = io { repo.schools() to repo.activeSchoolId() }
        schools.clear()
        schools.addAll(all)
        activeSchool = all.firstOrNull { it.schoolId == activeId } ?: all.firstOrNull()
    }

    /**
     * Demo school switcher: persists the choice and, for a signed-in teacher, swaps their class list
     * to that school's classes and returns to the class picker. Demo-only convenience -- a real
     * deployment has one school per teacher, assigned upstream.
     */
    fun switchSchool(school: School) {
        if (!BuildConfig.DEBUG) return // demo tool: release builds keep the seeded school
        launchLocked {
            if (activeSchool?.schoolId == school.schoolId) return@launchLocked
            val e = epoch
            // Close the previous school's open sessions first (unmarked -> Absent, same as "End
            // session"), so no lesson is left open on classes the teacher can no longer see.
            val previous = classes.toList()
            io {
                val now = System.currentTimeMillis()
                previous.forEach { c -> repo.openSessionFor(c.id)?.let { repo.endSession(it.id, now) } }
            }
            if (e != epoch) return@launchLocked
            sessionVersion++
            selectClassLocked(null, e) // drops the previous class's roster, marks and QR state
            io { repo.setActiveSchoolId(school.schoolId) }
            activeSchool = school
            val t = teacher ?: return@launchLocked
            val cs = io { repo.classesFor(t.id, school.schoolId) }
            if (e != epoch) return@launchLocked
            classes.clear()
            classes.addAll(cs)
            selectClassLocked(cs.singleOrNull(), e)
        }
    }

    fun unlock(t: Teacher) {
        launchLocked { unlockLocked(t) }
    }

    private suspend fun unlockLocked(t: Teacher, viaPalm: Boolean = false) {
        // One unlock at a time, and never over an already-signed-in teacher.
        if (teacher != null || unlockPending) return
        val e = epoch
        val cs = io { repo.classesFor(t.id, repo.activeSchoolId()) }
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
            qrMode = false
            highlightedStudentId = null
            return
        }
        val snapshot = readClassState(cls)
        if (e != epoch) return
        applySnapshot(snapshot)
        lastScan = null
        recentQr.clear()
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

    // --- QR cards (FR-03) -----------------------------------------------------------------------

    /** Main thread. Called for every decoded QR frame, so the debounce is first: the same text is
     *  ignored until it has been out of view for [QR_DEBOUNCE_MS] (a held card never repeats a ding
     *  or reject tone). Resolves ONLY against the active class's roster, mirroring palm
     *  other-class handling; works for learners with no palm link at all. Implements: FR-03. */
    fun onQrScan(raw: String) {
        // Late frames after "Back to palm scanner" (or a lock) must never mark anyone.
        if (!qrMode) return
        val now = SystemClock.elapsedRealtime()
        if (isQrRepeat(raw.take(96), now)) return
        val e = epoch
        launchLocked {
            if (e != epoch || !qrMode) return@launchLocked
            if (teacher == null || activeClass == null) return@launchLocked
            onQrLocked(raw)
        }
    }

    /** Small LRU debounce: true if [key] was seen within [QR_DEBOUNCE_MS]; every sighting refreshes it,
     *  so two cards held alternately don't each re-mark / re-reject. */
    private fun isQrRepeat(key: String, now: Long): Boolean {
        val last = recentQr.remove(key)
        recentQr[key] = now
        while (recentQr.size > QR_RECENT_MAX) recentQr.remove(recentQr.keys.first())
        return last != null && now - last < QR_DEBOUNCE_MS
    }

    /** This phone's random token for LOC: cards (created on first use; opens the DB off-main). */
    suspend fun installToken(): String =
        installTokenCache ?: io { repo.installToken() }.also { installTokenCache = it }

    private suspend fun onQrLocked(raw: String) {
        val e = epoch
        val cls = activeClass ?: return
        ensureTodayLocked()
        if (e != epoch) return
        if (!sessionOpen) {
            neutralNoSession()
            return
        }
        val parsed = QrPayload.parse(raw)
        if (parsed == null) {
            lastScan = ScanEvent(ResultKind.Failure, "Not a ConnectEd learner card.")
            sounds.reject()
            return
        }
        val inClass = when (parsed) {
            is QrPayload.Csg -> students.firstOrNull { it.csgStudentId == parsed.csgStudentId }
            is QrPayload.Local -> {
                val token = installToken()
                if (e != epoch) return
                if (parsed.installToken != token) {
                    lastScan = ScanEvent(ResultKind.Failure, "Not a card from this phone.")
                    sounds.reject()
                    return
                }
                // The id is this phone's own students.id; only teacher-added rows qualify (with or
                // without a server ID by now), plus legacy rows that have no CSG id.
                students.firstOrNull { it.id == parsed.localId && (it.addedByTeacher || it.csgStudentId == null) }
            }
        }
        // No logging of the scanned text or student ids (identifiers; see Consent-Gate-and-Governance).
        if (inClass != null) {
            applyStudentMatchLocked(inClass, null, MarkMethod.Qr)
            return
        }
        // Only a learner in one of THIS teacher's assigned classes may be named; anyone else
        // (unassigned class, other school, unknown id) gets the same generic message, no name.
        val other = if (parsed is QrPayload.Csg) io { repo.studentByCsgId(parsed.csgStudentId) } else null
        if (e != epoch) return
        val assignedOther = other?.let { o -> classes.firstOrNull { it.id == o.classId }?.let { o to it } }
        lastScan = ScanEvent(
            ResultKind.Failure,
            if (assignedOther != null) "${assignedOther.first.name} is in ${assignedOther.second.name}, not ${cls.name}."
            else "That card isn't on the ${cls.name} roster.",
        )
        sounds.reject()
    }

    /** Once a palm (or QR card) has resolved to a student of the active class. */
    private suspend fun applyStudentMatchLocked(student: Student, score: Int?, method: MarkMethod = MarkMethod.Palm) {
        if (!sessionOpen) {
            neutralNoSession()
            return
        }
        // Already Present in this session: never re-marked (no second ding, no row rewrite) -- say so.
        if (marks[student.id]?.status == AttendanceStatus.Present) {
            announceAlreadyPresent(student)
            return
        }
        if (SystemClock.elapsedRealtime() < (undoCooldownUntil[student.id] ?: 0L)) return
        // A manual Absent is overwritten by the learner's palm/QR (intended); the repository decides.
        when (recordMarkLocked(student, AttendanceStatus.Present, method)) {
            MarkOutcome.Written -> {
                sounds.ding()
                highlight(student.id)
                flash(student.name, "Present")
                lastScan = ScanEvent(
                    ResultKind.Success,
                    "\u2714 ${student.name}  \u00b7  Present (${if (method == MarkMethod.Qr) "QR" else "Palm"})" + (score?.let { "  \u00b7  score $it" } ?: "")
                )
            }
            is MarkOutcome.AlreadyMarked -> announceAlreadyPresent(student)
            MarkOutcome.NotAllowed -> Unit
        }
    }

    /** Amber banner + flash and the soft "already" tone, at most once per student every ~3s so a
     *  held palm doesn't spam. Changes nothing in the data, so the counters can't move. */
    private fun announceAlreadyPresent(student: Student) {
        val now = SystemClock.elapsedRealtime()
        if (now - (alreadyAnnouncedAt[student.id] ?: 0L) < ALREADY_DEBOUNCE_MS) return
        alreadyAnnouncedAt[student.id] = now
        sounds.already()
        flash(student.name, "Already marked present", already = true)
        lastScan = ScanEvent(ResultKind.Already, "${student.name} is already marked present.")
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

    private fun flash(title: String, subtitle: String, already: Boolean = false) {
        flashJob?.cancel()
        matchFlash = MatchFlash(title, subtitle, already)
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
        learnersVersion++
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
        learnersVersion++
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
     *  palm user first (PalmViewModel.removePalmUser), which also nulls palm_user_id links. */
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
        launchLocked {
            val outcome = recordMarkLocked(student, status, MarkMethod.Manual)
            // CSG: corrections are append-only and audited, so an existing mark is never silently
            // overwritten here -- but the teacher is told, rather than the tap doing nothing.
            if (outcome is MarkOutcome.AlreadyMarked) {
                lastScan = ScanEvent(
                    ResultKind.Info,
                    "${student.name} is already marked ${outcome.existing.status.name}. Undo first to change it.",
                )
            }
        }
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

    /** Writes the mark -- only into the OPEN session dated today (all rules enforced again in the
     *  repository, which never rewrites an existing Present) -- then syncs [marks] with what the DB
     *  now holds. */
    private suspend fun recordMarkLocked(student: Student, status: AttendanceStatus, method: MarkMethod): MarkOutcome {
        val e = epoch
        if (activeClass == null) return MarkOutcome.NotAllowed
        ensureTodayLocked()
        if (e != epoch) return MarkOutcome.NotAllowed
        val current = attendanceSession
        if (current == null || !current.isOpen) {
            neutralNoSession()
            return MarkOutcome.NotAllowed
        }
        val mark = AttendanceMark(status, method, System.currentTimeMillis())
        val outcome = io { repo.markInOpenSession(student.id, current.id, today(), mark) }
        if (e != epoch) return MarkOutcome.NotAllowed
        when (outcome) {
            MarkOutcome.Written -> {
                marks[student.id] = mark
                sessionVersion++
                touch()
            }
            // Keep (or restore) the stored mark -- first marked_at/method win.
            is MarkOutcome.AlreadyMarked -> marks[student.id] = outcome.existing
            MarkOutcome.NotAllowed -> {
                lastScan = ScanEvent(ResultKind.Info, "That session is closed -- nothing was changed.")
                loadRosterLocked()
            }
        }
        return outcome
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
