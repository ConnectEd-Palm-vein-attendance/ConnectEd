package com.connected.palm.data

import android.content.Context
import java.io.IOException
import java.util.Random

// Implements: FR-05 (automatic sync against a backend), FR-06 (idempotent re-send -> duplicate acks),
// IR-RESTful-Sync-API; shaped after the CSG blueprint (vault/CSG-Alignment: Architecture,
// Schema-Extensions, API-Readiness-and-Handover): bulkMarkAttendance, getClassRoster,
// client_mutation_id, capture_method enum, PK SCHOOL#<school_id> / SK ATTENDANCE#<date>#<student_id>.

/*
 * SPRINT-3 NOTE -- what is SIMULATED and what is REAL
 *
 * SIMULATED (this file; there is NO CSG server, no network, no Cognito, no AppSync/GraphQL here):
 *   - The "server" is two SQLite tables in the phone's own DB (sim_csg_attendance, sim_csg_mutations).
 *     "Server-side record count" on the Sync & Stats screen is the size of that table, not a cloud count.
 *   - bulkMarkAttendance semantics are MIMICKED from the blueprint: per-record acks; idempotent on
 *     client_mutation_id (a repeat gets Acked(duplicate = true)); newest captured_at wins per
 *     (school_id, student_id, date) -- the proposed DynamoDB key, so two lessons the same day collapse
 *     to one record, exactly as that key implies.
 *   - Each batch takes 300-900 ms (Thread.sleep) to mimic a network round trip; Flaky adds slow responses.
 *     User-visible failure messages are deliberately neutral ("Request timed out"); this note and
 *     the class names are where the simulation is stated plainly.
 *   - Modes Offline / Flaky / Reject-next inject failures so retry, backoff, duplicate and Failed-list
 *     behaviour can be demonstrated. Flaky also models a LOST ACK (record applied, client told "retry"),
 *     which is what makes the duplicate=true path happen for real.
 *   - getClassRoster reads the bundled roster asset (rosters.json), which stands in for the CSG-owned
 *     roster. Learner names in it are GENERATED (name_simulated); student_id/gender/form come from the
 *     synthetic school workbooks.
 *   - Field/endpoint names follow the blueprint's PROPOSED extensions, which CSG has not approved.
 *
 * REAL (runs the same against a real backend):
 *   - The offline SQLite queue (sync_queue), triggers written in the attendance transaction, claim /
 *     ordering / backoff / Failed-and-retry logic in SyncRepository, the local->CSG id mapping done at
 *     claim time, the capture_method mapping, and the Sync & Stats UI.
 *   - The SyncTransport interface: swapping this class for an HTTPS/GraphQL one needs no queue change.
 *   - Not covered anywhere yet: authentication (Cognito), TLS/payload limits, tombstones for undone marks that were already sent.
 */

/** Dev-only failure injection for [SimulatedCsgTransport]. */
enum class SimMode(val label: String) {
    Online("Online"),
    Offline("Offline"),
    /** ~40% of records misbehave: half dropped before applying, half applied with the ack lost. */
    Flaky("Flaky"),
    /** The next record sent is permanently rejected, then the mode returns to Online. */
    RejectNext("Reject next"),
}

class SimulatedCsgTransport(context: Context) : SyncTransport {
    private val appContext = context.applicationContext
    private val helper = PalmDbHelper.get(context)
    private val rng = Random()
    private val asset by lazy { RosterAsset.load(appContext) }

    override val isConfigured = true
    override val description = "SIMULATED CSG backend (on-device, not a real server)"

    // Nothing here touches SQLite at construction (the ViewModel is created during composition, on
    // the main thread): the persisted mode is read lazily on first use, which is always on an IO thread.
    @Volatile private var loadedMode: SimMode? = null

    private val currentMode: SimMode
        get() = loadedMode ?: (meta(META_MODE)?.let { name -> SimMode.entries.firstOrNull { it.name == name } } ?: SimMode.Online)
            .also { loadedMode = it }

    /** Read and write on an IO thread (first read opens the DB). */
    var mode: SimMode
        get() = currentMode
        set(value) { loadedMode = value; setMeta(META_MODE, value.name) }

    // --- simulated server state --------------------------------------------------------------

    /** Records the pretend server holds: one per (school, date, student). */
    fun serverRecordCount(): Int = count("sim_csg_attendance")

    /** Distinct client_mutation_ids the pretend server has accepted. */
    fun serverMutationCount(): Int = count("sim_csg_mutations")

