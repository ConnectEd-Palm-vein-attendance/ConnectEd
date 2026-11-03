package com.connected.palm.data

import android.content.ContentValues
import android.content.Context
import java.io.IOException

// Implements: FR-05 (queued, retry-with-backoff sync), FR-06 (duplicate-safe re-send via idempotency
// key), FR-10 (audit entries), NFR-02 (queue lives in SQLite, written in the attendance transaction),
// IR-RESTful-Sync-API (batched upload, per-record acknowledgement).
// `sync_queue` / `sync_meta` supersede the Chapter 4 `sync_log` design (see PalmDbHelper.ensureSyncSchema).

/** Local queue lifecycle. `Pending` rows are either never tried, waiting out a backoff, or claimed
 *  by an in-flight batch (stored as 'sending'; shown as Pending). */
enum class SyncState { Pending, Synced, Failed,
    /** Learner has no CSG student_id (added locally): kept on the phone, never sent, not a failure. */
    LocalOnly }

/** CSG `capture_method` enum (Schema-Extensions.md). QR is produced by the FR-03 QR fallback.
 *  No biometric payload ever travels with any of these. */
enum class CsgCaptureMethod { PALM_VEIN, QR, AUTHORISED_MANUAL }

fun MarkMethod.toCsgCaptureMethod(): CsgCaptureMethod = when (this) {
    MarkMethod.Palm -> CsgCaptureMethod.PALM_VEIN
    MarkMethod.Manual -> CsgCaptureMethod.AUTHORISED_MANUAL
    MarkMethod.Qr -> CsgCaptureMethod.QR
}

/** One queued attendance mutation, as handed to a [SyncTransport]. [mutationId] is the idempotency
 *  key (proposed CSG `client_mutation_id`) and never changes across retries. */
data class SyncItem(
    val queueId: Long,
    val mutationId: String,
    val studentId: Long,
    val classId: Long,
    val sessionId: Long,
    val sessionDate: String,
    val status: AttendanceStatus,
    val method: MarkMethod,
    val capturedAt: Long,
    val attemptCount: Int,
    /** CSG ids resolved at claim time; null when the learner/class has no CSG identity (e.g. a
     *  learner a teacher added locally), which a transport must treat as unmappable. */
    val schoolId: String? = null,
    val csgStudentId: String? = null,
    val csgClassId: String? = null,
)

/** Per-record outcome returned by the server (or the simulated backend). */
sealed interface SyncAck {
    val mutationId: String
    /** Accepted. [duplicate] = the server had already seen this key (FR-06) -- still success. */
    data class Acked(override val mutationId: String, val duplicate: Boolean = false) : SyncAck
    /** Transient failure -- retry later with backoff. */
    data class Retry(override val mutationId: String, val message: String) : SyncAck
    /** Permanent rejection -- do not auto-retry; surfaces in the failed list. */
    data class Rejected(override val mutationId: String, val message: String) : SyncAck
}

/**
 * The network edge, swappable. Implementations: [NoBackendTransport] (honest stub) and
 * SimulatedCsgTransport (demo). A real one (HTTPS/GraphQL to CSG) must be idempotent on
 * [SyncItem.mutationId] and return one [SyncAck] per item; throwing [IOException] means
 * "nothing in this batch is known to have arrived" and retries the whole batch.
 */
interface SyncTransport {
    /** False means there is no backend to talk to: the queue is left completely untouched. */
    val isConfigured: Boolean
    val description: String
    /** CSG bulkMarkAttendance. Called off the main thread with NO app lock held. */
    @Throws(IOException::class)
    fun send(batch: List<SyncItem>): List<SyncAck>
    /** CSG getClassRoster for one class ([csgClassId], e.g. SCH01-F1A) of [schoolId]. */
    @Throws(IOException::class)
    fun getClassRoster(schoolId: String, csgClassId: String): RosterClass
}

