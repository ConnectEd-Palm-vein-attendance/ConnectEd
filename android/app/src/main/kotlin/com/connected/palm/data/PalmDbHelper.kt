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
            ensureSessionSchema(db)
        }
    }

    /** Columns added after the first draft of v2 reached a dev device (teachers.pin_failures /
     *  pin_locked_until, students.added_by_teacher). The version stays at 2, so onUpgrade can't
     *  add them; these guarded ALTERs do it instead. */
    private fun ensureLateColumns(db: SQLiteDatabase) {
        addColumnIfMissing(db, "teachers", "pin_failures", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "teachers", "pin_locked_until", "INTEGER NOT NULL DEFAULT 0")
        addColumnIfMissing(db, "students", "added_by_teacher", "INTEGER NOT NULL DEFAULT 0")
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

        @Volatile private var instance: PalmDbHelper? = null

        /** One shared helper so PalmRepository and ClassRepository use a single connection. */
        fun get(context: Context): PalmDbHelper =
            instance ?: synchronized(this) {
                instance ?: PalmDbHelper(context).also { instance = it }
            }
    }
}