    /** Dev reset: forget everything the pretend server stored (queue rows are untouched). */
    fun resetServer() {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM sim_csg_attendance")
            db.execSQL("DELETE FROM sim_csg_mutations")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun count(table: String): Int =
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table;", null).use { it.moveToFirst(); it.getInt(0) }

    // --- SyncTransport -----------------------------------------------------------------------

    /** Mimics CSG bulkMarkAttendance with one ack per record. */
    override fun send(batch: List<SyncItem>): List<SyncAck> {
        val mode = currentMode
        if (mode == SimMode.Offline) throw IOException("Network unavailable")
        simulateLatency(batch.size, mode)
        val db = helper.writableDatabase
        val now = System.currentTimeMillis()
        var rejectLeft = mode == SimMode.RejectNext
        val acks = ArrayList<SyncAck>(batch.size)
        db.beginTransaction()
        try {
            for (item in batch) {
                val schoolId = item.schoolId; val studentId = item.csgStudentId; val classId = item.csgClassId
                // Two DISTINCT permanent reasons (the first normally never arrives: such rows are
                // 'local_only' in the queue and are not sent at all).
                if (studentId == null) {
                    acks.add(SyncAck.Rejected(item.mutationId, "Learner has no CSG student_id (local-only learner), so nothing can be sent"))
                    continue
                }
                if (schoolId == null || classId == null) {
                    acks.add(SyncAck.Rejected(item.mutationId, "Class or school has no CSG id, so class_id/school_id can't be filled in"))
                    continue
                }
                if (rejectLeft) {
                    rejectLeft = false
                    acks.add(SyncAck.Rejected(item.mutationId, "Validation error: record rejected"))
                    continue
                }
                // Idempotency (FR-06): a key already seen is acknowledged as a duplicate, never re-applied.
                val seen = db.rawQuery("SELECT 1 FROM sim_csg_mutations WHERE client_mutation_id = ?;", arrayOf(item.mutationId))
                    .use { it.moveToFirst() }
                if (seen) {
                    acks.add(SyncAck.Acked(item.mutationId, duplicate = true))
                    continue
                }
                if (mode == SimMode.Flaky) {
                    val roll = rng.nextInt(100)
                    if (roll < 20) { // request lost before the server applied it
                        acks.add(SyncAck.Retry(item.mutationId, "Request timed out"))
                        continue
                    }
                    if (roll < 40) { // applied, but the acknowledgement never reached the phone
                        apply(db, item, schoolId, studentId, classId, now)
                        acks.add(SyncAck.Retry(item.mutationId, "Acknowledgement not received"))
                        continue
                    }
                }
                apply(db, item, schoolId, studentId, classId, now)
                acks.add(SyncAck.Acked(item.mutationId))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (mode == SimMode.RejectNext && !rejectLeft) this.mode = SimMode.Online
        return acks
    }

    /**
     * Pretends the round trip takes time: 300-900 ms per batch (a base plus a per-record share and a
     * little jitter), so progress and "Syncing..." states are observable. Flaky mode adds slow
     * responses on top (up to ~1.5 s extra). Sleeps BEFORE any DB transaction so no write lock is
     * held while "on the wire". Interruption is reported as an unreachable server.
     */
    private fun simulateLatency(batchSize: Int, mode: SimMode) {
        var ms = (BASE_LATENCY_MS + batchSize * 15L + rng.nextInt(150)).coerceAtMost(MAX_LATENCY_MS)
        if (mode == SimMode.Flaky && rng.nextInt(100) < 30) ms += 600L + rng.nextInt(900)
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted")
        }
    }

    /** Stores the mutation id, and the record unless a newer captured_at already holds that key. */
    private fun apply(db: android.database.sqlite.SQLiteDatabase, item: SyncItem, schoolId: String, studentId: String, classId: String, now: Long) {
        db.execSQL(
            "INSERT OR IGNORE INTO sim_csg_mutations (client_mutation_id, received_at) VALUES (?, ?);",
            arrayOf<Any>(item.mutationId, now)
        )
        val existing = db.rawQuery(
            "SELECT captured_at FROM sim_csg_attendance WHERE school_id = ? AND date = ? AND student_id = ?;",
            arrayOf(schoolId, item.sessionDate, studentId)
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        if (existing != null && existing > item.capturedAt) return // newest captured_at wins; this one is stale
        db.execSQL(
            "INSERT OR REPLACE INTO sim_csg_attendance " +
                "(school_id, student_id, date, class_id, status, capture_method, captured_at, client_mutation_id, synced_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?);",
            arrayOf<Any>(
                // status text PRESENT/ABSENT is this simulation's guess: the CSG status enum values are
                // NOT verified against Schema-Extensions.md (which lists only the proposed extension
                // fields). Confirm with the CSG schema before any real transport copies it.
                schoolId, studentId, item.sessionDate, classId, item.status.name.uppercase(),
                item.method.toCsgCaptureMethod().name, item.capturedAt, item.mutationId, now
            )
        )
    }

    /** Mimics CSG getClassRoster from the bundled roster asset (the CSG-owned roster stand-in). */
    override fun getClassRoster(schoolId: String, csgClassId: String): RosterClass {
        if (currentMode == SimMode.Offline) throw IOException("Network unavailable")
        return asset.schools.firstOrNull { it.schoolId == schoolId }?.classes?.firstOrNull { it.csgClassId == csgClassId }
            ?: throw IOException("Unknown class $csgClassId for school $schoolId")
    }

    private fun meta(key: String): String? =
        helper.readableDatabase.rawQuery("SELECT value FROM sync_meta WHERE key = ?;", arrayOf(key))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun setMeta(key: String, value: String) {
        helper.writableDatabase.execSQL("INSERT OR REPLACE INTO sync_meta (key, value) VALUES (?, ?);", arrayOf<Any>(key, value))
    }

    companion object {
        const val META_MODE = "sim_mode"
        private const val BASE_LATENCY_MS = 300L
        private const val MAX_LATENCY_MS = 900L
    }
}