/** Honest default: reports that nothing is configured and never pretends to deliver. */
object NoBackendTransport : SyncTransport {
    override val isConfigured = false
    override val description = "No backend (stub)"
    override fun send(batch: List<SyncItem>): List<SyncAck> =
        throw IOException("No backend configured")
    override fun getClassRoster(schoolId: String, csgClassId: String): RosterClass =
        throw IOException("No backend configured")
}

sealed interface RosterRefreshResult {
    data class Done(val classes: Int, val studentsAdded: Int, val studentsUpdated: Int) : RosterRefreshResult
    data class Failed(val message: String) : RosterRefreshResult
}

data class QueueCounts(val pending: Int, val synced: Int, val failed: Int, val localOnly: Int = 0)

/** Capture-to-synced latency (captured_at -> synced_at) over [count] synced rows. */
data class LatencyStats(val count: Int, val medianMs: Long, val worstMs: Long)

/** One persisted sync run (`sync_runs`). [acked] includes [duplicates] (FR-06 reconciled re-sends). */
data class SyncRunEntry(
    val id: Long,
    val startedAt: Long,
    val attempted: Int,
    val acked: Int,
    val duplicates: Int,
    val retried: Int,
    val failed: Int,
    val outcome: String,
)

/** A queue row for display (failed list, audit list). [studentName] is the live name, else the
 *  snapshot taken when the row was queued; [studentRef] is the CSG student_id, else the local id. */
data class SyncEntry(
    val queueId: Long,
    val studentId: Long,
    val studentRef: String,
    val studentName: String?,
    val status: AttendanceStatus,
    val method: MarkMethod,
    val capturedAt: Long,
    val state: SyncState,
    val attemptCount: Int,
    val lastError: String?,
)

sealed interface SyncRunResult {
    /** Transport reports no backend; nothing was sent and no row was changed. */
    data class NotConfigured(val message: String) : SyncRunResult
    data object NothingDue : SyncRunResult
    /** The transport could not be reached (IOException / simulated Offline). Nothing counted against
     *  the rows' attempt budget; they simply wait [waiting] for the next window (FR-05). */
    data class Offline(val message: String, val waiting: Int) : SyncRunResult
    data class Completed(val synced: Int, val retrying: Int, val failed: Int) : SyncRunResult
}

/**
 * Reads/drains the `sync_queue` table (created and fed by triggers in [PalmDbHelper]; see
 * ensureSyncSchema). Calls are synchronous like ClassRepository's -- callers run them off the
 * main thread and serialise [syncNow] (SyncViewModel does). Retry policy: exponential backoff,
 * [MAX_ATTEMPTS] tries, then Failed until a person taps Retry.
 *
 * Concurrency with Undo/supersede (no shared lock needed): a batch is CLAIMED in one transaction
 * (rows -> 'sending', last_attempt_at set) before the network call, and the supersede trigger and
 * ClassRepository.clearMarkInOpenSession only ever retract never-sent rows, so they cannot touch a
 * claimed one; the SQLite write lock serialises the two transactions. Same-student ordering: a
 * newer queue row for the same (session, student) is held back until every older one has settled
 * (synced or failed), so the server sees marks in the order they were made.
 */
