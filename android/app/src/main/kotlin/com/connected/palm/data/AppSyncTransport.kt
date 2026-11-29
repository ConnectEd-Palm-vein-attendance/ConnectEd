package com.connected.palm.data

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.Instant

// Implements: FR-05 (automatic sync against a backend), FR-06 (idempotent re-send by clientMutationId),
// IR-RESTful-Sync-API (HTTPS, batched upload, per-record acknowledgement; here as GraphQL). Wire
// contract: infra/appsync/template.yaml. Attendance (CSG markAttendance, several per request), roster
// reads, and creating or editing teacher-added learners (name, class, admission number). No biometric
// data, PIN or teacher data is ever sent, and no mark for a learner without an ID.

/** [installToken] (ClassRepository.installToken) makes this phone's learner IDs unlike any other's. */
class AppSyncTransport(
    private val url: String,
    apiKey: String,
    private val schoolId: String,
    private val installToken: String,
) : SyncTransport {
    private val client = AppSyncClient(url, apiKey)

    override val isConfigured = true
    override val description = "Cloud service $url"
    override val backendId = "$url#$schoolId"
    override val schoolScope: String = schoolId

    /** One request per [MAX_BATCH] marks, each mark its own aliased `markAttendance` field. */
    override fun send(batch: List<SyncItem>): List<SyncAck> = batch.chunked(MAX_BATCH).flatMap(::sendChunk)

    private fun sendChunk(batch: List<SyncItem>): List<SyncAck> {
        val acks = ArrayList<SyncAck>(batch.size)
        val sent = ArrayList<SyncItem>(batch.size)
        val variables = JSONObject()
        for (item in batch) {
            val student = item.csgStudentId
            val school = item.schoolId
            val klass = item.csgClassId
            when {
                // Local-only learners never leave the phone (they are not normally even claimed).
                student == null -> acks.add(SyncAck.Rejected(item.mutationId, "Learner has no CSG student_id (local-only learner), so nothing can be sent"))
                school == null || klass == null -> acks.add(SyncAck.Rejected(item.mutationId, "Class or school has no CSG id, so classId/schoolId can't be filled in"))
                // This phone is set up for one school: hold the row rather than send it for another.
                school != schoolId -> acks.add(SyncAck.Retry(item.mutationId, "Waiting for the phone to be set up for school $school", countsAttempt = false))
                else -> {
                    variables.put(
                        "m${sent.size}",
                        JSONObject()
                            .put("clientMutationId", item.mutationId)
                            .put("schoolId", school)
                            .put("studentId", student)
                            .put("classId", klass)
                            .put("date", item.sessionDate)
                            .put("status", item.status.name.uppercase(java.util.Locale.US))
                            .put("captureMethod", item.method.toCsgCaptureMethod().name)
                            .put("capturedAt", Instant.ofEpochMilli(item.capturedAt).toString())
                            .put("captureDeviceId", "phone-${installToken.take(8)}")
                            .put("syncAttemptCount", item.attemptCount.coerceIn(0, MAX_WIRE_ATTEMPTS)),
                    )
                    sent.add(item)
                }
            }
        }
        if (sent.isEmpty()) return acks

        val declarations = sent.indices.joinToString(", ") { "\$m$it: AttendanceInput!" }
        val fields = sent.indices.joinToString(" ") { "m$it: markAttendance(input: \$m$it) { clientMutationId duplicate superseded }" }
        val reply = client.request("mutation MarkAttendance($declarations) { $fields }", variables)
        sent.forEachIndexed { i, item ->
            val errors = reply.errorsFor("m$i")
            val result = reply.data?.optJSONObject("m$i")
            val refused = errors.firstOrNull { it.type == VALIDATION_ERROR }
            val noLearner = errors.any { it.type == UNKNOWN_STUDENT }
            acks.add(
                when {
                    refused != null -> SyncAck.Rejected(item.mutationId, refused.message)
                    // Nothing was stored. This phone can create its own learners, so their mark waits for that.
                    noLearner && item.addedHere -> SyncAck.Retry(
                        item.mutationId, "Waiting for this learner to be added to the school list", countsAttempt = false,
                        learnerMissing = true,
                    )
                    noLearner -> SyncAck.Rejected(item.mutationId, SyncWording.UNKNOWN_LEARNER)
                    errors.any { it.type == UNKNOWN_CLASS } -> SyncAck.Rejected(item.mutationId, SyncWording.UNKNOWN_CLASS)
                    // An error on this field means it is not known to be stored, whatever else came back.
                    errors.isNotEmpty() -> SyncAck.Retry(
                        item.mutationId, "The cloud service couldn't store the record: ${errors[0].message}", countsAttempt = false,
                    )
                    // `superseded` is also success: the cloud holds a newer mark for that learner-day.
                    result?.optString("clientMutationId") == item.mutationId ->
                        SyncAck.Acked(item.mutationId, duplicate = result.optBoolean("duplicate"))
                    else -> SyncAck.Retry(item.mutationId, "No acknowledgement from the cloud service", countsAttempt = false)
                }
            )
        }
        return acks
    }

    override val supportsLearners = true

    /** The phone chooses the ID of a learner it adds, the same one however often the create is sent. */
    override fun newLearnerId(localId: Long): String = "$schoolId-N$installToken-$localId"

    /** `upsertStudent`. A create never changes a learner already stored under that ID (`ifAbsent`):
     *  it answers with the stored record, so a replay after a lost reply is harmless. */
    override fun sendLearner(mutation: JSONObject): LearnerAck {
        try {
            val create = mutation.getString("op") == "student.create"
            val id = mutation.getString("student_id")
            if (!id.startsWith("$schoolId-")) return LearnerAck.Rejected("The learner's ID belongs to another school")
            val input = JSONObject()
                .put("schoolId", schoolId).put("studentId", id)
                .put("name", mutation.getString("name")).put("classId", mutation.getString("class_id"))
            if (create) {
                input.put("admissionNo", mutation.getString("admission_no")).put("nameSimulated", false).put("ifAbsent", true)
            } else {
                val fields = mutation.getJSONObject("fields")
                if (fields.has("admission_no")) input.put("admissionNo", fields.getString("admission_no"))
            }
            val reply = client.request(UPSERT_STUDENT, JSONObject().put("input", input))
            val errors = reply.errorsFor("upsertStudent")
            errors.firstOrNull { it.type == VALIDATION_ERROR }?.let { return LearnerAck.Rejected(it.message) }
            if (errors.isNotEmpty()) return LearnerAck.Retry(errors[0].message)
            val stored = reply.data?.optJSONObject("upsertStudent")
            if (stored?.optString("studentId") != id) throw SyncUnavailableException("The cloud service didn't confirm the learner")
            val record = HubLearner(
                id, stored.getString("classId"), stored.getString("name"),
                stored.text("admissionNo") ?: id.substringAfterLast('-'), stored.getInt("version"),
            )
            return LearnerAck.Acked(record, duplicate = stored.optBoolean("existed"))
        } catch (e: JSONException) {
            throw SyncUnavailableException("The learner couldn't be sent or the reply was unreadable")
        }
    }

    override fun getClassRoster(schoolId: String, csgClassId: String): RosterClass =
        getClassRosters(schoolId, listOf(csgClassId)).firstOrNull()
            ?: throw SyncClassUnknownException("The cloud service doesn't have class $csgClassId")

    /** `listClasses` + `listStudents`, read once for all the classes asked for. Classes the service
     *  doesn't have are left out; withdrawn learners are too, so a refresh neither adds nor changes them. */
    override fun getClassRosters(schoolId: String, csgClassIds: List<String>): List<RosterClass> {
        try {
            val classes = listAll("listClasses", "schoolId classId name form stream", schoolId).associateBy { it.getString("classId") }
            val byClass = HashMap<String, MutableList<RosterStudent>>()
            for (s in listAll("listStudents", "schoolId studentId classId name gender admissionNo status nameSimulated version", schoolId)) {
                if (s.text("status") == "WITHDRAWN") continue
                val id = s.text("studentId")?.takeIf { it.startsWith("$schoolId-") } ?: continue
                val name = s.text("name")?.takeIf { it.isNotBlank() } ?: continue
                byClass.getOrPut(s.getString("classId")) { ArrayList() }.add(
                    RosterStudent(
                        csgStudentId = id,
                        gender = s.text("gender")?.takeIf { it == "F" || it == "M" },
                        name = name,
                        admissionNo = s.text("admissionNo")?.takeIf { it.isNotBlank() },
                        nameSimulated = if (s.isNull("nameSimulated")) null else s.optBoolean("nameSimulated"),
                        version = if (s.isNull("version")) null else s.optInt("version"),
                    )
                )
            }
            return csgClassIds.mapNotNull { id ->
                val c = classes[id] ?: return@mapNotNull null
                val name = c.text("name")?.takeIf { it.isNotBlank() }
                    ?: throw SyncUnavailableException("The cloud service sent a class without a name")
                RosterClass(id, name, c.optInt("form", 0), c.text("stream").orEmpty(), byClass[id].orEmpty())
            }
        } catch (e: JSONException) {
            throw SyncUnavailableException("The cloud service sent an unreadable roster")
        }
    }

    /**
     * Checks the address and key with a real query before they are saved: the service must hold classes
     * for this phone's school. Returns how many. Blocking (network).
     */
    @Throws(IOException::class)
    fun verify(): Int {
        val found = try {
            listAll("listClasses", "schoolId classId", schoolId).size
        } catch (e: JSONException) {
            throw SyncUnavailableException("The cloud service sent an unreadable reply")
        }
        if (found == 0) {
            throw SyncUnavailableException("The cloud service has no classes for school $schoolId. Check the school, or load the school lists first.")
        }
        return found
    }

    private fun listAll(query: String, selection: String, schoolId: String): List<JSONObject> {
        val text = "query List(\$schoolId: ID!, \$nextToken: String) " +
            "{ $query(schoolId: \$schoolId, limit: $PAGE, nextToken: \$nextToken) { items { $selection } nextToken } }"
        val out = ArrayList<JSONObject>()
        var token: String? = null
        for (page in 1..MAX_PAGES) {
            val reply = client.request(text, JSONObject().put("schoolId", schoolId).put("nextToken", token ?: JSONObject.NULL))
            reply.errorsFor(query).firstOrNull()?.let { throw SyncUnavailableException("The cloud service reported an error: ${it.message}") }
            val result = reply.data?.optJSONObject(query) ?: throw SyncUnavailableException("The cloud service sent no list")
            val items = result.getJSONArray("items")
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                if (item.optString("schoolId") != schoolId) throw SyncUnavailableException("The cloud service answered for another school")
                out.add(item)
            }
            token = result.text("nextToken") ?: return out
        }
        throw SyncUnavailableException("The cloud service's list is too long")
    }

    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key)

    private companion object {
        /** Marks in one request; above SyncRepository.BATCH_SIZE, so a claimed batch is one request. */
        const val MAX_BATCH = 25
        const val MAX_WIRE_ATTEMPTS = 1000
        const val PAGE = 500
        const val MAX_PAGES = 100
        /** `util.error` type of the resolvers: sending the same record again is pointless. */
        const val VALIDATION_ERROR = "ValidationError"
        /** `markAttendance`: the school has no such learner or class, and nothing was stored. */
        const val UNKNOWN_STUDENT = "UnknownStudent"
        const val UNKNOWN_CLASS = "UnknownClass"
        const val UPSERT_STUDENT = "mutation UpsertStudent(\$input: StudentInput!) " +
            "{ upsertStudent(input: \$input) { schoolId studentId name classId admissionNo version existed } }"
    }
}
