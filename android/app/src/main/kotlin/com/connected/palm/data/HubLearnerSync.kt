package com.connected.palm.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

// Implements: FR-05/FR-06 for teacher-added learners. The phone proposes the student_id
// ([SyncTransport.newLearnerId]); once the server has accepted the learner under it, their attendance can
// be uploaded like anyone else's. Only name, class and admission number are sent. The phone creates and
// edits; it cannot withdraw a learner. ("hub" in names here and in `hub_learners` = the sync server.)

/** The server's current record of a learner. */
data class HubLearner(val studentId: String, val classId: String, val name: String, val admissionNo: String, val version: Int)

/** The hub's answer to one directory mutation. */
sealed interface LearnerAck {
    /** [duplicate] = a replay of an earlier mutation: the same learner comes back. */
    data class Acked(val student: HubLearner, val duplicate: Boolean) : LearnerAck
    /** The expected version was stale; [current] is the hub's record. */
    data class Conflict(val current: HubLearner) : LearnerAck
    data class Rejected(val message: String) : LearnerAck
    data class Retry(val message: String) : LearnerAck
}

/** A teacher-added learner the hub refused, in words for the teacher. */
data class LearnerProblem(val name: String, val reason: String)

/**
 * Bookkeeping in `hub_learners`, one row per teacher-added learner ever sent. The row outlives the
 * learner, so a removed one is neither created again nor brought back by a roster refresh.
 *
 *  - The create's body, with the ID it asks for, is stored before it is sent and reused until the
 *    server answers, so a lost reply can't create a second learner.
 *  - `students.csg_student_id` is set only from the server's answer. A learner who already has an ID
 *    keeps it when the server changes ([detach]) and is created there under it; their later marks use it.
 *  - Later edits are sent as `student.update` with the version last seen. On a conflict, what the web
 *    changed wins field by field; the phone's other edits are sent again.
 */
class HubLearnerSync(private val helper: PalmDbHelper) {

    /** [added] learners got an ID; [changed] local records were altered or edits delivered; [deferred]
     *  couldn't be sent this time ([deferredMessage] says why) and wait their own backoff. [halt] is a
     *  failure that concerns the whole server (refused key, or asked to wait): upload nothing more. */
    data class Outcome(
        val added: Int = 0, val changed: Int = 0, val rejected: Int = 0, val deferred: Int = 0,
        val deferredMessage: String? = null, val halt: IOException? = null,
    )

    private class Local(
        val id: Long, val name: String, val admissionNo: String, val classId: String, val csgId: String?,
        val mutationId: String?, val payload: String?, val knownId: String?, val hub: String?, val version: Int,
        val baseName: String?, val baseAdmission: String?, val baseClass: String?,
        val updateId: String?, val updatePayload: String?, val rejected: String?, val nextAttemptAt: Long,
        val failures: Int, val error: String?,
    ) {
        val fingerprint get() = fingerprintOf(name, admissionNo, classId)
    }

