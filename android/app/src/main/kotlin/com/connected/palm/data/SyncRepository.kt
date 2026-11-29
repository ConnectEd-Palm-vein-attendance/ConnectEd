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
    LocalOnly,
    /** Only the simulator answered: never really sent. */
    Practice }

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
    /** A real server may already have received this row on an earlier attempt. */
    val serverAttempted: Boolean = false,
    /** The learner was added on this phone, so it can create them on the server. */
    val addedHere: Boolean = false,
)

/** Per-record outcome returned by the server (or the simulated backend). */
sealed interface SyncAck {
    val mutationId: String
    /** Accepted. [duplicate] = the server had already seen this key (FR-06) -- still success. */
    data class Acked(override val mutationId: String, val duplicate: Boolean = false) : SyncAck
    /** Transient failure -- retry later with backoff. With [countsAttempt] false the row backs off but
     *  can never run out of attempts (a real server's own "try again", e.g. its database is down). */
    data class Retry(
        override val mutationId: String, val message: String, val countsAttempt: Boolean = true,
        /** The server doesn't have this phone's own learner: create them again before the next try. */
        val learnerMissing: Boolean = false,
    ) : SyncAck
    /** Permanent rejection -- do not auto-retry; surfaces in the failed list. */
    data class Rejected(override val mutationId: String, val message: String) : SyncAck
}

/** The service can't take requests right now (network, 5xx, 429): wait at least [retryAfterMs]. No attempt is counted. */
class SyncUnavailableException(message: String, val retryAfterMs: Long = 0, val status: Int = 0) : IOException(message)

/** The service answered but won't serve this phone or request (bad key, wrong address...): a person has
 *  to act. No attempt is counted and no row is failed. [needsNewSettings] = retrying alone can't help. */
class SyncBlockedException(message: String, val needsNewSettings: Boolean, val status: Int = 0) : IOException(message)

/** [SyncTransport.getClassRoster]: the service doesn't know this class. */
class SyncClassUnknownException(message: String) : IOException(message)

/** `ack_backend` of rows the on-device simulator answered. */
const val SIMULATED_BACKEND_ID = "sim"

/**
 * The network edge, swappable. Implementations: [NoBackendTransport] (honest stub),
 * SimulatedCsgTransport (debug demo) and [AppSyncTransport] (the cloud service). A real one must be
 * idempotent on [SyncItem.mutationId] and return one [SyncAck] per item; throwing [IOException] means
 * "nothing in this batch is known to have arrived" and retries the whole batch ([SyncBlockedException]
 * additionally pauses automatic sync).
 */
interface SyncTransport {
    /** False means there is no backend to talk to: the queue is left completely untouched. */
    val isConfigured: Boolean
    val description: String
    /** Recorded on every row this backend gives a final verdict on. */
    val backendId: String get() = SIMULATED_BACKEND_ID
    /** When set, only this school's rows are sent; the rest stay pending, untouched. */
    val schoolScope: String? get() = null
    /** CSG bulkMarkAttendance. Called off the main thread with NO app lock held. */
    @Throws(IOException::class)
    fun send(batch: List<SyncItem>): List<SyncAck>
    /** True when teacher-added learners can be created and edited here (see [HubLearnerSync]). */
    val supportsLearners: Boolean get() = false
    /** One directory mutation (`student.create` / `student.update`). */
    @Throws(IOException::class)
    fun sendLearner(mutation: org.json.JSONObject): LearnerAck = throw IOException("Learner sync is not available")
    /** The ID to ask for when creating the learner in local row [localId], where the phone chooses it
     *  (the same on every call); null = the server assigns one. */
    fun newLearnerId(localId: Long): String? = null
    /** CSG getClassRoster for one class ([csgClassId], e.g. SCH01-F1A) of [schoolId]. */
    @Throws(IOException::class)
    fun getClassRoster(schoolId: String, csgClassId: String): RosterClass
    /** [getClassRoster] for several classes, leaving out those the service doesn't know. */
    @Throws(IOException::class)
    fun getClassRosters(schoolId: String, csgClassIds: List<String>): List<RosterClass> = csgClassIds.mapNotNull {
        try {
            getClassRoster(schoolId, it)
        } catch (e: SyncClassUnknownException) {
            null
        }
    }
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
    data class Done(val classes: Int, val studentsAdded: Int, val studentsUpdated: Int, val classesUnknown: Int = 0) : RosterRefreshResult
    data class Failed(val message: String) : RosterRefreshResult
    /** A lesson is open in the school: nothing was changed. */
    data object LessonOpen : RosterRefreshResult
    /** New learners are still uploading: applying the roster now could add one twice. */
    data object LearnersPending : RosterRefreshResult
    /** The server asked the phone to wait (Retry-After): nothing was changed. */
    data class Waiting(val message: String) : RosterRefreshResult
    /** The server refused this phone (401/403...): nothing was changed. */
    data class Refused(val message: String) : RosterRefreshResult
}

/** [synced] reached a server; [practice] were only answered by the simulator and never left the phone.
 *  [otherSchool] is the part of [pending] held back because it belongs to a school this phone's key can't write to. */
