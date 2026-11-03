package com.connected.palm.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase

/**
 * Teachers, classes, students and attendance (DB v2). Kept apart from [PalmRepository], which
 * only owns encrypted palm templates; the two meet at `palm_user_id` (a soft link to
 * `users.user_id`). Calls are small indexed queries, made synchronously like PalmRepository's.
 */
class ClassRepository(context: Context) {
    private val helper = PalmDbHelper.get(context)

    // --- teachers ---------------------------------------------------------------------------

    fun teachers(): List<Teacher> = queryTeachers("1=1", null)

    fun teacherByPalmUserId(userId: String): Teacher? = queryTeachers("palm_user_id = ?", arrayOf(userId)).firstOrNull()

    private fun queryTeachers(where: String, args: Array<String>?): List<Teacher> =
        helper.readableDatabase.rawQuery(
            "SELECT id, name, palm_user_id, pin_hash IS NOT NULL FROM teachers WHERE $where ORDER BY name;", args
        ).use { c ->
            val list = ArrayList<Teacher>(c.count)
            while (c.moveToNext()) list.add(Teacher(c.getLong(0), c.getString(1), c.stringOrNull(2), c.getInt(3) == 1))
            list
        }

    /** Hash, salt and persisted lockout state, or null if this teacher hasn't set a PIN yet.
     *  [lockedUntil] is wall-clock millis (persisted, so it must survive a reboot). */
    class PinState(val hash: ByteArray, val salt: ByteArray, val failures: Int, val lockedUntil: Long)

    fun pinState(teacherId: Long): PinState? =
        helper.readableDatabase.rawQuery(
            "SELECT pin_hash, pin_salt, pin_failures, pin_locked_until FROM teachers " +
                "WHERE id = ? AND pin_hash IS NOT NULL AND pin_salt IS NOT NULL;",
            arrayOf(teacherId.toString())
        ).use { c -> if (c.moveToFirst()) PinState(c.getBlob(0), c.getBlob(1), c.getInt(2), c.getLong(3)) else null }

    fun recordPinFailure(teacherId: Long, failures: Int, lockedUntil: Long) {
        val values = ContentValues().apply { put("pin_failures", failures); put("pin_locked_until", lockedUntil) }
        helper.writableDatabase.update("teachers", values, "id = ?", arrayOf(teacherId.toString()))
    }

    fun resetPinFailures(teacherId: Long) = recordPinFailure(teacherId, 0, 0L)

    /** First-time only: the `pin_hash IS NULL` guard means an existing PIN can never be overwritten. */
    fun setPin(teacherId: Long, hash: ByteArray, salt: ByteArray): Boolean {
        val values = ContentValues().apply { put("pin_hash", hash); put("pin_salt", salt) }
        return helper.writableDatabase.update("teachers", values, "id = ? AND pin_hash IS NULL", arrayOf(teacherId.toString())) > 0
    }

    fun linkTeacherPalm(teacherId: Long, palmUserId: String): Int {
        val values = ContentValues().apply { put("palm_user_id", palmUserId) }
        return helper.writableDatabase.update("teachers", values, "id = ?", arrayOf(teacherId.toString()))
    }

    // --- classes / students -----------------------------------------------------------------

    private val classColumns = "id, name, teacher_id, school_id, csg_class_id"

    private fun mapClass(c: Cursor) = SchoolClass(c.getLong(0), c.getString(1), c.getLong(2), c.stringOrNull(3), c.stringOrNull(4))

    /** The teacher's classes; with [schoolId] only that school's (the demo school switcher). Legacy
     *  demo classes (no school) are only listed when [schoolId] is null. */
    fun classesFor(teacherId: Long, schoolId: String? = null): List<SchoolClass> =
        helper.readableDatabase.rawQuery(
            "SELECT $classColumns FROM classes WHERE teacher_id = ?" + (if (schoolId != null) " AND school_id = ?" else "") + " ORDER BY name;",
            if (schoolId != null) arrayOf(teacherId.toString(), schoolId) else arrayOf(teacherId.toString())
        ).use { c ->
            val list = ArrayList<SchoolClass>(c.count)
            while (c.moveToNext()) list.add(mapClass(c))
            list
        }

    fun classById(classId: Long): SchoolClass? =
        helper.readableDatabase.rawQuery(
            "SELECT $classColumns FROM classes WHERE id = ?;", arrayOf(classId.toString())
        ).use { c -> if (c.moveToFirst()) mapClass(c) else null }

    // --- schools (imported rosters) -----------------------------------------------------------

