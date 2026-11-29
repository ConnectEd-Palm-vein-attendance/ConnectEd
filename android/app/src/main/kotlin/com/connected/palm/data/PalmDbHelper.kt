package com.connected.palm.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PalmDbHelper private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE users (
                user_id      TEXT PRIMARY KEY,
                name         TEXT NOT NULL,
                template_enc BLOB NOT NULL,
                algo_version TEXT NOT NULL DEFAULT '',
                created_utc  INTEGER NOT NULL
            )
            """.trimIndent()
        )
        createClassTables(db)
        ensureSessionSchema(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 -> v2: class/roster/attendance tables. `users` (palm templates) is left untouched.
        if (oldVersion < 2) createClassTables(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) {
            ensureLateColumns(db)
            // A trigger left by an earlier build may reference sync_queue columns that build never
            // added; ensureSessionSchema's own INSERTs into attendance would fire it and fail the
            // open. ensureSyncSchema recreates both below, every open.
            db.execSQL("DROP TRIGGER IF EXISTS trg_attendance_enqueue_ins")
            db.execSQL("DROP TRIGGER IF EXISTS trg_attendance_enqueue_upd")
            ensureSessionSchema(db)
            // Must run AFTER ensureSessionSchema: that may drop/rename `attendance`, which takes
            // its triggers with it, so they are (re)created here every open.
            ensureSyncSchema(db)
        }
    }

    /** Columns added after the first draft of v2 reached a dev device (teachers.pin_failures /
     *  pin_locked_until, students.added_by_teacher). The version stays at 2, so onUpgrade can't
     *  add them; these guarded ALTERs do it instead. */
    private fun ensureLateColumns(db: SQLiteDatabase) {
        addColumnIfMissing(db, "teachers", "pin_failures", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "teachers", "pin_locked_until", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "students", "added_by_teacher", "INTEGER NOT NULL DEFAULT 0")
        // Roster import (CSG-shaped ids). Nullable: legacy demo rows and teacher-added learners have
        // no CSG identity. Same rule as above -- guarded ALTERs, no version bump, and a future
        // migration must not re-add any of these.
        addColumnIfMissing(db, "classes", "school_id", "TEXT")
        addColumnIfMissing(db, "classes", "csg_class_id", "TEXT")
        addColumnIfMissing(db, "students", "school_id", "TEXT")
        addColumnIfMissing(db, "students", "csg_student_id", "TEXT")
        addColumnIfMissing(db, "students", "gender", "TEXT")
        addColumnIfMissing(db, "students", "name_simulated", "INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS schools (school_id TEXT PRIMARY KEY, name TEXT NOT NULL, type TEXT NOT NULL DEFAULT '')")
        db.execSQL("CREATE TABLE IF NOT EXISTS app_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ux_classes_csg ON classes(csg_class_id) WHERE csg_class_id IS NOT NULL")
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ux_students_csg ON students(csg_student_id) WHERE csg_student_id IS NOT NULL")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_classes_school ON classes(school_id)")
    }

    private fun columnsOf(db: SQLiteDatabase, table: String): Set<String> {
        val cols = HashSet<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c -> while (c.moveToNext()) cols.add(c.getString(1)) }
        return cols
    }

    private fun createSessionsTable(db: SQLiteDatabase, name: String, ifNotExists: Boolean) {
        db.execSQL(
            "CREATE TABLE ${if (ifNotExists) "IF NOT EXISTS " else ""}$name (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "class_id INTEGER NOT NULL, " +
                "session_date TEXT NOT NULL, " +
                "started_at INTEGER NOT NULL, " +
                "ended_at INTEGER, " +
                "started_by INTEGER NOT NULL, " +
                "title TEXT)"
        )
    }

    private fun createAttendanceTable(db: SQLiteDatabase, name: String) {
        db.execSQL(
            "CREATE TABLE $name (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "student_id INTEGER NOT NULL, " +
                "class_id INTEGER NOT NULL, " +
                "session_date TEXT NOT NULL, " +
                "session_id INTEGER NOT NULL, " +
                "status TEXT NOT NULL, " +
                "method TEXT NOT NULL, " +
                "marked_at INTEGER NOT NULL, " +
                "UNIQUE (session_id, student_id))"
        )
    }

    /**
     * Attendance sessions: many per class per day (one per lesson), at most ONE OPEN per class,
     * and every attendance row belongs to a specific session (UNIQUE(session_id, student_id)).
     *
     * Guarded and idempotent, so it works for fresh installs, v1 upgrades and devices on the draft
     * v2 shapes without a version bump. SQLite can't drop a UNIQUE constraint with ALTER, so an
     * OLD shape (sessions without `title`, attendance without `session_id`) is rebuilt -- create
     * new table, copy, drop, rename -- inside ONE transaction, so a failure rolls back untouched.
     * Existing attendance rows are attached to the session of the same (class, date); a (class,
     * date) with marks but no session gets one (ended if the date is past, open -- owned by the
     * class's teacher -- if it is today), so no mark is ever lost.
     */
    private fun ensureSessionSchema(db: SQLiteDatabase) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            createSessionsTable(db, "attendance_sessions", ifNotExists = true)

            if ("title" !in columnsOf(db, "attendance_sessions")) {
                createSessionsTable(db, "attendance_sessions_new", ifNotExists = false)
                db.execSQL(
                    "INSERT INTO attendance_sessions_new (id, class_id, session_date, started_at, ended_at, started_by) " +
                        "SELECT id, class_id, session_date, started_at, ended_at, started_by FROM attendance_sessions"
                )
                db.execSQL("DROP TABLE attendance_sessions")
                db.execSQL("ALTER TABLE attendance_sessions_new RENAME TO attendance_sessions")
            }

            if ("session_id" !in columnsOf(db, "attendance")) {
                db.execSQL(
                    "INSERT INTO attendance_sessions (class_id, session_date, started_at, ended_at, started_by) " +
                        "SELECT a.class_id, a.session_date, MIN(a.marked_at), " +
                        "CASE WHEN a.session_date < ? THEN MAX(a.marked_at) ELSE NULL END, " +
                        "COALESCE((SELECT teacher_id FROM classes c WHERE c.id = a.class_id), 0) " +
                        "FROM attendance a WHERE NOT EXISTS (SELECT 1 FROM attendance_sessions s " +
                        "WHERE s.class_id = a.class_id AND s.session_date = a.session_date) " +
                        "GROUP BY a.class_id, a.session_date",
                    arrayOf<Any>(today)
                )
                createAttendanceTable(db, "attendance_new")
                db.execSQL(
                    "INSERT INTO attendance_new (id, student_id, class_id, session_date, session_id, status, method, marked_at) " +
                        "SELECT a.id, a.student_id, a.class_id, a.session_date, " +
                        "(SELECT s.id FROM attendance_sessions s WHERE s.class_id = a.class_id " +
                        "AND s.session_date = a.session_date ORDER BY s.id LIMIT 1), " +
                        "a.status, a.method, a.marked_at FROM attendance a"
                )
                db.execSQL("DROP TABLE attendance")
                db.execSQL("ALTER TABLE attendance_new RENAME TO attendance")
            }

            // Repair (earlier draft): an ENDED, ownerless (started_by 0) session dated today becomes
            // a normal OPEN one owned by the class's teacher, marks kept -- unless that class
            // already has an open session.
            db.execSQL(
                "UPDATE attendance_sessions SET ended_at = NULL, " +
                    "started_by = COALESCE((SELECT teacher_id FROM classes c WHERE c.id = attendance_sessions.class_id), 0) " +
                    "WHERE session_date = ? AND started_by = 0 AND NOT EXISTS (SELECT 1 FROM attendance_sessions o " +
                    "WHERE o.class_id = attendance_sessions.class_id AND o.ended_at IS NULL)",
                arrayOf<Any>(today)
            )
            // Close out anything still open from an earlier day (unmarked -> Absent), so the
            // one-open-session-per-class index below can always be created.
            db.execSQL(
                "INSERT OR IGNORE INTO attendance (student_id, class_id, session_date, session_id, status, method, marked_at) " +
                    "SELECT st.id, s.class_id, s.session_date, s.id, 'Absent', 'Manual', ? " +
                    "FROM attendance_sessions s JOIN students st ON st.class_id = s.class_id " +
                    "WHERE s.ended_at IS NULL AND s.session_date < ?",
                arrayOf<Any>(now, today)
            )
            db.execSQL(
                "UPDATE attendance_sessions SET ended_at = ? WHERE ended_at IS NULL AND session_date < ?",
                arrayOf<Any>(now, today)
            )

            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS ux_one_open_session ON attendance_sessions(class_id) WHERE ended_at IS NULL")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_sessions_class_date ON attendance_sessions(class_id, session_date)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_attendance_session ON attendance(class_id, session_date)")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_attendance_session_id ON attendance(session_id)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** RFC-4122 v4-shaped UUID as a SQLite expression (random per evaluated row). The variant nibble
     *  uses `random() & 3` (always 0..3, even for negative values) -- NOT abs(random()), which
     *  overflows for the minimum 64-bit integer. */
    private val uuidSql =
        "lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)), 2) || '-' || " +
            "substr('89ab', (random() & 3) + 1, 1) || substr(hex(randomblob(2)), 2) || '-' || hex(randomblob(6)))"

    private val queueInsertColumns =
        "(mutation_id, session_id, student_id, class_id, session_date, status, method, captured_at, created_at, student_name, state, reason_code)"

    /**
     * Offline sync queue (FR-05, FR-06, NFR-02). A SEPARATE table rather than columns on
     * `attendance`, because ensureSessionSchema() can rebuild `attendance` (drop/rename) and would
     * silently lose late columns; the queue also keeps an immutable snapshot of each write for the
     * FR-10 audit list even if the attendance row is later undone.
     *
     * NOTE: `sync_queue` / `sync_meta` SUPERSEDE the `sync_log` design in Chapter 4 of the capstone
     * document (that sketch had no idempotency key, backoff or lifecycle state). The vault is
     * deliberately not edited from this repo; treat this as the implemented design.
     *
     * Every attendance INSERT or status/method/marked_at UPDATE enqueues a row via an AFTER
     * trigger -- in the SAME SQLite transaction as the write itself, so a mark can never exist
     * without its queue row, and a crash/power loss loses neither (NFR-02). That also covers the
     * bulk Absent inserts in endSession(). Rows that predate this schema (or were inserted while
     * the triggers were absent) are backfilled below. `mutation_id` is the idempotency key
     * (== proposed CSG `client_mutation_id`, Schema-Extensions.md): it is generated once per row
     * and re-sent unchanged on every retry. Tables/indexes are IF NOT EXISTS / guarded, so DB_VERSION
     * stays 2 and a future migration must not assume they are absent; the TRIGGERS are dropped and
     * recreated on every open so a changed definition always replaces an old one on dev devices.
     *
     * Row states: pending -> sending (claimed by an in-flight batch) -> synced | failed | pending
     * (backoff). "Never sent" means `last_attempt_at IS NULL`: it is set when a batch CLAIMS the row
     * (before the network call) and is never cleared, so a row that may have reached the server is
     * never retracted by supersede/undo. `sending` rows are left alone by both. A `sending` row left
     * behind by a crash is returned to `pending` on the next open (its last_attempt_at stays set).
     */
    private fun ensureSyncSchema(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS sync_queue (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "mutation_id TEXT NOT NULL UNIQUE, " +
                    "session_id INTEGER NOT NULL, " +
                    "student_id INTEGER NOT NULL, " +
                    "class_id INTEGER NOT NULL, " +
                    "session_date TEXT NOT NULL, " +
                    "status TEXT NOT NULL, " +
                    "method TEXT NOT NULL, " +
                    "captured_at INTEGER NOT NULL, " +
                    "state TEXT NOT NULL DEFAULT 'pending', " +
                    "attempt_count INTEGER NOT NULL DEFAULT 0, " +
                    "last_error TEXT, " +
                    "last_attempt_at INTEGER, " +
                    "next_attempt_at INTEGER NOT NULL DEFAULT 0, " +
                    "synced_at INTEGER, " +
                    "created_at INTEGER NOT NULL)"
            )
            // Snapshot of the learner's name at enqueue time, so the audit trail still names a
            // learner who has since been deleted (see ClassRepository.deleteStudent policy).
            addColumnIfMissing(db, "sync_queue", "student_name", "TEXT")
            // Machine-readable why a row is held back from sending (state 'local_only'): NO_CSG_STUDENT_ID.
            addColumnIfMissing(db, "sync_queue", "reason_code", "TEXT")
            // Which backend gave the row its synced/failed verdict ('sim', or "<url>#<school>"); NULL on
            // rows from builds that only had the simulator. SyncRepository.activateBackend uses it to
            // re-queue marks that never reached the configured server, and flags them `requeued` so the
            // capture-to-synced latency figures leave them out.
            addColumnIfMissing(db, "sync_queue", "ack_backend", "TEXT")
            addColumnIfMissing(db, "sync_queue", "requeued", "INTEGER NOT NULL DEFAULT 0")
            // 1 once a real server may have received the row (claimed for one and not refused outright).
            // While 0, an Undo can still withdraw the mark even if the simulator already "synced" it.
            addColumnIfMissing(db, "sync_queue", "server_attempted", "INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE TABLE IF NOT EXISTS sync_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
            // One row per real sync run (FR-05/FR-06 history shown on Sync & Stats); capped to the
            // newest ~50 by SyncRepository. IF NOT EXISTS, so DB_VERSION stays 2.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS sync_runs (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL, " +
                    "attempted INTEGER NOT NULL, acked INTEGER NOT NULL, duplicates INTEGER NOT NULL, " +
                    "retried INTEGER NOT NULL, failed INTEGER NOT NULL, outcome TEXT NOT NULL)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_sync_queue_due ON sync_queue(state, next_attempt_at)")
            // Teacher-added learners sent to the sync server (HubLearnerSync). No foreign key: a row outlives
            // a removed learner so they are neither created again nor brought back by a roster refresh.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS hub_learners (" +
                    "student_id INTEGER PRIMARY KEY, school_id TEXT NOT NULL, mutation_id TEXT, payload TEXT, " +
                    "csg_id TEXT, hub TEXT, version INTEGER, base_name TEXT, base_admission TEXT, base_class TEXT, " +
                    "update_id TEXT, update_payload TEXT, rejected TEXT, error TEXT, attempted_at INTEGER, next_attempt_at INTEGER)"
            )
            addColumnIfMissing(db, "hub_learners", "failures", "INTEGER NOT NULL DEFAULT 0") // for the per-learner backoff
            // 1 = a simulator run, hidden from the history unless the simulator is in use. Older runs
            // predate any real server, hence the default.
            addColumnIfMissing(db, "sync_runs", "practice", "INTEGER NOT NULL DEFAULT 1")
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_sync_queue_mark ON sync_queue(session_id, student_id)")

            // A crash mid-send leaves rows claimed; they were (possibly) transmitted, so keep
            // last_attempt_at and just make them eligible again -- the idempotency key makes the
            // re-send safe (FR-06).
            db.execSQL("UPDATE sync_queue SET state = 'pending' WHERE state = 'sending'")
            // Learners without a CSG student_id (added by a teacher in-app) cannot be sent anywhere:
            // their rows are 'local_only' with reason_code NO_CSG_STUDENT_ID -- kept for the audit
            // trail, never claimed, never Failed, never retried. Reclassification is keyed on the
            // learner row itself (csg_student_id IS NULL), never on an error-message prefix. A
            // learner who LATER gains a csg_student_id (RosterImporter re-point) has their never-sent
            // local_only rows promoted back to pending.
            db.execSQL(
                "UPDATE sync_queue SET state = 'local_only', reason_code = 'NO_CSG_STUDENT_ID', last_error = NULL " +
                    "WHERE state IN ('pending', 'failed') AND (last_attempt_at IS NULL OR state = 'failed') " +
                    "AND EXISTS (SELECT 1 FROM students s WHERE s.id = sync_queue.student_id AND s.csg_student_id IS NULL)"
            )
            promoteLocalOnly(db)
            db.execSQL(
                "UPDATE sync_queue SET student_name = (SELECT s.name FROM students s WHERE s.id = sync_queue.student_id) " +
                    "WHERE student_name IS NULL"
            )

            val nowMs = "CAST(strftime('%s','now') AS INTEGER) * 1000"
            val newRow = "VALUES ($uuidSql, NEW.session_id, NEW.student_id, NEW.class_id, NEW.session_date, " +
                "NEW.status, NEW.method, NEW.marked_at, $nowMs, (SELECT s.name FROM students s WHERE s.id = NEW.student_id), " +
                "CASE WHEN (SELECT s.csg_student_id FROM students s WHERE s.id = NEW.student_id) IS NULL THEN 'local_only' ELSE 'pending' END, " +
                "CASE WHEN (SELECT s.csg_student_id FROM students s WHERE s.id = NEW.student_id) IS NULL THEN 'NO_CSG_STUDENT_ID' ELSE NULL END)"
            // An update supersedes a NEVER-SENT pending row for the same mark (Absent -> Present
            // before any send). Never-sent = last_attempt_at IS NULL, not attempt_count = 0: a batch
            // claims rows (state 'sending', last_attempt_at set) before the network call, so a row
            // that may be on the wire or already at the server is kept -- it is a distinct
            // mutation, ordered after it by id / captured_at.
            val supersede = "DELETE FROM sync_queue WHERE session_id = NEW.session_id AND student_id = NEW.student_id " +
                "AND state IN ('pending', 'local_only') AND last_attempt_at IS NULL;"
            db.execSQL("DROP TRIGGER IF EXISTS trg_attendance_enqueue_ins")
            db.execSQL("DROP TRIGGER IF EXISTS trg_attendance_enqueue_upd")
            db.execSQL(
                "CREATE TRIGGER trg_attendance_enqueue_ins AFTER INSERT ON attendance BEGIN " +
                    "INSERT INTO sync_queue $queueInsertColumns $newRow; END"
            )
            db.execSQL(
                "CREATE TRIGGER trg_attendance_enqueue_upd AFTER UPDATE OF status, method, marked_at ON attendance BEGIN " +
                    "$supersede INSERT INTO sync_queue $queueInsertColumns $newRow; END"
            )
            db.execSQL(
                "INSERT INTO sync_queue $queueInsertColumns " +
                    "SELECT $uuidSql, a.session_id, a.student_id, a.class_id, a.session_date, a.status, a.method, a.marked_at, $nowMs, " +
                    "(SELECT s.name FROM students s WHERE s.id = a.student_id), " +
                    "CASE WHEN (SELECT s.csg_student_id FROM students s WHERE s.id = a.student_id) IS NULL THEN 'local_only' ELSE 'pending' END, " +
                    "CASE WHEN (SELECT s.csg_student_id FROM students s WHERE s.id = a.student_id) IS NULL THEN 'NO_CSG_STUDENT_ID' ELSE NULL END " +
                    "FROM attendance a WHERE NOT EXISTS (SELECT 1 FROM sync_queue q " +
                    "WHERE q.session_id = a.session_id AND q.student_id = a.student_id)"
            )

            // SIMULATED CSG "server" side (see SimulatedCsgTransport): what the pretend backend has
            // stored, keyed like the proposed DynamoDB pattern (school, date, student), plus the
            // idempotency keys it has seen. Lives in this DB only so it survives restarts in demos.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS sim_csg_attendance (" +
                    "school_id TEXT NOT NULL, student_id TEXT NOT NULL, date TEXT NOT NULL, class_id TEXT NOT NULL, " +
                    "status TEXT NOT NULL, capture_method TEXT NOT NULL, captured_at INTEGER NOT NULL, " +
                    "client_mutation_id TEXT NOT NULL, synced_at INTEGER NOT NULL, " +
                    "PRIMARY KEY (school_id, date, student_id))"
            )
            db.execSQL("CREATE TABLE IF NOT EXISTS sim_csg_mutations (client_mutation_id TEXT PRIMARY KEY, received_at INTEGER NOT NULL)")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Never-sent `local_only` rows whose learner now HAS a csg_student_id become sendable again. */
    private fun promoteLocalOnly(db: SQLiteDatabase) = Companion.promoteLocalOnly(db)

    private fun addColumnIfMissing(db: SQLiteDatabase, table: String, column: String, ddl: String) {
        val existing = HashSet<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            while (c.moveToNext()) existing.add(c.getString(1))
        }
        if (column !in existing) db.execSQL("ALTER TABLE $table ADD COLUMN $column $ddl")
    }

    /** Teachers, classes, students and attendance (v2). `palm_user_id` is a soft link to
     *  `users.user_id` -- no FK, so deleting a device user never cascades into roster data;
     *  ClassRepository.unlinkPalm() nulls it instead. */
    private fun createClassTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE teachers (
                id           INTEGER PRIMARY KEY AUTOINCREMENT,
                name         TEXT NOT NULL,
                palm_user_id TEXT,
                pin_hash     BLOB,
                pin_salt     BLOB,
                pin_failures     INTEGER NOT NULL DEFAULT 0,
                pin_locked_until INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE classes (
                id         INTEGER PRIMARY KEY AUTOINCREMENT,
                name       TEXT NOT NULL,
                teacher_id INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE students (
                id           INTEGER PRIMARY KEY AUTOINCREMENT,
                name         TEXT NOT NULL,
                admission_no TEXT NOT NULL,
                desk         TEXT NOT NULL,
                class_id     INTEGER NOT NULL,
                palm_user_id TEXT,
                added_by_teacher INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        createAttendanceTable(db, "attendance")
        db.execSQL("CREATE INDEX idx_students_class ON students(class_id)")
        db.execSQL("CREATE INDEX idx_students_palm ON students(palm_user_id)")
    }

    companion object {
        private const val DB_NAME = "palm.db"
        // Caveat for any future `oldVersion < 3` migration: devices that ran the draft v2 got the
        // teachers.pin_failures / pin_locked_until (and students.added_by_teacher) columns via the guarded ALTER in onOpen(), not
        // onUpgrade(), so a v3 step must not assume they're absent (or present) -- check
        // PRAGMA table_info first, or let ensureLateColumns() keep owning them.
        private const val DB_VERSION = 2

        /** See ensureSyncSchema; also called by RosterImporter after it re-points learners. */
        fun promoteLocalOnly(db: SQLiteDatabase) {
            db.execSQL(
                "UPDATE sync_queue SET state = 'pending', reason_code = NULL WHERE state = 'local_only' AND last_attempt_at IS NULL " +
                    "AND EXISTS (SELECT 1 FROM students s WHERE s.id = sync_queue.student_id AND s.csg_student_id IS NOT NULL)"
            )
        }

        @Volatile private var instance: PalmDbHelper? = null

        /** One shared helper so PalmRepository and ClassRepository use a single connection. */
        fun get(context: Context): PalmDbHelper =
            instance ?: synchronized(this) {
                instance ?: PalmDbHelper(context).also { instance = it }
            }
    }
}