    /**
     * Sends every new or edited teacher-added learner of [schoolId] to the hub at [hub]. Blocking.
     * A failure about one request (404, 400, 413, 5xx, unreadable reply, no connection) defers that
     * learner and ends this pass without touching attendance; the next pass starts with another one.
     * Only a refused key or a request to wait is returned as [Outcome.halt]. What was done before
     * either is still reported.
     */
    fun run(transport: SyncTransport, hub: String, schoolId: String, now: Long): Outcome {
        var added = 0; var changed = 0; var rejected = 0
        for (id in candidates(schoolId, null).map { it.id }) {
            var again = true
            var round = 0
            while (again && round++ < 2) { // after a conflict or a stale refusal, what is left goes once more
                again = false
                val l = candidates(schoolId, id).firstOrNull() ?: break
                if (l.rejected == l.fingerprint || l.nextAttemptAt > now) break
                // Held for an ID collision: nothing to ask while the other row still has the ID.
                if (l.csgId == null && l.hub == hub && l.error?.startsWith(ID_IN_USE) == true &&
                    l.knownId != null && holder(helper.writableDatabase, l.knownId, l.id)?.second == false
                ) break
                // not on this server yet, or only another learner is there under the ID: never send an update
                val creating = l.csgId == null || l.hub != hub || l.error?.startsWith(ID_IN_USE) == true
                val mutation =
                    (if (creating) createMutation(transport, l, schoolId, now) else updateMutation(l, hub, now)) ?: break
                val ack = try {
                    transport.sendLearner(mutation)
                } catch (e: IOException) {
                    if (concernsServer(e)) return Outcome(added, changed, rejected, halt = e)
                    defer(l, now)
                    return Outcome(added, changed, rejected, deferred = 1, deferredMessage = e.message ?: "Network error")
                }
                when (ack) {
                    is LearnerAck.Acked ->
                        if (creating) {
                            if (attach(l, ack, mutation, hub, schoolId)) added++ else rejected++
                        } else {
                            applyUpdate(l, ack.student, mutation); changed++
                        }
                    is LearnerAck.Conflict -> { merge(l, ack.current); changed++; again = true }
                    is LearnerAck.Rejected -> {
                        // What was refused is what was sent, which may be older than what the phone holds now.
                        val sent = sentFingerprint(l, mutation)
                        reject(l, ack.message, creating, sent)
                        val now2 = candidates(schoolId, id).firstOrNull()
                        if (now2 != null && now2.fingerprint != sent && round < 2) again = true else rejected++
                    }
                    is LearnerAck.Retry -> defer(l, now)
                }
            }
        }
        return Outcome(added, changed, rejected)
    }

    private fun concernsServer(e: IOException): Boolean = when (e) {
        is SyncBlockedException -> e.status == 401 || e.status == 403 || e.needsNewSettings
        is SyncUnavailableException -> e.status == 429 || e.retryAfterMs > 0
        else -> false
    }

    private fun defer(l: Local, now: Long) {
        val failures = l.failures + 1
        set(l.id, "failures" to failures.toLong(), "next_attempt_at" to now + SyncRepository.backoffMs(failures))
    }

    private fun sentFingerprint(l: Local, mutation: JSONObject): String {
        val fields = mutation.optJSONObject("fields") ?: mutation
        fun value(key: String, otherwise: String?) = if (fields.has(key)) fields.optString(key) else otherwise.orEmpty()
        return fingerprintOf(value("name", l.baseName), value("admission_no", l.baseAdmission), value("class_id", l.baseClass))
    }