    fun schools(): List<School> =
        helper.readableDatabase.rawQuery("SELECT school_id, name, type FROM schools ORDER BY school_id;", null).use { c ->
            val list = ArrayList<School>(c.count)
            while (c.moveToNext()) list.add(School(c.getString(0), c.getString(1), c.getString(2)))
            list
        }

    /**
     * Random per-install token printed into LOC: QR cards (see QrPayload). Created on first use and
     * kept in app_meta, so a card issued by another phone (or a guessed `LOC:<id>`) never resolves
     * here. Not a secret against someone holding the phone -- only against cross-phone/guessed cards.
     * Opens the DB: call off the main thread.
     */
    fun installToken(): String {
        val db = helper.writableDatabase
        db.rawQuery("SELECT value FROM app_meta WHERE key = 'install_token';", null)
            .use { c -> if (c.moveToFirst()) return c.getString(0) }
        val bytes = ByteArray(8).also { java.security.SecureRandom().nextBytes(it) }
        val token = bytes.joinToString("") { "%02x".format(it) }
        db.execSQL("INSERT OR IGNORE INTO app_meta (key, value) VALUES ('install_token', ?);", arrayOf<Any>(token))
        return db.rawQuery("SELECT value FROM app_meta WHERE key = 'install_token';", null).use { it.moveToFirst(); it.getString(0) }
    }

    fun activeSchoolId(): String? =
        helper.readableDatabase.rawQuery("SELECT value FROM app_meta WHERE key = 'active_school_id';", null)
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun setActiveSchoolId(schoolId: String) {
        helper.writableDatabase.execSQL("INSERT OR REPLACE INTO app_meta (key, value) VALUES ('active_school_id', ?);", arrayOf<Any>(schoolId))
    }

    fun studentsIn(classId: Long): List<Student> = queryStudents("class_id = ?", arrayOf(classId.toString()))

    /** Any class -- used to tell "student in another class" apart from "not a student at all". */
    fun studentByPalmUserId(palmUserId: String): Student? =
        queryStudents("palm_user_id = ?", arrayOf(palmUserId)).firstOrNull()

    /** Any class -- used to tell "learner on another class's roster" apart from "unknown card" (FR-03). */
    fun studentByCsgId(csgStudentId: String): Student? =
        queryStudents("csg_student_id = ?", arrayOf(csgStudentId)).firstOrNull()