class SyncRepository(
    context: Context,
    transport: SyncTransport = NoBackendTransport,
) {
    private val appContext = context.applicationContext
    private val helper = PalmDbHelper.get(context)
    /** Rows the last claimBatch failed as unreadable (syncNow calls are serialised by the caller). */
    private var claimedBad = 0

    /** Swappable at runtime (dev control: stub vs simulated CSG). Methods read it once into a local. */
    @Volatile var transport: SyncTransport = transport

    val backendConfigured: Boolean get() = transport.isConfigured
    val backendDescription: String get() = transport.description

    // --- reads ------------------------------------------------------------------------------

    fun counts(): QueueCounts {
        var pending = 0; var synced = 0; var failed = 0; var localOnly = 0
        helper.readableDatabase.rawQuery("SELECT state, COUNT(*) FROM sync_queue GROUP BY state;", null).use { c ->
            while (c.moveToNext()) when (c.getString(0)) {
                STATE_PENDING, STATE_SENDING -> pending += c.getInt(1)
                STATE_SYNCED -> synced = c.getInt(1)
                STATE_FAILED -> failed = c.getInt(1)
                STATE_LOCAL_ONLY -> localOnly = c.getInt(1)
            }
        }
        return QueueCounts(pending, synced, failed, localOnly)
    }

    /** Wall-clock millis of the newest ack (`synced_at`), or null if nothing has synced yet. */
    fun lastSyncedAt(): Long? =
        helper.readableDatabase.rawQuery("SELECT MAX(synced_at) FROM sync_queue WHERE state = 'synced';", null)
            .use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    /**
     * Median and worst capture-to-synced time for rows CAPTURED at/after [sinceMillis] that have been
     * acknowledged (synced_at - captured_at; clock skew clamped to 0). Null = no synced rows in the
     * window. Sorted in SQL, median taken in Kotlin. Includes time spent waiting offline on purpose:
     * that is the capture-to-visibility metric (Evaluation-and-Performance-Targets).
     */
    fun latency(sinceMillis: Long): LatencyStats? {
        val values = helper.readableDatabase.rawQuery(
            "SELECT MAX(synced_at - captured_at, 0) AS d FROM sync_queue " +
                "WHERE state = 'synced' AND synced_at IS NOT NULL AND captured_at >= ? ORDER BY d;",
            arrayOf(sinceMillis.toString())
        ).use { c -> val l = ArrayList<Long>(c.count); while (c.moveToNext()) l.add(c.getLong(0)); l }
        if (values.isEmpty()) return null
        val n = values.size
        val median = if (n % 2 == 1) values[n / 2] else (values[n / 2 - 1] + values[n / 2]) / 2
        return LatencyStats(n, median, values[n - 1])
    }

    /** Newest persisted sync runs, newest first. */
    fun recentRuns(limit: Int = 10): List<SyncRunEntry> =
        helper.readableDatabase.rawQuery(
            "SELECT id, started_at, attempted, acked, duplicates, retried, failed, outcome FROM sync_runs " +
                "ORDER BY id DESC LIMIT $limit;", null
        ).use { c ->
            val list = ArrayList<SyncRunEntry>(c.count)
            while (c.moveToNext()) {
                list.add(SyncRunEntry(c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getString(7)))
            }
            list
        }

    /** Rows waiting to be sent (pending or claimed), regardless of backoff. */
    private fun waitingCount(): Int =
        helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM sync_queue WHERE state IN ('pending', 'sending');", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Rows claimBatch could take right now: due, known status/method, and not held back behind an
     *  older row of the same (session, student). Used for the progress total, so it excludes rows that
     *  will never be part of a batch this round. */
    private fun claimableCount(now: Long): Int =
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_queue q WHERE q.state = 'pending' AND q.next_attempt_at <= ? " +
                "AND q.status IN ($KNOWN_STATUSES) AND q.method IN ($KNOWN_METHODS) " +
                "AND NOT EXISTS (SELECT 1 FROM sync_queue o WHERE o.session_id = q.session_id AND o.student_id = q.student_id " +
                "AND o.id < q.id AND o.state IN ('pending', 'sending'));", arrayOf(now.toString())
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Wall-clock millis of the last [syncNow] call (even one that found no backend), or null. */
    fun lastAttemptAt(): Long? = meta(META_LAST_ATTEMPT_AT)?.toLongOrNull()

    /** Human-readable outcome of that last call. */
    fun lastOutcome(): String? = neutralise(meta(META_LAST_OUTCOME))

    fun failedEntries(limit: Int = 50): List<SyncEntry> = entries("q.state = 'failed'", emptyArray(), limit)

    /** Newest queue rows (every verified/captured write) -- the FR-10 audit trail, optionally for one class. */
    fun auditEntries(classId: Long?, limit: Int = 30): List<SyncEntry> =
        if (classId == null) entries("1=1", emptyArray(), limit) else entries("q.class_id = ?", arrayOf(classId.toString()), limit)

    private fun entries(where: String, args: Array<String>, limit: Int): List<SyncEntry> =
        helper.readableDatabase.rawQuery(
            "SELECT q.id, q.student_id, COALESCE(s.csg_student_id, CAST(q.student_id AS TEXT)), COALESCE(s.name, q.student_name), " +
                "q.status, q.method, q.captured_at, q.state, q.attempt_count, q.last_error " +
                "FROM sync_queue q LEFT JOIN students s ON s.id = q.student_id WHERE $where " +
                "ORDER BY q.captured_at DESC, q.id DESC LIMIT $limit;", args
        ).use { c ->
            val list = ArrayList<SyncEntry>(c.count)
            while (c.moveToNext()) {
                // Unknown status/method text (corrupt/future row) can't be shown truthfully: skip it here;
                // claimBatch fails such rows with a reason.
                val status = AttendanceStatus.entries.firstOrNull { it.name == c.getString(4) } ?: continue
                val method = MarkMethod.entries.firstOrNull { it.name == c.getString(5) } ?: continue
                list.add(
                    SyncEntry(
                        c.getLong(0), c.getLong(1), c.getString(2), if (c.isNull(3)) null else c.getString(3),
                        status, method, c.getLong(6),
                        when (c.getString(7)) { STATE_SYNCED -> SyncState.Synced; STATE_FAILED -> SyncState.Failed; STATE_LOCAL_ONLY -> SyncState.LocalOnly; else -> SyncState.Pending },
                        c.getInt(8), if (c.isNull(9)) null else neutralise(c.getString(9)),
                    )
                )
            }
            list
        }

    /** Generic sync_meta access for dev settings (backend choice); not part of the queue contract. */
    fun metaValue(key: String): String? = meta(key)
    fun setMetaValue(key: String, value: String) = setMeta(key, value)

    private fun meta(key: String): String? =
        helper.readableDatabase.rawQuery("SELECT value FROM sync_meta WHERE key = ?;", arrayOf(key))
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }

    private fun setMeta(key: String, value: String) {
        helper.writableDatabase.execSQL("INSERT OR REPLACE INTO sync_meta (key, value) VALUES (?, ?);", arrayOf<Any>(key, value))
    }

    // --- actions ----------------------------------------------------------------------------

    /** Puts Failed rows (one, or all when [queueId] is null) back to Pending, due immediately,
     *  with a fresh attempt budget. The idempotency key is kept, so a record that did reach the
     *  server on an earlier attempt is reconciled rather than duplicated (FR-06). last_attempt_at is
     *  deliberately left alone: it is the "may have reached the server" marker (see PalmDbHelper). */
    fun retryFailed(queueId: Long? = null): Int {
        val values = ContentValues().apply {
            put("state", STATE_PENDING); put("attempt_count", 0); put("next_attempt_at", 0)
        }
        return if (queueId == null) {
            helper.writableDatabase.update("sync_queue", values, "state = 'failed'", null)
        } else {
            helper.writableDatabase.update("sync_queue", values, "id = ? AND state = 'failed'", arrayOf(queueId.toString()))
        }
    }

    /**
     * One drain of everything due at [now]. Safe to call repeatedly; rows backing off are skipped.
     * Blocking (network): callers hold no app lock around it, and must not run two at once.
     *
     * [networkAvailable] = the phone's real connectivity (ConnectivityManager, via SyncViewModel);
     * false short-circuits to [SyncRunResult.Offline] before anything is claimed or counted.
     * [onProgress] is called off the main thread as each batch is claimed ("sent so far" of "due").
     *
     * [auto] = the periodic tick: if nothing is due it leaves last_attempt_at / last_outcome alone
     * (only real attempts, or an explicit manual press, update them).
     *
     * Failure accounting: a transport IOException means "unreachable" -- the claimed rows go back to
     * pending with a short next_attempt_at and their attempt_count is NOT touched, so being offline
     * never walks rows toward Failed (FR-05: sync whenever a window opens). A per-record
     * [SyncAck.Retry] from a reachable server, and any [SyncAck.Rejected], do count.
     * Whatever happens, rows this call claimed are never left 'sending' (finally below).
     */
    fun syncNow(
        now: Long = System.currentTimeMillis(),
        auto: Boolean = false,
        networkAvailable: Boolean = true,
        onProgress: ((sent: Int, total: Int) -> Unit)? = null,
    ): SyncRunResult {
        val transport = this.transport
        if (!auto) setMeta(META_LAST_ATTEMPT_AT, now.toString())
        if (!transport.isConfigured) {
            if (!auto) setMeta(META_LAST_OUTCOME, transport.description)
            return SyncRunResult.NotConfigured(transport.description)
        }
        if (!networkAvailable) {
            // The phone itself has no network: send nothing, claim nothing, burn no attempts (FR-05).
            // No sync_runs row either: nothing was attempted.
            val waiting = waitingCount()
            if (!auto) setMeta(META_LAST_OUTCOME, "Offline: $waiting waiting")
            return SyncRunResult.Offline("No network connection", waiting)
        }
        var sent = 0
        var synced = 0; var duplicates = 0; var retrying = 0; var failed = 0; var any = false
        var offlineMessage: String? = null; var offlineRows = 0
        var runOutcome = "Interrupted"
        try {
            fun markAny() {
                if (!any && auto) setMeta(META_LAST_ATTEMPT_AT, now.toString())
                any = true
            }
            while (true) {
                val batch = claimBatch(now, BATCH_SIZE)
                // Rows with unreadable status/method are failed inside claimBatch: still a real attempt
                // (counted, logged), never reported as "nothing due".
                val bad = claimedBad
                if (bad > 0) { markAny(); sent += bad; failed += bad }
                if (batch.isEmpty()) { if (bad > 0) continue else break }
                markAny()
                sent += batch.size
                // Total = what has been sent plus what is claimable now (held-back rows join as their
                // older sibling settles), so "sent" reaches "total" when the run ends normally.
                val total = sent + runCatching { claimableCount(now) }.getOrDefault(0)
                runCatching { onProgress?.invoke(sent, total) }
                try {
                    val acks: Map<String, SyncAck>? = try {
                        transport.send(batch).associateBy { it.mutationId }
                    } catch (e: IOException) {
                        offlineMessage = e.message ?: "Network error"
                        null
                    } catch (e: RuntimeException) {
                        // A transport bug must not strand claimed rows; treat as a transient server-side retry.
                        batch.associate { it.mutationId to (SyncAck.Retry(it.mutationId, "Transport error: ${e.message}") as SyncAck) }
                    }
                    val ackTime = System.currentTimeMillis() // synced_at = when the ack arrived, not when the run began
                    val db = helper.writableDatabase
                    db.beginTransaction()
                    try {
                        if (acks == null) {
                            for (item in batch) recordOffline(item, ackTime, offlineMessage ?: "Network error")
                            offlineRows += batch.size
                        } else {
                            for (item in batch) {
                                when (val ack = acks[item.mutationId] ?: SyncAck.Retry(item.mutationId, "No acknowledgement from server")) {
                                    is SyncAck.Acked -> { markSynced(item, ackTime); synced++; if (ack.duplicate) duplicates++ }
                                    is SyncAck.Retry -> if (recordFailure(item, ackTime, ack.message, permanent = false)) failed++ else retrying++
                                    is SyncAck.Rejected -> { recordFailure(item, ackTime, ack.message, permanent = true); failed++ }
                                }
                            }
                        }
                        db.setTransactionSuccessful()
                    } finally {
                        db.endTransaction()
                    }
                } finally {
                    releaseClaimed(batch)
                }
                if (offlineMessage != null) break // unreachable: don't claim further batches this round
            }
            if (!any) {
                if (!auto) setMeta(META_LAST_OUTCOME, "Nothing due to send")
                return SyncRunResult.NothingDue
            }
            if (offlineMessage != null) {
                val waiting = offlineRows
                runOutcome = "Offline"
                setMeta(META_LAST_OUTCOME, "Offline: $waiting waiting ($offlineMessage)")
                return SyncRunResult.Offline(offlineMessage, waiting)
            }
            runOutcome = if (failed > 0) "Completed with failures" else if (retrying > 0) "Completed, some retrying" else "Completed"
            setMeta(META_LAST_OUTCOME, "Synced $synced, retrying $retrying, failed $failed")
            return SyncRunResult.Completed(synced, retrying, failed)
        } finally {
            // Only real attempts are logged (an auto tick that found nothing due leaves no row).
            if (any) recordRun(now, sent, synced, duplicates, retrying + offlineRows, failed, runOutcome)
        }
    }

    /** Persists one run and trims the table to the newest [MAX_RUN_ROWS]. Never throws: the history is
     *  a convenience and must not break (or crash) the drain that produced it. */
    private fun recordRun(startedAt: Long, attempted: Int, acked: Int, duplicates: Int, retried: Int, failed: Int, outcome: String) {
        try {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                // Repeated unreachable rounds are one story, not many: fold into the previous Offline row.
                val prev = if (outcome != "Offline") null else
                    db.rawQuery("SELECT id, outcome FROM sync_runs ORDER BY id DESC LIMIT 1;", null)
                        .use { c -> if (c.moveToFirst() && c.getString(1) == "Offline") c.getLong(0) else null }
                if (prev != null) {
                    db.execSQL(
                        "UPDATE sync_runs SET started_at = ?, attempted = ?, retried = ? WHERE id = ?;",
                        arrayOf<Any>(startedAt, attempted, retried, prev)
                    )
                    db.setTransactionSuccessful()
                    return
                }
                db.execSQL(
                    "INSERT INTO sync_runs (started_at, attempted, acked, duplicates, retried, failed, outcome) VALUES (?, ?, ?, ?, ?, ?, ?);",
                    arrayOf<Any>(startedAt, attempted, acked, duplicates, retried, failed, outcome)
                )
                db.execSQL("DELETE FROM sync_runs WHERE id NOT IN (SELECT id FROM sync_runs ORDER BY id DESC LIMIT $MAX_RUN_ROWS);")
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: RuntimeException) {
            // Best effort (SQLiteException is a RuntimeException).
        }
    }

    /** Safety net: any row of [batch] still 'sending' (an exception skipped its outcome) goes back to
     *  pending; last_attempt_at stays set, so it still counts as "may have been sent". */
    private fun releaseClaimed(batch: List<SyncItem>) {
        try {
            val db = helper.writableDatabase
            for (item in batch) {
                db.execSQL("UPDATE sync_queue SET state = 'pending' WHERE id = ? AND state = 'sending';", arrayOf<Any>(item.queueId))
            }
        } catch (e: RuntimeException) {
            // Best effort; ensureSyncSchema() also returns stranded 'sending' rows to pending on next open.
        }
    }

    /**
     * Picks due rows and CLAIMS them in one transaction: state -> 'sending', last_attempt_at = now.
     * A row is held back while an OLDER row for the same (session, student) is still pending or
     * sending (same-student ordering), so a batch never contains two marks of one learner.
     * attempt_count is bumped when the outcome is recorded, not here. Rows whose status/method text
     * isn't a known value (corrupt/future data) are failed with a reason instead of crashing the drain.
     */
    private fun claimBatch(now: Long, limit: Int): List<SyncItem> {
        claimedBad = 0
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val bad = ArrayList<Long>()
            val list = db.rawQuery(
                "SELECT q.id, q.mutation_id, q.student_id, q.class_id, q.session_id, q.session_date, q.status, q.method, " +
                    "q.captured_at, q.attempt_count, COALESCE(st.school_id, c.school_id), st.csg_student_id, c.csg_class_id " +
                    "FROM sync_queue q LEFT JOIN students st ON st.id = q.student_id LEFT JOIN classes c ON c.id = q.class_id " +
                    "WHERE q.state = 'pending' AND q.next_attempt_at <= ? " +
                    "AND NOT EXISTS (SELECT 1 FROM sync_queue o WHERE o.session_id = q.session_id AND o.student_id = q.student_id " +
                    "AND o.id < q.id AND o.state IN ('pending', 'sending')) " +
                    "ORDER BY q.id LIMIT $limit;",
                arrayOf(now.toString())
            ).use { c ->
                val out = ArrayList<SyncItem>(c.count)
                while (c.moveToNext()) {
                    val status = AttendanceStatus.entries.firstOrNull { it.name == c.getString(6) }
                    val method = MarkMethod.entries.firstOrNull { it.name == c.getString(7) }
                    if (status == null || method == null) { bad.add(c.getLong(0)); continue }
                    out.add(
                        SyncItem(
                            c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getString(5),
                            status, method, c.getLong(8), c.getInt(9),
                            if (c.isNull(10)) null else c.getString(10),
                            if (c.isNull(11)) null else c.getString(11),
                            if (c.isNull(12)) null else c.getString(12),
                        )
                    )
                }
                out
            }
            for (id in bad) {
                db.execSQL(
                    "UPDATE sync_queue SET state = 'failed', reason_code = 'BAD_DATA', last_attempt_at = ?, attempt_count = attempt_count + 1, " +
                        "last_error = 'Unrecognised status/method value in the queue row (not sent)' WHERE id = ?;",
                    arrayOf<Any>(now, id)
                )
            }
            if (list.isNotEmpty()) {
                val claim = ContentValues().apply { put("state", STATE_SENDING); put("last_attempt_at", now) }
                for (item in list) db.update("sync_queue", claim, "id = ?", arrayOf(item.queueId.toString()))
            }
            db.setTransactionSuccessful()
            claimedBad = bad.size
            return list
        } finally {
            db.endTransaction()
        }
    }

    /**
     * CSG getClassRoster for every imported class of [schoolId], applied to the local tables.
     * Never touches palm links or attendance (see [RosterImporter]).
     */
    fun refreshRoster(schoolId: String): RosterRefreshResult {
        val transport = this.transport
        if (!transport.isConfigured) return RosterRefreshResult.Failed(transport.description)
        val classIds = helper.readableDatabase.rawQuery(
            "SELECT csg_class_id FROM classes WHERE school_id = ? AND csg_class_id IS NOT NULL ORDER BY csg_class_id;", arrayOf(schoolId)
        ).use { c -> val l = ArrayList<String>(); while (c.moveToNext()) l.add(c.getString(0)); l }
        val importer = RosterImporter(appContext)
        var added = 0; var updated = 0
        return try {
            for (id in classIds) {
                val r = importer.applyClassRoster(schoolId, transport.getClassRoster(schoolId, id), nameSimulated = true)
                added += r.studentsAdded; updated += r.studentsUpdated
            }
            RosterRefreshResult.Done(classIds.size, added, updated)
        } catch (e: IOException) {
            RosterRefreshResult.Failed(e.message ?: "Network error")
        }
    }

    private fun markSynced(item: SyncItem, now: Long) {
        val values = ContentValues().apply {
            put("state", STATE_SYNCED); put("synced_at", now); put("last_attempt_at", now)
            put("attempt_count", item.attemptCount + 1); putNull("last_error")
        }
        helper.writableDatabase.update("sync_queue", values, "id = ?", arrayOf(item.queueId.toString()))
    }

    /** Unreachable backend: keep the row pending, do NOT touch attempt_count, just wait a little. */
    private fun recordOffline(item: SyncItem, now: Long, message: String) {
        val values = ContentValues().apply {
            put("state", STATE_PENDING); put("last_error", message); put("last_attempt_at", now)
            put("next_attempt_at", now + OFFLINE_RETRY_MS)
        }
        helper.writableDatabase.update("sync_queue", values, "id = ?", arrayOf(item.queueId.toString()))
    }

    /** Returns true if the row is now Failed (permanent, or attempts exhausted). */
    private fun recordFailure(item: SyncItem, now: Long, message: String, permanent: Boolean): Boolean {
        val attempts = item.attemptCount + 1
        val exhausted = permanent || attempts >= MAX_ATTEMPTS
        val values = ContentValues().apply {
            put("attempt_count", attempts); put("last_error", message); put("last_attempt_at", now)
            put("state", if (exhausted) STATE_FAILED else STATE_PENDING)
            put("next_attempt_at", if (exhausted) 0L else now + backoffMs(attempts))
        }
        helper.writableDatabase.update("sync_queue", values, "id = ?", arrayOf(item.queueId.toString()))
        return exhausted
    }

    companion object {
        private val KNOWN_STATUSES = AttendanceStatus.entries.joinToString(",") { "'${it.name}'" }
        private val KNOWN_METHODS = MarkMethod.entries.joinToString(",") { "'${it.name}'" }

        /** Older builds persisted wording that names the simulation; show neutral text instead.
         *  (Storage is untouched; this only affects what the UI reads back.) */
        fun neutralise(text: String?): String? = text
            ?.replace("Simulated network: offline", "Network unavailable")
            ?.replace("Simulated timeout (not delivered)", "Request timed out")
            ?.replace("Simulated lost acknowledgement (record WAS stored)", "Acknowledgement not received")
            ?.replace("Simulated validation error (Reject next)", "Validation error: record rejected")
            ?.replace("Simulated CSG: ", "")
            ?.replace("SIMULATED CSG backend (on-device, not a real server)", "Sync paused")

        private const val STATE_PENDING = "pending"
        private const val STATE_SENDING = "sending"
        private const val STATE_SYNCED = "synced"
        private const val STATE_FAILED = "failed"
        private const val STATE_LOCAL_ONLY = "local_only"
        private const val META_LAST_ATTEMPT_AT = "last_attempt_at"
        private const val META_LAST_OUTCOME = "last_outcome"
        /** Small enough that a typical class (30-50 marks) syncs in a few batches, so progress is visible. */
        const val BATCH_SIZE = 20
        /** Newest sync_runs rows kept. */
        private const val MAX_RUN_ROWS = 50
        const val MAX_ATTEMPTS = 8
        /** How long rows wait after an unreachable-backend round (does not count as an attempt). */
        private const val OFFLINE_RETRY_MS = 30_000L
        private const val BASE_BACKOFF_MS = 30_000L
        /** With 8 attempts the uncapped schedule would reach 64 min; 15 min keeps the cap binding
         *  (attempts 6+ all wait 15 min) so a late retry can't vanish for an hour. */
        private const val MAX_BACKOFF_MS = 15 * 60_000L

        /** 30s, 1m, 2m, 4m, 8m, then 15m (cap), after the [attempt]th failed try (1-based). */
        fun backoffMs(attempt: Int): Long {
            val shift = (attempt - 1).coerceIn(0, 20)
            return minOf(BASE_BACKOFF_MS shl shift, MAX_BACKOFF_MS)
        }
    }
}