    private fun candidates(schoolId: String, onlyId: Long?): List<Local> =
        helper.writableDatabase.rawQuery(
            "SELECT s.id, s.name, s.admission_no, c.csg_class_id, s.csg_student_id, h.mutation_id, h.payload, h.csg_id, h.hub, " +
                "IFNULL(h.version, 0), h.base_name, h.base_admission, h.base_class, h.update_id, h.update_payload, h.rejected, " +
                "IFNULL(h.next_attempt_at, 0), IFNULL(h.failures, 0), h.error FROM students s JOIN classes c ON c.id = s.class_id " +
                "LEFT JOIN hub_learners h ON h.student_id = s.id " +
                "WHERE s.added_by_teacher = 1 AND c.school_id = ? AND c.csg_class_id IS NOT NULL AND IFNULL(s.school_id, c.school_id) = ? " +
                (if (onlyId != null) "AND s.id = ? " else "") + "ORDER BY IFNULL(h.attempted_at, 0), s.id;",
            listOfNotNull(schoolId, schoolId, onlyId?.toString()).toTypedArray()
        ).use { c ->
            val out = ArrayList<Local>()
            fun text(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
            while (c.moveToNext()) {
                out.add(
                    Local(
                        c.getLong(0), c.getString(1), c.getString(2), c.getString(3), text(4), text(5), text(6), text(7), text(8),
                        c.getInt(9), text(10), text(11), text(12), text(13), text(14), text(15), c.getLong(16), c.getInt(17), text(18),
                    )
                )
            }
            out
        }

    /** The stored create while it is unanswered, else a new one. It asks for the learner's existing ID if
     *  they have one, else the one already asked for, else a new one of this phone's. */
    private fun createMutation(transport: SyncTransport, l: Local, schoolId: String, now: Long): JSONObject {
        val stored = if (l.mutationId.isNullOrEmpty()) {
            if (l.mutationId == null && l.csgId == null) takeOverRemoved(l, schoolId) else null
        } else {
            l.payload?.let(::parse)
        }
        if (stored != null) {
            if (!stored.has("student_id")) {
                (l.csgId ?: transport.newLearnerId(l.id))?.let { stored.put("student_id", it) }
            }
            set(l.id, "payload" to stored.toString(), "attempted_at" to now)
            return stored
        }
        val mutationId = UUID.randomUUID().toString()
        val body = JSONObject().put("client_mutation_id", mutationId).put("op", "student.create")
            .put("class_id", l.classId).put("name", l.name).put("admission_no", l.admissionNo)
        (l.csgId ?: transport.newLearnerId(l.id))?.let { body.put("student_id", it) }
        // Committed before the request goes out.
        helper.writableDatabase.execSQL(
            "INSERT OR IGNORE INTO hub_learners (student_id, school_id, mutation_id, payload) VALUES (?, ?, ?, ?);",
            arrayOf<Any>(l.id, schoolId, mutationId, body.toString())
        )
        set(
            l.id, "school_id" to schoolId, "mutation_id" to mutationId, "payload" to body.toString(), "rejected" to null,
            "error" to null, "attempted_at" to now,
        )
        return body
    }

    /**
     * [l] is a learner removed on this phone and added again (same class, admission number and name):
     * their old create is replayed, so a server that already has them answers with the same record
     * instead of refusing the number as taken. Returns that request, or null if there is none.
     */
    private fun takeOverRemoved(l: Local, schoolId: String): JSONObject? {
        fun same(name: String?, admission: String?, klass: String?) =
            admission == l.admissionNo && klass == l.classId && name != null && tidy(name).equals(tidy(l.name), ignoreCase = true)
        val found = helper.writableDatabase.rawQuery(
            "SELECT h.student_id, h.payload, h.base_name, h.base_admission, h.base_class FROM hub_learners h " +
                "WHERE h.school_id = ? AND IFNULL(h.mutation_id, '') <> '' " +
                "AND NOT EXISTS (SELECT 1 FROM students s WHERE s.id = h.student_id);", arrayOf(schoolId)
        ).use { c ->
            fun text(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
            var match: Pair<Long, JSONObject>? = null
            while (match == null && c.moveToNext()) {
                val sent = text(1)?.let(::parse) ?: continue
                val name = text(2); val admission = text(3); val klass = text(4)
                // The create body says who the record is only while nothing has changed it since: once it has
                // been edited (possibly into another child), only what the server last held counts.
                val unchanged = name == null || (admission == sent.optString("admission_no") && klass == sent.optString("class_id") &&
                    tidy(name).equals(tidy(sent.optString("name")), ignoreCase = true))
                val matches = if (unchanged) {
                    same(sent.optString("name"), sent.optString("admission_no"), sent.optString("class_id"))
                } else {
                    same(name, admission, klass)
                }
                // The replay says what the server last held, so its answer can be checked against it.
                if (matches) {
                    if (name != null) sent.put("name", name).put("admission_no", admission).put("class_id", klass)
                    match = c.getLong(0) to sent
                }
            }
            match
        } ?: return null
        helper.writableDatabase.execSQL(
            "UPDATE hub_learners SET student_id = ?, rejected = NULL, error = NULL, update_id = NULL, update_payload = NULL, " +
                "payload = ?, next_attempt_at = NULL, failures = 0 WHERE student_id = ?;",
            arrayOf<Any>(l.id, found.second.toString(), found.first)
        )
        return found.second
    }

    /** A pending or new `student.update`, or null when the hub already has what the phone has. */
    private fun updateMutation(l: Local, hub: String, now: Long): JSONObject? {
        if (l.hub != hub || l.knownId != l.csgId) return null
        l.updateId?.let { _ -> l.updatePayload?.let(::parse)?.let { set(l.id, "attempted_at" to now); return it } }
        val fields = JSONObject()
        if (l.name != l.baseName) fields.put("name", l.name)
        if (l.admissionNo != l.baseAdmission) fields.put("admission_no", l.admissionNo)
        if (l.classId != l.baseClass) fields.put("class_id", l.classId)
        if (fields.length() == 0) {
            // Edited back to what the server has: an old refusal no longer applies.
            if (l.rejected != null) set(l.id, "rejected" to null, "error" to null)
            return null
        }
        val mutationId = UUID.randomUUID().toString()
        val body = JSONObject().put("client_mutation_id", mutationId).put("op", "student.update")
            .put("student_id", l.csgId).put("expected_version", l.version).put("fields", fields)
            // a server that writes whole records needs these even when unchanged
            .put("name", l.name).put("class_id", l.classId)
        set(
            l.id, "update_id" to mutationId, "update_payload" to body.toString(), "rejected" to null, "error" to null,
            "attempted_at" to now,
        )
        return body
    }

    /** Stores the ID the server accepted for a learner and releases their marks. False if the ID can't be
     *  used here. */
    private fun attach(l: Local, ack: LearnerAck.Acked, sent: JSONObject, hub: String, schoolId: String): Boolean {
        val s = ack.student
        // A create never changes a stored record, so an existing one that differs from what was sent is
        // someone else: nothing is taken from it and nothing is sent over it.
        if (ack.duplicate && (tidy(s.name) != tidy(sent.optString("name")) ||
                s.admissionNo.trim() != sent.optString("admission_no").trim())
        ) {
            set(
                l.id, "csg_id" to s.studentId, "hub" to hub, "error" to "$ID_HELD_BY_OTHER ${s.studentId}",
                "rejected" to l.fingerprint, "mutation_id" to "", "payload" to null, "update_id" to null, "update_payload" to null,
            )
            return false
        }
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            if (!freeId(db, s.studentId, l.id)) {
                // The server's record exists, so no other create is ever sent for this learner: the first ID and
                // the create are kept, and replaying it attaches them once nothing else here holds the ID.
                set(l.id, "rejected" to null, "error" to "$ID_IN_USE ${s.studentId}", "csg_id" to s.studentId, "hub" to hub)
                db.setTransactionSuccessful()
                return false
            }
            db.execSQL("UPDATE students SET csg_student_id = ?, school_id = ? WHERE id = ?;", arrayOf<Any>(s.studentId, schoolId, l.id))
            adoptSpelling(db, l.id, sent, s)
            val values = ArrayList<Pair<String, Any?>>()
            values += "csg_id" to s.studentId
            values += "hub" to hub
            values += "rejected" to null
            values += "error" to null
            values += "update_id" to null
            values += "update_payload" to null
            values += "next_attempt_at" to null
            values += "failures" to 0L
            values += "version" to s.version.toLong()
            values += "base_name" to s.name
            values += "base_admission" to s.admissionNo
            values += "base_class" to s.classId
            set(l.id, *values.toTypedArray())
            // Marks held for want of an ID, and still standing, can now be sent.
            db.execSQL(
                "UPDATE sync_queue SET state = 'pending', reason_code = NULL, last_error = NULL, attempt_count = 0, " +
                    "next_attempt_at = 0, ack_backend = NULL, synced_at = NULL, last_attempt_at = NULL, server_attempted = 0 " +
                    "WHERE student_id = ? AND state = 'local_only' AND EXISTS (SELECT 1 FROM attendance a " +
                    "WHERE a.session_id = sync_queue.session_id AND a.student_id = sync_queue.student_id AND a.status = sync_queue.status " +
                    "AND a.method = sync_queue.method AND a.marked_at = sync_queue.captured_at);",
                arrayOf<Any>(l.id)
            )
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    /** Makes sure no other local row holds [csgId]; an untouched roster copy of this learner is removed. */
    private fun freeId(db: SQLiteDatabase, csgId: String, keep: Long): Boolean {
        val (other, untouched) = holder(db, csgId, keep) ?: return true
        if (untouched) db.delete("students", "id = ?", arrayOf(other.toString()))
        return untouched
    }

    /** The other local row holding [csgId], if any, and whether it is an untouched roster copy (no palm,
     *  marks or queue rows) that can safely be removed. */
    private fun holder(db: SQLiteDatabase, csgId: String, keep: Long): Pair<Long, Boolean>? {
        val other = db.rawQuery(
            "SELECT id FROM students WHERE csg_student_id = ? AND id <> ?;", arrayOf(csgId, keep.toString())
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null } ?: return null
        val untouched = db.rawQuery(
            "SELECT 1 FROM students s WHERE s.id = ? AND s.added_by_teacher = 0 AND s.palm_user_id IS NULL " +
                "AND NOT EXISTS (SELECT 1 FROM attendance a WHERE a.student_id = s.id) " +
                "AND NOT EXISTS (SELECT 1 FROM sync_queue q WHERE q.student_id = s.id);", arrayOf(other.toString())
        ).use { it.moveToFirst() }
        return other to untouched
    }

    private fun applyUpdate(l: Local, s: HubLearner, sent: JSONObject) {
        adoptSpelling(helper.writableDatabase, l.id, sent.optJSONObject("fields") ?: JSONObject(), s)
        remember(
            l.id, s, "update_id" to null, "update_payload" to null, "rejected" to null, "error" to null,
            "next_attempt_at" to null, "failures" to 0L,
        )
    }

    /** The hub tidies spacing; take its spelling unless the teacher has edited since sending. */
    private fun adoptSpelling(db: SQLiteDatabase, id: Long, sent: JSONObject, s: HubLearner) {
        if (sent.has("name")) {
            db.execSQL("UPDATE students SET name = ? WHERE id = ? AND name = ?;", arrayOf<Any>(s.name, id, sent.optString("name")))
        }
        if (sent.has("admission_no")) {
            db.execSQL(
                "UPDATE students SET admission_no = ? WHERE id = ? AND admission_no = ?;",
                arrayOf<Any>(s.admissionNo, id, sent.optString("admission_no"))
            )
        }
    }

    /** Fields the web changed since last seen replace the phone's; the phone's other edits remain. */
    private fun merge(l: Local, current: HubLearner) {
        val db = helper.writableDatabase
        if (current.name != l.baseName) db.execSQL("UPDATE students SET name = ? WHERE id = ?;", arrayOf<Any>(current.name, l.id))
        if (current.admissionNo != l.baseAdmission) {
            db.execSQL("UPDATE students SET admission_no = ? WHERE id = ?;", arrayOf<Any>(current.admissionNo, l.id))
        }
        if (current.classId != l.baseClass) {
            db.execSQL(
                "UPDATE students SET class_id = IFNULL((SELECT id FROM classes WHERE csg_class_id = ?), class_id) WHERE id = ?;",
                arrayOf<Any>(current.classId, l.id)
            )
        }
        remember(l.id, current, "update_id" to null, "update_payload" to null)
    }

    private fun remember(id: Long, s: HubLearner, vararg more: Pair<String, Any?>) = set(
        id, "version" to s.version.toLong(), "base_name" to s.name, "base_admission" to s.admissionNo, "base_class" to s.classId, *more
    )

    /** The refused values ([sent]) are not retried until the teacher changes the learner or presses Sync
     *  now. A refused create is forgotten, so the next one is new. */
    private fun reject(l: Local, message: String, creating: Boolean, sent: String) {
        val extra = if (creating) arrayOf<Pair<String, Any?>>("mutation_id" to "") else
            arrayOf<Pair<String, Any?>>("update_id" to null, "update_payload" to null)
        set(l.id, "rejected" to sent, "error" to message.take(200), *extra)
    }

    private fun set(studentId: Long, vararg values: Pair<String, Any?>) {
        val cv = ContentValues()
        for ((key, value) in values) when (value) {
            null -> cv.putNull(key)
            is Long -> cv.put(key, value)
            else -> cv.put(key, value.toString())
        }
        helper.writableDatabase.update("hub_learners", cv, "student_id = ?", arrayOf(studentId.toString()))
    }

    private fun parse(text: String): JSONObject? = try { JSONObject(text) } catch (e: JSONException) { null }

    /** Teacher-added learners the server at [hub] would be sent to create. */
    fun countToSend(hub: String, schoolId: String): Int =
        candidates(schoolId, null).count { it.csgId == null || it.hub != hub }

    /** Manual "Sync now": refused and waiting learners get another go, and their old messages are
     *  dropped. An ID collision stays listed, since marks and roster refreshes rely on it; where the
     *  server holds a different learner under the ID, the create is asked again (it changes nothing
     *  there), so the learner gets through once the server's record has been put right. */
    fun prepareRetry() {
        val db = helper.writableDatabase
        db.execSQL("UPDATE hub_learners SET next_attempt_at = 0, failures = 0")
        db.execSQL("UPDATE hub_learners SET rejected = NULL, error = NULL WHERE IFNULL(error, '') NOT LIKE '$ID_IN_USE%'")
        db.execSQL("UPDATE hub_learners SET rejected = NULL WHERE error LIKE '$ID_HELD_BY_OTHER%'")
    }

    /** Refused learners, until they are changed or retried. */
    fun problems(): List<LearnerProblem> =
        helper.readableDatabase.rawQuery(
            "SELECT s.name, h.error FROM hub_learners h JOIN students s ON s.id = h.student_id WHERE h.error IS NOT NULL ORDER BY s.name;", null
        ).use { c ->
            val out = ArrayList<LearnerProblem>()
            while (c.moveToNext()) out.add(LearnerProblem(c.getString(0), SyncWording.learnerReason(c.getString(1))))
            out
        }

    /** A create for [schoolId] is unanswered: the roster may already hold that learner under an ID the
     *  phone hasn't heard, so applying it now could add them twice. */
    fun awaitingId(db: SQLiteDatabase, schoolId: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM hub_learners h JOIN students s ON s.id = h.student_id " +
                "WHERE h.school_id = ? AND s.csg_student_id IS NULL AND IFNULL(h.mutation_id, '') <> '' " +
                "AND IFNULL(h.error, '') NOT LIKE '$ID_IN_USE%' LIMIT 1;", arrayOf(schoolId)
        ).use { it.moveToFirst() }

    /**
     * Part of switching to a server at [hub] (inside the caller's transaction): learners of [schoolId]
     * whose ID was accepted by another server keep it, and are created on the new one under it. Learners
     * without an ID, and their held marks, are left as they are.
     */
    fun detach(db: SQLiteDatabase, hub: String, schoolId: String) {
        db.execSQL(
            "UPDATE hub_learners SET error = NULL, rejected = NULL, next_attempt_at = NULL " +
                "WHERE error LIKE '$ID_IN_USE%' AND hub <> ? AND school_id = ?;",
            arrayOf<Any>(hub, schoolId)
        )
        val ids = db.rawQuery(
            "SELECT h.student_id FROM hub_learners h JOIN students s ON s.id = h.student_id " +
                "WHERE h.hub IS NOT NULL AND h.hub <> ? AND h.school_id = ? AND s.csg_student_id IS NOT NULL;", arrayOf(hub, schoolId)
        ).use { c -> val l = ArrayList<Long>(); while (c.moveToNext()) l.add(c.getLong(0)); l }
        // With the old server forgotten this runs once, so a create already sent to the new one is replayed
        // as it was.
        for (id in ids) recreate(id)
    }

    /** The learner in local row [studentId] is to be created on the server again, from what the phone holds
     *  now, under the ID they have. Their marks wait until it is accepted. */
    fun recreate(studentId: Long) = set(
        studentId, "hub" to null, "mutation_id" to "" /* "" = a new create is due */, "payload" to null, "rejected" to null,
        "error" to null, "update_id" to null, "update_payload" to null, "next_attempt_at" to null, "failures" to 0L,
    )

    companion object {
        /** Prefix of the stored error when the server's ID for a learner is taken by another local row. */
        const val ID_IN_USE = "ID_IN_USE"
        /** ...and when the server holds a different learner under it. Starts with [ID_IN_USE]. */
        const val ID_HELD_BY_OTHER = "ID_IN_USE_OTHER"

        private fun fingerprintOf(name: String, admissionNo: String, classId: String) =
            listOf(name, admissionNo, classId).joinToString("\u0000")

        private fun tidy(name: String) = name.trim().replace(Regex("\\s+"), " ")
    }
}