    private fun queryStudents(where: String, args: Array<String>): List<Student> =
        helper.readableDatabase.rawQuery(
            "SELECT id, name, admission_no, desk, class_id, palm_user_id, added_by_teacher, csg_student_id, school_id, gender, name_simulated " +
                "FROM students WHERE $where ORDER BY id;", args
        ).use { c ->
            val list = ArrayList<Student>(c.count)
            while (c.moveToNext()) {
                list.add(
                    Student(
                        c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4), c.stringOrNull(5), c.getInt(6) == 1,
                        c.stringOrNull(7), c.stringOrNull(8), c.stringOrNull(9), c.getInt(10) == 1,
                    )
                )
            }
            list
        }

    /** Rows updated: 0 means the student no longer exists (e.g. deleted mid-enrolment). */
    fun linkStudentPalm(studentId: Long, palmUserId: String): Int {
        val values = ContentValues().apply { put("palm_user_id", palmUserId) }
        return helper.writableDatabase.update("students", values, "id = ?", arrayOf(studentId.toString()))
    }

    /** Called when a device user is deleted: null out whichever teacher/student pointed at it. */
    fun unlinkPalm(palmUserId: String) {
        val db = helper.writableDatabase
        val nulled = ContentValues().apply { putNull("palm_user_id") }
        db.update("students", nulled, "palm_user_id = ?", arrayOf(palmUserId))
        db.update("teachers", nulled, "palm_user_id = ?", arrayOf(palmUserId))
    }

    fun unlinkAllPalms() {
        val db = helper.writableDatabase
        val nulled = ContentValues().apply { putNull("palm_user_id") }
        db.update("students", nulled, null, null)
        db.update("teachers", nulled, null, null)
    }

    // --- attendance sessions -----------------------------------------------------------------
    //
    // A class can have many sessions per day (one per lesson) but at most ONE OPEN at a time
    // (also guarded by a partial unique index). Every mark belongs to a session id. Write rules
    // live HERE, not only in the UI: a mark/undo is only accepted for an OPEN session dated
    // `today` (the caller's device date). Past sessions are read-only forever; closing a stale OPEN
    // session (midnight rollover) is the one allowed close-out.

    private fun mapSession(c: Cursor) = AttendanceSession(
        c.getLong(0), c.getLong(1), c.getString(2), c.getLong(3),
        if (c.isNull(4)) null else c.getLong(4), c.getLong(5), c.stringOrNull(6)
    )

    private val sessionColumns = "id, class_id, session_date, started_at, ended_at, started_by, title"

    /** The class's currently open session, if any. */
    fun openSessionFor(classId: Long): AttendanceSession? =
        helper.readableDatabase.rawQuery(
            "SELECT $sessionColumns FROM attendance_sessions WHERE class_id = ? AND ended_at IS NULL;",
            arrayOf(classId.toString())
        ).use { c -> if (c.moveToFirst()) mapSession(c) else null }

    fun sessionById(sessionId: Long): AttendanceSession? =
        helper.readableDatabase.rawQuery(
            "SELECT $sessionColumns FROM attendance_sessions WHERE id = ?;", arrayOf(sessionId.toString())
        ).use { c -> if (c.moveToFirst()) mapSession(c) else null }

    /** Marks of one session: studentId -> mark. */
    fun attendanceFor(sessionId: Long): Map<Long, AttendanceMark> =
        helper.readableDatabase.rawQuery(
            "SELECT student_id, status, method, marked_at FROM attendance WHERE session_id = ?;",
            arrayOf(sessionId.toString())
        ).use { c ->
            val map = HashMap<Long, AttendanceMark>(c.count)
            while (c.moveToNext()) {
                map[c.getLong(0)] = AttendanceMark(
                    AttendanceStatus.valueOf(c.getString(1)), MarkMethod.valueOf(c.getString(2)), c.getLong(3)
                )
            }
            map
        }

    /**
     * Starts a NEW session for the class today. Returns its id, or -1 if the date isn't today or
     * the class already has an open session (the one-open rule is checked in the transaction and
     * again by the unique index).
     */
    fun startSession(classId: Long, today: String, teacherId: Long, title: String?, now: Long): Long {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val alreadyOpen = db.rawQuery(
                "SELECT 1 FROM attendance_sessions WHERE class_id = ? AND ended_at IS NULL;", arrayOf(classId.toString())
            ).use { it.moveToFirst() }
            if (alreadyOpen) return -1
            val values = ContentValues().apply {
                put("class_id", classId); put("session_date", today); put("started_at", now)
                putNull("ended_at"); put("started_by", teacherId)
                if (title.isNullOrBlank()) putNull("title") else put("title", title.trim())
            }
            val id = db.insert("attendance_sessions", null, values)
            db.setTransactionSuccessful()
            return id
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            return -1
        } finally {
            db.endTransaction()
        }
    }

    /** Reopens an ENDED session of TODAY, for the class's owner, and only if the class has no
     *  other open session. Past days can never be reopened. */
    fun reopenSession(sessionId: Long, today: String, teacherId: Long): Boolean {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply { putNull("ended_at") }
            val ok = db.update(
                "attendance_sessions", values,
                "id = ? AND session_date = ? AND ended_at IS NOT NULL " +
                    "AND class_id IN (SELECT id FROM classes WHERE teacher_id = ?) " +
                    "AND NOT EXISTS (SELECT 1 FROM attendance_sessions o WHERE o.class_id = attendance_sessions.class_id AND o.ended_at IS NULL)",
                arrayOf(sessionId.toString(), today, teacherId.toString())
            ) > 0
            db.setTransactionSuccessful()
            return ok
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            return false
        } finally {
            db.endTransaction()
        }
    }

    /** Records Absent for every learner of the class with no mark in the session, then closes it.
     *  Works on any OPEN session (that is how stale ones are closed at rollover). Returns the
     *  learners marked Absent, or -1 if the session wasn't open. */
    fun endSession(sessionId: Long, now: Long): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val session = sessionById(sessionId)
            if (session == null || !session.isOpen) return -1
            db.execSQL(
                "INSERT OR IGNORE INTO attendance (student_id, class_id, session_date, session_id, status, method, marked_at) " +
                    "SELECT id, class_id, ?, ?, 'Absent', 'Manual', ? FROM students WHERE class_id = ? " +
                    "AND id NOT IN (SELECT student_id FROM attendance WHERE session_id = ?)",
                arrayOf<Any>(session.sessionDate, sessionId, now, session.classId, sessionId)
            )
            val absent = db.rawQuery("SELECT changes();", null).use { it.moveToFirst(); it.getInt(0) }
            val values = ContentValues().apply { put("ended_at", now) }
            db.update("attendance_sessions", values, "id = ? AND ended_at IS NULL", arrayOf(sessionId.toString()))
            db.setTransactionSuccessful()
            return absent
        } finally {
            db.endTransaction()
        }
    }

    /** Closes every still-open session dated before [today] (unmarked -> Absent). Midnight rollover. */
    fun endStaleSessions(today: String, now: Long): Int {
        val stale = helper.readableDatabase.rawQuery(
            "SELECT id FROM attendance_sessions WHERE ended_at IS NULL AND session_date < ?;", arrayOf(today)
        ).use { c ->
            val ids = ArrayList<Long>()
            while (c.moveToNext()) ids.add(c.getLong(0))
            ids
        }
        stale.forEach { endSession(it, now) }
        return stale.size
    }

    /**
     * The guarded write, airtight regardless of caller: nothing is written unless the session is
     * OPEN, dated [today], and the student belongs to its class. A student already Present in the
     * session is NEVER rewritten (first marked_at and method are kept) -> [MarkOutcome.AlreadyMarked];
     * an existing Absent is also kept against a new Absent, and only upgraded by a Present (the
     * intended Absent -> Present overwrite, done as an in-place UPDATE, not a delete+insert).
     */
    fun markInOpenSession(studentId: Long, sessionId: Long, today: String, mark: AttendanceMark): MarkOutcome {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val session = sessionById(sessionId)
            if (session == null || !session.isOpen || session.sessionDate != today) return MarkOutcome.NotAllowed
            val inClass = db.rawQuery(
                "SELECT 1 FROM students WHERE id = ? AND class_id = ?;",
                arrayOf(studentId.toString(), session.classId.toString())
            ).use { it.moveToFirst() }
            if (!inClass) return MarkOutcome.NotAllowed
            val existing = db.rawQuery(
                "SELECT status, method, marked_at FROM attendance WHERE session_id = ? AND student_id = ?;",
                arrayOf(sessionId.toString(), studentId.toString())
            ).use { c ->
                if (c.moveToFirst()) AttendanceMark(AttendanceStatus.valueOf(c.getString(0)), MarkMethod.valueOf(c.getString(1)), c.getLong(2))
                else null
            }
            val outcome = when {
                existing == null -> {
                    val values = ContentValues().apply {
                        put("student_id", studentId)
                        put("class_id", session.classId)
                        put("session_date", session.sessionDate)
                        put("session_id", sessionId)
                        put("status", mark.status.name)
                        put("method", mark.method.name)
                        put("marked_at", mark.markedAt)
                    }
                    db.insertOrThrow("attendance", null, values)
                    MarkOutcome.Written
                }
                existing.status == AttendanceStatus.Present || mark.status == AttendanceStatus.Absent ->
                    MarkOutcome.AlreadyMarked(existing)
                else -> {
                    val values = ContentValues().apply {
                        put("status", mark.status.name); put("method", mark.method.name); put("marked_at", mark.markedAt)
                    }
                    db.update("attendance", values, "session_id = ? AND student_id = ?", arrayOf(sessionId.toString(), studentId.toString()))
                    MarkOutcome.Written
                }
            }
            db.setTransactionSuccessful()
            return outcome
        } finally {
            db.endTransaction()
        }
    }

    /** Undo, guarded the same way. True only if the session is open and dated [today]. */
    fun clearMarkInOpenSession(studentId: Long, sessionId: Long, today: String): Boolean {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val session = sessionById(sessionId)
            val open = session != null && session.isOpen && session.sessionDate == today
            if (open) {
                db.delete("attendance", "session_id = ? AND student_id = ?", arrayOf(sessionId.toString(), studentId.toString()))
                // Retract the NEVER-SENT queue rows of the undone mark (FR-05): last_attempt_at IS NULL
                // (set when a batch claims a row, never cleared). Anything claimed/in flight ('sending'),
                // attempted, synced or failed stays: it may already be at the server, and retracting it
                // needs a tombstone mutation the CSG contract doesn't define yet (documented limitation).
                db.delete(
                    "sync_queue", "session_id = ? AND student_id = ? AND state IN ('pending', 'local_only') AND last_attempt_at IS NULL",
                    arrayOf(sessionId.toString(), studentId.toString())
                )
            }
            db.setTransactionSuccessful()
            return open
        } finally {
            db.endTransaction()
        }
    }

    /** Sessions of a class, newest first, with tallies. [onlyDate] restricts to one day. */
    fun sessionSummaries(classId: Long, onlyDate: String? = null): List<SessionSummary> =
        helper.readableDatabase.rawQuery(
            "SELECT s.id, s.class_id, s.session_date, s.started_at, s.ended_at, s.started_by, s.title, " +
                "(SELECT COUNT(*) FROM attendance a WHERE a.session_id = s.id AND a.status = 'Present'), " +
                "(SELECT COUNT(*) FROM attendance a WHERE a.session_id = s.id AND a.status = 'Absent') " +
                "FROM attendance_sessions s WHERE s.class_id = ?" + (if (onlyDate != null) " AND s.session_date = ?" else "") +
                " ORDER BY s.session_date DESC, s.id DESC;",
            if (onlyDate != null) arrayOf(classId.toString(), onlyDate) else arrayOf(classId.toString())
        ).use { c ->
            val list = ArrayList<SessionSummary>(c.count)
            while (c.moveToNext()) list.add(SessionSummary(mapSession(c), c.getInt(7), c.getInt(8)))
            list
        }

    /** Read-only roster of one session: every CURRENT learner of the class with that session's mark, if any. */
    fun sessionRoster(session: AttendanceSession): List<SessionRosterRow> {
        val marks = attendanceFor(session.id)
        return studentsIn(session.classId).map { SessionRosterRow(it, marks[it.id]) }
    }

    // --- seeding (see DemoSeeder) -----------------------------------------------------------

    fun teacherCount(): Int =
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM teachers;", null).use { it.moveToFirst(); it.getInt(0) }

    fun firstClass(): SchoolClass? =
        helper.readableDatabase.rawQuery("SELECT $classColumns FROM classes ORDER BY id LIMIT 1;", null)
            .use { c -> if (c.moveToFirst()) mapClass(c) else null }

    fun studentNamed(classId: Long, name: String): Boolean =
        helper.readableDatabase.rawQuery(
            "SELECT 1 FROM students WHERE class_id = ? AND name = ? LIMIT 1;", arrayOf(classId.toString(), name)
        ).use { it.moveToFirst() }

    fun inTransaction(block: () -> Unit) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun insertTeacher(name: String): Long =
        helper.writableDatabase.insertOrThrow("teachers", null, ContentValues().apply { put("name", name) })

    fun insertClass(name: String, teacherId: Long): Long =
        helper.writableDatabase.insertOrThrow(
            "classes", null, ContentValues().apply { put("name", name); put("teacher_id", teacherId) }
        )

    fun insertStudent(name: String, admissionNo: String, desk: String, classId: Long, addedByTeacher: Boolean = false): Long =
        helper.writableDatabase.insertOrThrow(
            "students", null,
            ContentValues().apply {
                put("name", name); put("admission_no", admissionNo); put("desk", desk); put("class_id", classId)
                if (addedByTeacher) put("added_by_teacher", 1)
            }
        )

    // --- teacher-added learners -------------------------------------------------------------

    fun admissionExists(classId: Long, admissionNo: String, exceptStudentId: Long = -1L): Boolean =
        helper.readableDatabase.rawQuery(
            "SELECT 1 FROM students WHERE class_id = ? AND admission_no = ? COLLATE NOCASE AND id <> ? LIMIT 1;",
            arrayOf(classId.toString(), admissionNo, exceptStudentId.toString())
        ).use { it.moveToFirst() }

    /** Only learners flagged added_by_teacher can be edited -- seeded rows are left alone. */
    fun updateStudent(studentId: Long, name: String, admissionNo: String, desk: String): Boolean {
        val values = ContentValues().apply { put("name", name); put("admission_no", admissionNo); put("desk", desk) }
        return helper.writableDatabase.update(
            "students", values, "id = ? AND added_by_teacher = 1", arrayOf(studentId.toString())
        ) > 0
    }

    fun attendanceCount(studentId: Long): Int =
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM attendance WHERE student_id = ?;", arrayOf(studentId.toString())
        ).use { it.moveToFirst(); it.getInt(0) }

    /**
     * Removes the learner and their attendance rows together (added_by_teacher only).
     *
     * Sync-queue policy (FR-05/FR-10): never-sent queue rows (pending, last_attempt_at IS NULL) for
     * the learner are deleted -- there is nothing to reconcile and no learner left to attribute them
     * to. Rows that were claimed/attempted/synced/failed are KEPT as the audit trail (they may
     * already be at the server); they carry a `student_name` snapshot taken at enqueue time, so the
     * audit still names the learner instead of "Learner #id".
     */
    fun deleteStudent(studentId: Long): Boolean {
        val db = helper.writableDatabase
        var deleted = false
        db.beginTransaction()
        try {
            if (db.delete("students", "id = ? AND added_by_teacher = 1", arrayOf(studentId.toString())) > 0) {
                db.delete("attendance", "student_id = ?", arrayOf(studentId.toString()))
                db.delete(
                    "sync_queue", "student_id = ? AND state IN ('pending', 'local_only') AND last_attempt_at IS NULL",
                    arrayOf(studentId.toString())
                )
                deleted = true
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return deleted
    }

    private fun Cursor.stringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)
}