data class QueueCounts(
    val pending: Int, val synced: Int, val failed: Int, val localOnly: Int = 0, val otherSchool: Int = 0, val practice: Int = 0,
    /** The part of [localOnly] that will be sent once its learner has been added on the server. */
    val awaitingLearner: Int = 0,
    /** The part of [pending] held until the server has confirmed its learner, added on this phone. */
    val heldForLearner: Int = 0,
)

/** Capture-to-synced latency (captured_at -> synced_at) over [count] synced rows. */
data class LatencyStats(val count: Int, val medianMs: Long, val worstMs: Long)

/** What setting up a server would upload to it: [resend] marks already shown as synced or failed that
 *  go again, [waiting] marks not yet delivered, and [heldOtherSchool] re-queued marks of other schools
 *  that stay on the phone until their school's key is entered. */
data class ServerSwitchPreview(val resend: Int, val waiting: Int, val heldOtherSchool: Int, val learners: Int = 0)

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
    /** A simulator run: nothing left the phone. */
    val practice: Boolean = false,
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
    /** Teacher-added learners given an ID, and otherwise altered or edited upstream, during this run
     *  (reported whatever else happened, so screens can reload the roster). */
    val learnersAdded: Int get() = 0
    val learnersChanged: Int get() = 0

    /** Transport reports no backend; nothing was sent and no row was changed. */
    data class NotConfigured(val message: String) : SyncRunResult
    data object NothingDue : SyncRunResult
    /** The transport could not be reached (IOException / simulated Offline). Nothing counted against
     *  the rows' attempt budget; they simply wait [waiting] for the next window (FR-05). [attempted] false =
     *  the queue-wide wait from an earlier failure is still running, so nothing was sent this time. [busy] =
     *  the server asked the phone to wait (Retry-After). */
    data class Offline(
        val message: String, val waiting: Int, val attempted: Boolean = true, val busy: Boolean = false,
        override val learnersAdded: Int = 0, override val learnersChanged: Int = 0,
    ) : SyncRunResult
    /** The server refused this phone or request; no row was failed. [attempted] false = automatic sync
     *  is still paused from an earlier refusal, so nothing was sent this time. */
    data class Blocked(
        val message: String, val attempted: Boolean,
        override val learnersAdded: Int = 0, override val learnersChanged: Int = 0,
    ) : SyncRunResult
    data class Completed(
        val synced: Int, val retrying: Int, val failed: Int,
        override val learnersAdded: Int = 0, override val learnersChanged: Int = 0,
        /** Teacher-added learners refused, and put off after a failed request. */
        val learnersRejected: Int = 0, val learnersDeferred: Int = 0,
    ) : SyncRunResult
    /** The phone's own database or code failed; rows stay queued. */
    data object LocalFailure : SyncRunResult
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
    private val learnerSync = HubLearnerSync(helper)
    /** Rows the last claimBatch failed as unreadable (syncNow calls are serialised by the caller). */
    private var claimedBad = 0

    /** Swappable at runtime (dev control: stub vs simulated CSG). Methods read it once into a local. */
    @Volatile var transport: SyncTransport = transport

    val backendConfigured: Boolean get() = transport.isConfigured
    val backendDescription: String get() = transport.description
    /** The simulator is in use: whatever it "syncs" never leaves the phone. */
    val practiceMode: Boolean get() = transport.let { it.isConfigured && it.backendId == SIMULATED_BACKEND_ID }

    /** SQL: only rows a real server answered, unless practising (then every row). */
    private fun realOnly(): String = if (practiceMode) "" else " AND IFNULL(ack_backend, '$SIMULATED_BACKEND_ID') <> '$SIMULATED_BACKEND_ID'"

    // --- reads ------------------------------------------------------------------------------

    fun counts(): QueueCounts {
        val scope = transport.schoolScope
        var pending = 0; var synced = 0; var failed = 0; var localOnly = 0
        helper.readableDatabase.rawQuery("SELECT state, COUNT(*) FROM sync_queue GROUP BY state;", null).use { c ->
            while (c.moveToNext()) when (c.getString(0)) {
                STATE_PENDING, STATE_SENDING -> pending += c.getInt(1)
                STATE_SYNCED -> synced = c.getInt(1)
                STATE_FAILED -> failed = c.getInt(1)
                STATE_LOCAL_ONLY -> localOnly = c.getInt(1)
            }
        }
        val otherSchool = if (scope == null) 0 else pending - waitingCount(scope)
        val practice = helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_queue WHERE state = 'synced' AND IFNULL(ack_backend, '$SIMULATED_BACKEND_ID') = '$SIMULATED_BACKEND_ID';", null
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        // Held only until the learner has an ID: teacher-added, in a class this server knows.
        val awaiting = if (scope == null || !transport.supportsLearners) 0 else helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_queue q JOIN students s ON s.id = q.student_id JOIN classes c ON c.id = s.class_id " +
                "WHERE q.state = 'local_only' AND s.added_by_teacher = 1 AND c.school_id = ? AND c.csg_class_id IS NOT NULL;", arrayOf(scope)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val server = learnerServer(transport)
        val held = if (server == null || scope == null) 0 else helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_queue q WHERE q.state IN ('pending', 'sending') AND ${unconfirmed("q")}" + inSchool("q", scope) + ";",
            arrayOf(server, scope)
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        return QueueCounts(pending, synced - practice, failed, localOnly, otherSchool.coerceAtLeast(0), practice, awaiting, held)
    }

    /** The server teacher-added learners must be confirmed on before their marks go; null = no such rule. */
    private fun learnerServer(transport: SyncTransport): String? =
        if (transport.supportsLearners) transport.backendId.substringBefore('#') else null

    /** SQL condition (one `?` argument, the server): queue row [alias] belongs to a teacher-added learner
     *  who has an ID that this server has not accepted for them (not created there yet, or the ID turned
     *  out to be another learner's). */
    private fun unconfirmed(alias: String): String =
        "EXISTS (SELECT 1 FROM students w WHERE w.id = $alias.student_id AND w.added_by_teacher = 1 " +
            "AND w.csg_student_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM hub_learners h WHERE h.student_id = w.id " +
            "AND h.hub = ? AND h.csg_id = w.csg_student_id AND IFNULL(h.error, '') NOT LIKE '${HubLearnerSync.ID_IN_USE}%'))"

    /** Wall-clock millis of the newest ack (`synced_at`), or null if nothing has synced yet. */
    fun lastSyncedAt(): Long? =
        helper.readableDatabase.rawQuery("SELECT MAX(synced_at) FROM sync_queue WHERE state = 'synced'" + realOnly() + ";", null)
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
                "WHERE state = 'synced' AND synced_at IS NOT NULL AND requeued = 0 AND captured_at >= ?" + realOnly() + " ORDER BY d;",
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
            "SELECT id, started_at, attempted, acked, duplicates, retried, failed, outcome, practice FROM sync_runs " +
                (if (practiceMode) "" else "WHERE practice = 0 ") + "ORDER BY id DESC LIMIT $limit;", null
        ).use { c ->
            val list = ArrayList<SyncRunEntry>(c.count)
            while (c.moveToNext()) {
                list.add(
                    SyncRunEntry(
                        c.getLong(0), c.getLong(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5), c.getInt(6), c.getString(7),
                        practice = c.getInt(8) == 1,
                    )
                )
            }
            list
        }

    /** Rows waiting to be sent (pending or claimed) to [scope]'s school (null = any), regardless of backoff. */
    private fun waitingCount(scope: String?): Int =
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_queue q WHERE q.state IN ('pending', 'sending')" + inSchool("q", scope) + ";",
            listOfNotNull(scope).toTypedArray()
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** Rows claimBatch could take right now: due, known status/method, and not held back behind an
     *  older row of the same (session, student). Used for the progress total, so it excludes rows that
     *  will never be part of a batch this round. */
    private fun claimableCount(now: Long, scope: String?, server: String?): Int =
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM sync_queue q WHERE q.state = 'pending' AND q.next_attempt_at <= ? " +
                "AND q.status IN ($KNOWN_STATUSES) AND q.method IN ($KNOWN_METHODS) " +
                "AND NOT EXISTS (SELECT 1 FROM sync_queue o WHERE o.session_id = q.session_id AND o.student_id = q.student_id " +
                "AND o.id < q.id AND o.state IN ('pending', 'sending'))" +
                (if (server != null) " AND NOT ${unconfirmed("q")}" else "") + inSchool("q", scope) + ";",
            listOfNotNull(now.toString(), server, scope).toTypedArray()
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /** SQL condition (one `?` argument) limiting queue rows [alias] to a school; empty when unscoped. */
    private fun inSchool(alias: String, scope: String?): String =
        if (scope == null) "" else " AND ${schoolOf(alias)} = ?"

    /** A queue row's school: the learner's, else the session class's (same rule claimBatch uses). */
    private fun schoolOf(alias: String): String =
        "COALESCE((SELECT s.school_id FROM students s WHERE s.id = $alias.student_id), " +
            "(SELECT c.school_id FROM classes c WHERE c.id = $alias.class_id))"

    /** Wall-clock millis of the last [syncNow] call (even one that found no backend), or null. */
    fun lastAttemptAt(): Long? = meta(META_LAST_ATTEMPT_AT)?.toLongOrNull()

    /** Human-readable outcome of that last call. */
    fun lastOutcome(): String? = neutralise(meta(META_LAST_OUTCOME))

    /** Teacher-added learners the server refused. */
    fun learnerProblems(): List<LearnerProblem> = learnerSync.problems()

    fun failedEntries(limit: Int = 50): List<SyncEntry> = entries("q.state = 'failed'", emptyArray(), limit)

    /** Newest queue rows (every verified/captured write) -- the FR-10 audit trail, optionally for one class. */
    fun auditEntries(classId: Long?, limit: Int = 30): List<SyncEntry> =
        if (classId == null) entries("1=1", emptyArray(), limit) else entries("q.class_id = ?", arrayOf(classId.toString()), limit)

    private fun entries(where: String, args: Array<String>, limit: Int): List<SyncEntry> =
        helper.readableDatabase.rawQuery(
            "SELECT q.id, q.student_id, COALESCE(s.csg_student_id, CAST(q.student_id AS TEXT)), COALESCE(s.name, q.student_name), " +
                "q.status, q.method, q.captured_at, q.state, q.attempt_count, q.last_error, IFNULL(q.ack_backend, '$SIMULATED_BACKEND_ID') " +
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
                        when (c.getString(7)) { STATE_SYNCED -> if (c.getString(10) == SIMULATED_BACKEND_ID) SyncState.Practice else SyncState.Synced; STATE_FAILED -> SyncState.Failed; STATE_LOCAL_ONLY -> SyncState.LocalOnly; else -> SyncState.Pending },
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

    /** Why the server last refused this phone, until a send succeeds or the settings change. */
    fun blockedMessage(): String? = meta(META_BLOCKED_MESSAGE)?.takeIf { it.isNotEmpty() }

    // --- actions ----------------------------------------------------------------------------

    /** Lifts every queue-wide pause (refusal, unreachable, Retry-After): settings changed or a send worked. */
    fun clearPauses() {
        helper.writableDatabase.delete(
            "sync_meta", "key IN (?, ?, ?, ?, ?)",
            arrayOf(META_BLOCKED_MESSAGE, META_BLOCKED_UNTIL, META_WAIT_UNTIL, META_WAIT_STRICT, META_WAIT_MESSAGE)
        )
    }

    /**
     * Call when a real server is set up or the app starts with one. Marks that never reached it go
     * back to Pending, due now, keeping their idempotency key:
     *  - every synced/failed row the on-device simulator (or an older build) answered, whatever its
     *    school -- it never reached any server; other schools' rows then wait for their own key;
     *  - [schoolId]'s rows answered by a different server address (the server dedupes if it has them).
     * Only rows that still match a mark on the phone go back: one that was undone or replaced since is
     * left as audit history, and a never-delivered pending row with no matching mark is dropped (what
     * Undo would have done). Never-delivered rows become retractable by Undo again.
     * Rows already answered by [backendId] are left alone, so running this again changes nothing.
     * Local-only learners' rows are never touched. Must not run during a drain. Returns rows re-queued.
     */
    fun activateBackend(backendId: String, schoolId: String): Int {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("sync_queue", "state = 'pending' AND server_attempted = 0 AND NOT ${stillMarked("sync_queue")}", null)
            val values = ContentValues().apply {
                put("state", STATE_PENDING); put("attempt_count", 0); put("next_attempt_at", 0)
                putNull("synced_at"); putNull("last_error"); putNull("ack_backend"); put("requeued", 1)
            }
            val moved = db.update("sync_queue", values, REQUEUE_CONDITION, arrayOf(backendId, schoolId))
            // Learner IDs issued by another server address are not carried over to this one.
            learnerSync.detach(db, backendId.substringBefore('#'), schoolId)
            // last_attempt_at is what Undo and supersede look at: clear it where no server ever had the row.
            db.execSQL("UPDATE sync_queue SET last_attempt_at = NULL WHERE state = 'pending' AND server_attempted = 0")
            db.setTransactionSuccessful()
            return moved
        } finally {
            db.endTransaction()
        }
    }

    /** What [activateBackend] and the drains after it would upload. Changes nothing. */
    fun previewActivation(backendId: String, schoolId: String): ServerSwitchPreview {
        fun count(where: String, vararg args: String): Int =
            helper.readableDatabase.rawQuery("SELECT COUNT(*) FROM sync_queue WHERE $where;", arrayOf(*args))
                .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val school = schoolOf("sync_queue")
        return ServerSwitchPreview(
            resend = count("$REQUEUE_CONDITION AND $school = ?", backendId, schoolId, schoolId),
            waiting = count(
                "state IN ('pending', 'sending') AND (server_attempted = 1 OR ${stillMarked("sync_queue")}) AND $school = ?", schoolId
            ),
            heldOtherSchool = count("$REQUEUE_CONDITION AND IFNULL($school, '') <> ?", backendId, schoolId, schoolId),
            learners = learnerSync.countToSend(backendId.substringBefore('#'), schoolId),
        )
    }

    /** SQL: the queue row [alias] still describes a mark held on the phone. */
    private fun stillMarked(alias: String): String =
        "EXISTS (SELECT 1 FROM attendance a WHERE a.session_id = $alias.session_id AND a.student_id = $alias.student_id " +
            "AND a.status = $alias.status AND a.method = $alias.method AND a.marked_at = $alias.captured_at)"

    /** Puts Failed rows (one, or all when [queueId] is null) back to Pending, due immediately,
     *  with a fresh attempt budget. The idempotency key is kept, so a record that did reach the
     *  server on an earlier attempt is reconciled rather than duplicated (FR-06). last_attempt_at is
     *  deliberately left alone: it is the "may have reached the server" marker (see PalmDbHelper).
     *  Only rows that still match a mark on the phone: a failed row was not stored, so one undone or
     *  replaced since (whoever rejected it) must not be sent after all. */
    fun retryFailed(queueId: Long? = null): Int {
        val values = ContentValues().apply {
            put("state", STATE_PENDING); put("attempt_count", 0); put("next_attempt_at", 0)
        }
        val retryable = "state = 'failed' AND ${stillMarked("sync_queue")}"
        return if (queueId == null) {
            helper.writableDatabase.update("sync_queue", values, retryable, null)
        } else {
            helper.writableDatabase.update("sync_queue", values, "id = ? AND $retryable", arrayOf(queueId.toString()))
        }
    }

    /** What a "Sync now" press does before draining: failed marks get another go and waiting ones are
     *  due at once. A server's Retry-After still holds (it is a queue-wide wait, see [syncNow]). */
    fun prepareManualSync() {
        retryFailed(null)
        learnerSync.prepareRetry()
        helper.writableDatabase.execSQL("UPDATE sync_queue SET next_attempt_at = 0 WHERE state = 'pending'")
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
     * [SyncAck.Retry] with countsAttempt, and any [SyncAck.Rejected], do count.
     * A [SyncBlockedException] (e.g. 401) likewise counts nothing: rows stay pending and automatic
     * calls stop sending until the settings change (or for a few minutes when a retry might help);
     * a manual call always tries. Rows a server refused this way count as never delivered.
     * An unreachable server also makes the whole queue wait (newer rows included) before the next
     * automatic call; a server's Retry-After holds manual calls too.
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
        val scope = transport.schoolScope
        if (auto && now < (meta(META_BLOCKED_UNTIL)?.toLongOrNull() ?: 0L)) {
            blockedMessage()?.let { return SyncRunResult.Blocked(it, attempted = false) }
        }
        if (!networkAvailable) {
            // The phone itself has no network: send nothing, claim nothing, burn no attempts (FR-05).
            // No sync_runs row either: nothing was attempted.
            val waiting = waitingCount(scope)
            if (!auto) setMeta(META_LAST_OUTCOME, "Offline: $waiting waiting")
            return SyncRunResult.Offline("No network connection", waiting)
        }
        // Queue-wide not-before time. A stored time further off than any wait we set (the phone clock
        // moved back) is ignored.
        val waitMs = (meta(META_WAIT_UNTIL)?.toLongOrNull() ?: 0L) - now
        val strict = meta(META_WAIT_STRICT) == "1"
        if (waitMs in 1..MAX_WAIT_MS && (auto || strict)) {
            val message = (meta(META_WAIT_MESSAGE) ?: "Waiting before the next try") +
                if (strict) ". Try again in ${(waitMs + 999) / 1000} s" else ""
            val waiting = waitingCount(scope)
            if (!auto) setMeta(META_LAST_OUTCOME, "Not sent: $message")
            return SyncRunResult.Offline(message, waiting, attempted = false, busy = strict)
        }
        var sent = 0
        var synced = 0; var duplicates = 0; var retrying = 0; var failed = 0; var any = false
        var offlineMessage: String? = null; var offlineRows = 0
        var blocked: SyncBlockedException? = null
        var retryAfterMs = 0L
        var runOutcome = "Interrupted"
        // New and edited teacher-added learners first: their marks need the ID the server assigns. A
        // problem with that step alone doesn't keep other attendance back.
        var learners = HubLearnerSync.Outcome()
        if (scope != null && transport.supportsLearners) {
            learners = learnerSync.run(transport, transport.backendId.substringBefore('#'), scope, now)
            val halt = learners.halt
            if (halt != null) {
                val message = halt.message ?: "Network error"
                val at = System.currentTimeMillis()
                val refused = halt as? SyncBlockedException
                val retryAfter = (halt as? SyncUnavailableException)?.retryAfterMs ?: 0L
                if (refused != null) setBlocked(message, refused.needsNewSettings, at)
                else setWait(at + maxOf(OFFLINE_RETRY_MS, retryAfter), retryAfter > 0, message)
                val outcome = if (refused != null) "Blocked" else "Offline"
                setMeta(META_LAST_ATTEMPT_AT, now.toString())
                setMeta(META_LAST_OUTCOME, "$outcome: $message")
                recordRun(now, 0, 0, 0, 0, 0, outcome, practice = false)
                return if (refused != null) {
                    SyncRunResult.Blocked(message, attempted = true, learners.added, learners.changed)
                } else {
                    SyncRunResult.Offline(
                        message, waitingCount(scope), busy = retryAfter > 0,
                        learnersAdded = learners.added, learnersChanged = learners.changed,
                    )
                }
            }
        }
        val learnerNews = learners.added + learners.changed + learners.rejected > 0
        try {
            fun markAny() {
                if (!any && auto) setMeta(META_LAST_ATTEMPT_AT, now.toString())
                any = true
            }
            while (true) {
                val batch = claimBatch(
                    now, BATCH_SIZE, scope, learnerServer(transport), realServer = transport.backendId != SIMULATED_BACKEND_ID,
                )
                // Rows with unreadable status/method are failed inside claimBatch: still a real attempt
                // (counted, logged), never reported as "nothing due".
                val bad = claimedBad
                if (bad > 0) { markAny(); sent += bad; failed += bad }
                if (batch.isEmpty()) { if (bad > 0) continue else break }
                markAny()
                sent += batch.size
                // Total = what has been sent plus what is claimable now (held-back rows join as their
                // older sibling settles), so "sent" reaches "total" when the run ends normally.
                val total = sent + runCatching { claimableCount(now, scope, learnerServer(transport)) }.getOrDefault(0)
                runCatching { onProgress?.invoke(sent, total) }
                try {
                    val acks: Map<String, SyncAck>? = try {
                        transport.send(batch).associateBy { it.mutationId }
                    } catch (e: SyncBlockedException) {
                        blocked = e
                        null
                    } catch (e: IOException) {
                        offlineMessage = e.message ?: "Network error"
                        retryAfterMs = (e as? SyncUnavailableException)?.retryAfterMs ?: 0L
                        null
                    } catch (e: RuntimeException) {
                        // A transport bug must not strand claimed rows; treat as a transient server-side retry.
                        batch.associate { it.mutationId to (SyncAck.Retry(it.mutationId, "Transport error: ${e.message}") as SyncAck) }
                    }
                    val ackTime = System.currentTimeMillis() // synced_at = when the ack arrived, not when the run began
                    val db = helper.writableDatabase
                    db.beginTransaction()
                    try {
                        val refusal = blocked
                        if (refusal != null) {
                            for (item in batch) recordBlocked(item, ackTime, refusal.message.orEmpty())
                            offlineRows += batch.size
                            setBlocked(refusal.message.orEmpty(), refusal.needsNewSettings, ackTime)
                        } else if (acks == null) {
                            for (item in batch) recordOffline(item, ackTime, offlineMessage ?: "Network error", retryAfterMs)
                            offlineRows += batch.size
                            setWait(ackTime + maxOf(OFFLINE_RETRY_MS, retryAfterMs), retryAfterMs > 0, offlineMessage ?: "Network error")
                        } else {
                            clearPauses()
                            for (item in batch) {
                                when (val ack = acks[item.mutationId] ?: SyncAck.Retry(item.mutationId, "No acknowledgement from server")) {
                                    is SyncAck.Acked -> { markSynced(item, ackTime, transport.backendId); synced++; if (ack.duplicate) duplicates++ }
                                    is SyncAck.Retry -> {
                                        if (ack.learnerMissing) learnerSync.recreate(item.studentId)
                                        if (recordFailure(item, ackTime, ack.message, transport.backendId, permanent = false, countsAttempt = ack.countsAttempt)) failed++
                                        else retrying++
                                    }
                                    is SyncAck.Rejected -> { recordFailure(item, ackTime, ack.message, transport.backendId, permanent = true); failed++ }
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
                if (offlineMessage != null || blocked != null) break // don't claim further batches this round
            }
            if (!any) {
                if (learnerNews) {
                    clearPauses()
                    return SyncRunResult.Completed(
                        0, 0, 0, learners.added, learners.changed, learners.rejected, learners.deferred,
                    )
                }
                learners.deferredMessage?.let {
                    setMeta(META_LAST_ATTEMPT_AT, now.toString())
                    setMeta(META_LAST_OUTCOME, "New learner not sent: $it")
                    return SyncRunResult.Offline(it, waitingCount(scope))
                }
                if (!auto) setMeta(META_LAST_OUTCOME, "Nothing due to send")
                return SyncRunResult.NothingDue
            }
            blocked?.let {
                val message = it.message.orEmpty()
                runOutcome = "Blocked"
                setMeta(META_LAST_OUTCOME, "Blocked: $message")
                return SyncRunResult.Blocked(message, attempted = true, learners.added, learners.changed)
            }
            if (offlineMessage != null) {
                val waiting = offlineRows
                runOutcome = "Offline"
                setMeta(META_LAST_OUTCOME, "Offline: $waiting waiting ($offlineMessage)")
                return SyncRunResult.Offline(
                    offlineMessage, waiting, busy = retryAfterMs > 0,
                    learnersAdded = learners.added, learnersChanged = learners.changed,
                )
            }
            runOutcome = if (failed > 0) "Completed with failures" else if (retrying > 0) "Completed, some retrying" else "Completed"
            setMeta(META_LAST_OUTCOME, "Synced $synced, retrying $retrying, failed $failed")
            return SyncRunResult.Completed(
                synced, retrying, failed, learners.added, learners.changed, learners.rejected, learners.deferred,
            )
        } finally {
            // Only real attempts are logged (an auto tick that found nothing due leaves no row).
            if (any) recordRun(now, sent, synced, duplicates, retrying + offlineRows, failed, runOutcome, transport.backendId == SIMULATED_BACKEND_ID)
        }
    }

    /** Persists one run and trims the table to the newest [MAX_RUN_ROWS]. Never throws: the history is
     *  a convenience and must not break (or crash) the drain that produced it. */
    private fun recordRun(
        startedAt: Long, attempted: Int, acked: Int, duplicates: Int, retried: Int, failed: Int, outcome: String, practice: Boolean,
    ) {
        try {
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                // Repeated unreachable rounds are one story, not many: fold into the previous Offline row.
                val prev = if (outcome != "Offline" && outcome != "Blocked") null else
                    db.rawQuery("SELECT id, outcome, practice FROM sync_runs ORDER BY id DESC LIMIT 1;", null).use { c ->
                        if (c.moveToFirst() && c.getString(1) == outcome && (c.getInt(2) == 1) == practice) c.getLong(0) else null
                    }
                if (prev != null) {
                    db.execSQL(
                        "UPDATE sync_runs SET started_at = ?, attempted = ?, retried = ? WHERE id = ?;",
                        arrayOf<Any>(startedAt, attempted, retried, prev)
                    )
                    db.setTransactionSuccessful()
                    return
                }
                db.execSQL(
                    "INSERT INTO sync_runs (started_at, attempted, acked, duplicates, retried, failed, outcome, practice) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?);",
                    arrayOf<Any>(startedAt, attempted, acked, duplicates, retried, failed, outcome, if (practice) 1 else 0)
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
    private fun claimBatch(now: Long, limit: Int, scope: String?, server: String?, realServer: Boolean): List<SyncItem> {
        claimedBad = 0
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val bad = ArrayList<Long>()
            val list = db.rawQuery(
                "SELECT q.id, q.mutation_id, q.student_id, q.class_id, q.session_id, q.session_date, q.status, q.method, " +
                    "q.captured_at, q.attempt_count, COALESCE(st.school_id, c.school_id), st.csg_student_id, c.csg_class_id, " +
                    "q.server_attempted, IFNULL(st.added_by_teacher, 0) " +
                    "FROM sync_queue q LEFT JOIN students st ON st.id = q.student_id LEFT JOIN classes c ON c.id = q.class_id " +
                    "WHERE q.state = 'pending' AND q.next_attempt_at <= ? " +
                    "AND NOT EXISTS (SELECT 1 FROM sync_queue o WHERE o.session_id = q.session_id AND o.student_id = q.student_id " +
                    "AND o.id < q.id AND o.state IN ('pending', 'sending'))" +
                    (if (server != null) " AND NOT ${unconfirmed("q")}" else "") + inSchool("q", scope) + " " +
                    "ORDER BY q.id LIMIT $limit;",
                listOfNotNull(now.toString(), server, scope).toTypedArray()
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
                            serverAttempted = c.getInt(13) == 1,
                            addedHere = c.getInt(14) == 1,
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
                val claim = ContentValues().apply {
                    put("state", STATE_SENDING); put("last_attempt_at", now)
                    if (realServer) put("server_attempted", 1) // before the call, so a crash leaves it set
                }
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
     * CSG getClassRoster for every imported class of [schoolId], applied to the local tables in one
     * transaction. Never touches palm links or attendance (see [RosterImporter]). Nothing changes while
     * any lesson of the school is open (checked inside that transaction, so one can't start in between),
     * while a server's Retry-After is running, or if any class can't be fetched. A Retry-After or a
     * refusal met here is recorded like one met while uploading.
     */
    fun refreshRoster(schoolId: String, now: Long = System.currentTimeMillis()): RosterRefreshResult {
        val transport = this.transport
        if (!transport.isConfigured) return RosterRefreshResult.Failed(transport.description)
        transport.schoolScope?.let {
            if (it != schoolId) return RosterRefreshResult.Failed("This phone is set up for school $it. Switch to that school to refresh its roster.")
        }
        val waitMs = (meta(META_WAIT_UNTIL)?.toLongOrNull() ?: 0L) - now
        if (meta(META_WAIT_STRICT) == "1" && waitMs in 1..MAX_WAIT_MS) {
            return RosterRefreshResult.Waiting("The cloud service asked this phone to wait. Try again in ${(waitMs + 999) / 1000} s")
        }
        if (lessonOpen(schoolId)) return RosterRefreshResult.LessonOpen
        if (learnerSync.awaitingId(helper.writableDatabase, schoolId)) return RosterRefreshResult.LearnersPending
        val classIds = helper.readableDatabase.rawQuery(
            "SELECT csg_class_id FROM classes WHERE school_id = ? AND csg_class_id IS NOT NULL ORDER BY csg_class_id;", arrayOf(schoolId)
        ).use { c -> val l = ArrayList<String>(); while (c.moveToNext()) l.add(c.getString(0)); l }
        val rosters = try {
            transport.getClassRosters(schoolId, classIds)
        } catch (e: SyncBlockedException) {
            val message = e.message.orEmpty()
            setBlocked(message, e.needsNewSettings, now)
            return RosterRefreshResult.Refused(message)
        } catch (e: IOException) {
            val message = e.message ?: "Network error"
            val retryAfter = (e as? SyncUnavailableException)?.retryAfterMs ?: 0L
            if (retryAfter <= 0) return RosterRefreshResult.Failed(message)
            setWait(now + retryAfter, strict = true, message)
            return RosterRefreshResult.Waiting(message)
        }
        // e.g. a retired class kept for its history: the others still refresh
        val unknown = classIds.size - rosters.size
        if (classIds.isNotEmpty() && rosters.isEmpty()) {
            return RosterRefreshResult.Failed("The cloud service didn't recognise any of this school's classes. Check the setup.")
        }
        val importer = RosterImporter(appContext)
        var added = 0; var updated = 0
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (lessonOpen(schoolId)) return RosterRefreshResult.LessonOpen
            if (learnerSync.awaitingId(db, schoolId)) return RosterRefreshResult.LearnersPending
            for (roster in rosters) {
                val r = importer.applyClassRoster(schoolId, roster, nameSimulated = true, hub = transport.backendId.substringBefore('#'))
                added += r.studentsAdded; updated += r.studentsUpdated
            }
            if (rosters.isNotEmpty()) db.delete("sync_meta", "key IN (?, ?)", arrayOf(META_BLOCKED_MESSAGE, META_BLOCKED_UNTIL))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return RosterRefreshResult.Done(rosters.size, added, updated, unknown)
    }

    /** A lesson is open on a class of the school, or on one that still holds its learners. */
    private fun lessonOpen(schoolId: String): Boolean =
        helper.writableDatabase.rawQuery(
            "SELECT 1 FROM attendance_sessions a JOIN classes c ON c.id = a.class_id WHERE a.ended_at IS NULL AND " +
                "(c.school_id = ? OR EXISTS (SELECT 1 FROM students s WHERE s.class_id = c.id AND s.school_id = ?)) LIMIT 1;",
            arrayOf(schoolId, schoolId)
        ).use { it.moveToFirst() }

    private fun setBlocked(message: String, needsNewSettings: Boolean, now: Long) {
        setMeta(META_BLOCKED_MESSAGE, message)
        setMeta(META_BLOCKED_UNTIL, (if (needsNewSettings) Long.MAX_VALUE else now + BLOCKED_RETRY_MS).toString())
    }

    private fun setWait(until: Long, strict: Boolean, message: String) {
        setMeta(META_WAIT_UNTIL, until.toString())
        setMeta(META_WAIT_STRICT, if (strict) "1" else "0")
        setMeta(META_WAIT_MESSAGE, message)
    }

    private fun markSynced(item: SyncItem, now: Long, backendId: String) {
        val values = ContentValues().apply {
            put("state", STATE_SYNCED); put("synced_at", now); put("last_attempt_at", now); put("ack_backend", backendId)
            put("attempt_count", item.attemptCount + 1); putNull("last_error")
        }
        helper.writableDatabase.update("sync_queue", values, "id = ?", arrayOf(item.queueId.toString()))
    }

    /** Unreachable backend: keep the row pending, do NOT touch attempt_count, just wait a little. */
    private fun recordOffline(item: SyncItem, now: Long, message: String, retryAfterMs: Long) {
        val values = ContentValues().apply {
            put("state", STATE_PENDING); put("last_error", message); put("last_attempt_at", now)
            put("next_attempt_at", now + maxOf(OFFLINE_RETRY_MS, retryAfterMs))
        }
        helper.writableDatabase.update("sync_queue", values, "id = ?", arrayOf(item.queueId.toString()))
    }

    /** Refused by the server: keep the row pending and immediately due (the pause is on the whole
     *  queue, see [syncNow]), do NOT touch attempt_count. A refused batch was not stored (a batch is
     *  one request, [BATCH_SIZE] being under the server's limit), so unless an earlier attempt may have
     *  got through, the row goes back to never-delivered: Undo can withdraw it, and it is dropped if
     *  the mark was undone or replaced while the request was out. */
    private fun recordBlocked(item: SyncItem, now: Long, message: String) {
        val db = helper.writableDatabase
        val id = arrayOf(item.queueId.toString())
        if (!item.serverAttempted && db.delete("sync_queue", "id = ? AND NOT ${stillMarked("sync_queue")}", id) > 0) return
        val values = ContentValues().apply {
            put("state", STATE_PENDING); put("last_error", message); put("next_attempt_at", 0)
            if (item.serverAttempted) {
                put("last_attempt_at", now)
            } else {
                putNull("last_attempt_at"); put("server_attempted", 0)
            }
        }
        db.update("sync_queue", values, "id = ?", id)
    }

    /** Returns true if the row is now Failed (permanent, or counted attempts exhausted). */
    private fun recordFailure(
        item: SyncItem, now: Long, message: String, backendId: String, permanent: Boolean, countsAttempt: Boolean = true,
    ): Boolean {
        val attempts = item.attemptCount + 1
        val exhausted = permanent || (countsAttempt && attempts >= MAX_ATTEMPTS)
        val values = ContentValues().apply {
            put("attempt_count", attempts); put("last_error", message); put("last_attempt_at", now)
            if (exhausted) put("ack_backend", backendId)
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
        private const val META_BLOCKED_MESSAGE = "blocked_message"
        private const val META_BLOCKED_UNTIL = "blocked_until"
        private const val META_WAIT_UNTIL = "not_before"
        private const val META_WAIT_STRICT = "not_before_strict"
        private const val META_WAIT_MESSAGE = "not_before_message"
        /** Longest wait ever set (the transport caps Retry-After at 15 min). */
        private const val MAX_WAIT_MS = 15 * 60_000L
        /** Rows [activateBackend] sends again. Arguments: the new backend id, its school. */
        private const val REQUEUE_CONDITION =
            "state IN ('synced', 'failed') AND IFNULL(reason_code, '') <> 'BAD_DATA' " +
                "AND EXISTS (SELECT 1 FROM students s WHERE s.id = sync_queue.student_id AND s.csg_student_id IS NOT NULL) " +
                "AND EXISTS (SELECT 1 FROM attendance a WHERE a.session_id = sync_queue.session_id " +
                "AND a.student_id = sync_queue.student_id AND a.status = sync_queue.status AND a.method = sync_queue.method " +
                "AND a.marked_at = sync_queue.captured_at) " +
                "AND (IFNULL(ack_backend, 'sim') = 'sim' " +
                "OR (ack_backend <> ? AND COALESCE((SELECT s.school_id FROM students s WHERE s.id = sync_queue.student_id), " +
                "(SELECT c.school_id FROM classes c WHERE c.id = sync_queue.class_id)) = ?))"
        /** Automatic sync's pause after a refusal that might clear by itself (e.g. a server mid-deploy). */
        private const val BLOCKED_RETRY_MS = 5 * 60_000L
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
