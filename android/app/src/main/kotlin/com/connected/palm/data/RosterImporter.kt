package com.connected.palm.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.json.JSONObject

// Implements: CSG getClassRoster consumption (school_id-scoped roster -> local cached copy; Architecture.md
// "resolve against the cached assigned roster"). No FR number: roster ownership stays with CSG.
// The app stays a bounded edge adapter: it holds a LOCAL COPY of the roster so a scan can resolve to a
// student_id offline; ownership of the roster stays with CSG. No biometric data is involved here.

/** [admissionNo] and [nameSimulated] are only given by a real sync server; null = not stated (the
 *  bundled asset), so the import falls back to its own defaults. */
data class RosterStudent(
    val csgStudentId: String,
    val gender: String?,
    val name: String,
    val admissionNo: String? = null,
    val nameSimulated: Boolean? = null,
    val version: Int? = null,
)

data class RosterClass(
    val csgClassId: String,
    val name: String,
    val form: Int,
    val stream: String,
    val students: List<RosterStudent>,
)

data class RosterSchool(val schoolId: String, val name: String, val type: String, val classes: List<RosterClass>)

/**
 * The bundled roster asset (`assets/rosters.json`, produced by tools/gen_rosters.py from the five
 * synthetic school workbooks). Learner NAMES in it are generated for the demo -- [nameSimulated] is
 * true -- the source data holds only student_id, gender and form.
 */
class RosterAsset(val nameSimulated: Boolean, val schools: List<RosterSchool>, val fingerprint: String = "") {
    companion object {
        fun load(context: Context): RosterAsset {
            val bytes = context.applicationContext.assets.open("rosters.json").use { it.readBytes() }
            val text = String(bytes, Charsets.UTF_8)
            val root = JSONObject(text)
            val schools = root.getJSONArray("schools")
            return RosterAsset(
                root.optBoolean("name_simulated", true),
                (0 until schools.length()).map { i ->
                    val s = schools.getJSONObject(i)
                    val cs = s.getJSONArray("classes")
                    RosterSchool(
                        s.getString("school_id"), s.getString("name"), s.optString("type", ""),
                        (0 until cs.length()).map { j ->
                            val c = cs.getJSONObject(j)
                            val rows = c.getJSONArray("students")
                            RosterClass(
                                c.getString("class_id"), c.getString("name"), c.getInt("form"), c.getString("stream"),
                                (0 until rows.length()).map { k ->
                                    val r = rows.getJSONArray(k)
                                    RosterStudent(r.getString(0), r.getString(1), r.getString(2))
                                },
                            )
                        },
                    )
                },
                // SHA-256 of the exact asset bytes: any change to the roster re-imports it.
                java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) },
            )
        }
    }
}

data class ImportResult(val schools: Int, val classes: Int, val studentsAdded: Int, val studentsUpdated: Int)

/**
 * Upserts a roster into the existing `schools` / `classes` / `students` tables, keyed by the CSG ids
 * (`csg_class_id`, `csg_student_id`) so it is idempotent: re-running it (first run, or "Refresh
 * roster") adds new learners, fixes changed names/streams, and NEVER touches `palm_user_id`
 * (enrolled palms stay linked), attendance, or teacher-added learners. Learners no longer on the
 * roster are left in place (no destructive delete from a refresh).
 */
class RosterImporter(context: Context, private val assetProvider: () -> RosterAsset = { RosterAsset.load(context) }) {
    private val helper = PalmDbHelper.get(context)

    /**
     * Imports the bundled asset when it has not been imported yet, or has changed since (its
     * fingerprint is kept in app_meta) -- that is how a device that imported an older layout (A/B
     * streams) is migrated. Returns null when already up to date.
     */
    fun importIfChanged(): ImportResult? {
        val asset = assetProvider()
        val db = helper.writableDatabase
        val last = db.rawQuery("SELECT value FROM app_meta WHERE key = 'roster_fingerprint';", null)
            .use { c -> if (c.moveToFirst()) c.getString(0) else null }
        if (last == asset.fingerprint) return null
        val result = importAll(asset)
        db.execSQL("INSERT OR REPLACE INTO app_meta (key, value) VALUES ('roster_fingerprint', ?);", arrayOf<Any>(asset.fingerprint))
        return result
    }

    /** Imports every school in the bundled asset. Demo teachers must already exist (see DemoSeeder). */
    fun importAll(asset: RosterAsset = assetProvider()): ImportResult {
        val db = helper.writableDatabase
        var classes = 0; var added = 0; var updated = 0
        db.beginTransaction()
        try {
            val teacherIds = db.rawQuery("SELECT id FROM teachers ORDER BY id;", null).use { c ->
                val ids = ArrayList<Long>(); while (c.moveToNext()) ids.add(c.getLong(0)); ids
            }
            check(teacherIds.isNotEmpty()) { "Seed demo teachers before importing rosters" }
            for (school in asset.schools) {
                upsertSchool(db, school.schoolId, school.name, school.type)
                school.classes.forEachIndexed { index, rc ->
                    // Demo only: classes are dealt round-robin to the demo teachers, so each teacher
                    // gets a couple of classes of every school.
                    val r = applyClass(db, school.schoolId, rc, teacherIds[index % teacherIds.size], asset.nameSimulated)
                    classes++; added += r.first; updated += r.second
                }
                retireStaleClasses(db, school.schoolId, school.classes.map { it.csgClassId })
            }
            // Learners that gained a csg_student_id: their never-sent local_only marks become sendable.
            PalmDbHelper.promoteLocalOnly(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return ImportResult(asset.schools.size, classes, added, updated)
    }

    /** Applies one class roster as returned by a transport's getClassRoster (roster refresh). */
    fun applyClassRoster(schoolId: String, rc: RosterClass, nameSimulated: Boolean, hub: String? = null): ImportResult {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val teacherId = db.rawQuery("SELECT teacher_id FROM classes WHERE csg_class_id = ?;", arrayOf(rc.csgClassId))
                .use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                ?: db.rawQuery("SELECT id FROM teachers ORDER BY id LIMIT 1;", null).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                ?: error("No teacher to own class ${rc.csgClassId}")
            val r = applyClass(db, schoolId, rc, teacherId, nameSimulated, hub)
            PalmDbHelper.promoteLocalOnly(db)
            db.setTransactionSuccessful()
            return ImportResult(0, 1, r.first, r.second)
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Retires classes of [schoolId] that are no longer in the roster (e.g. the earlier A/B-stream
     * layout "SCH01-F1A"). By now their learners have been re-pointed to the new class by
     * csg_student_id (palm links and attendance rows untouched). A retired class with no sessions is
     * deleted; one that holds attendance history is only HIDDEN (school_id cleared, like the legacy
     * demo classes), keeping its sessions/attendance and its csg_class_id for queued rows.
     * Learners still pointing at it (teacher-added ones) keep it as their class, so it is kept visible.
     *
     * A retired class with an OPEN session: the session is closed first (ended_at = now). Its
     * learners were just re-pointed to the new class, so nothing is left to mark Absent, and a lesson
     * can't stay open on a class that is going away. Marks already taken in it are kept.
     */
    private fun retireStaleClasses(db: SQLiteDatabase, schoolId: String, keep: List<String>) {
        val stale = db.rawQuery(
            "SELECT id, csg_class_id FROM classes WHERE school_id = ? AND csg_class_id IS NOT NULL;", arrayOf(schoolId)
        ).use { c ->
            val l = ArrayList<Long>()
            while (c.moveToNext()) if (c.getString(1) !in keep) l.add(c.getLong(0))
            l
        }
        for (id in stale) {
            val hasStudents = db.rawQuery("SELECT 1 FROM students WHERE class_id = ? LIMIT 1;", arrayOf(id.toString())).use { it.moveToFirst() }
            if (hasStudents) continue
            db.execSQL(
                "UPDATE attendance_sessions SET ended_at = ? WHERE class_id = ? AND ended_at IS NULL;",
                arrayOf<Any>(System.currentTimeMillis(), id)
            )
            val hasHistory = db.rawQuery("SELECT 1 FROM attendance_sessions WHERE class_id = ? LIMIT 1;", arrayOf(id.toString())).use { it.moveToFirst() }
            if (hasHistory) db.execSQL("UPDATE classes SET school_id = NULL WHERE id = ?;", arrayOf<Any>(id))
            else db.execSQL("DELETE FROM classes WHERE id = ?;", arrayOf<Any>(id))
        }
    }

    private fun upsertSchool(db: SQLiteDatabase, id: String, name: String, type: String) {
        db.execSQL("INSERT OR REPLACE INTO schools (school_id, name, type) VALUES (?, ?, ?);", arrayOf<Any>(id, name, type))
    }

    /** Returns (added, updated) learner counts. The class keeps its existing teacher on update. */
    private fun applyClass(
        db: SQLiteDatabase, schoolId: String, rc: RosterClass, teacherId: Long, nameSimulated: Boolean, hub: String? = null,
    ): Pair<Int, Int> {
        val existingClass = db.rawQuery("SELECT id FROM classes WHERE csg_class_id = ?;", arrayOf(rc.csgClassId))
            .use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        val classId = if (existingClass != null) {
            db.execSQL("UPDATE classes SET name = ?, school_id = ? WHERE id = ?;", arrayOf<Any>(rc.name, schoolId, existingClass))
            existingClass
        } else {
            db.insertOrThrow("classes", null, ContentValues().apply {
                put("name", rc.name); put("teacher_id", teacherId); put("school_id", schoolId); put("csg_class_id", rc.csgClassId)
            })
        }
        var added = 0; var updated = 0
        for (st in rc.students) {
            // A teacher's own edit that hasn't reached the server yet is not overwritten by its old copy.
            if (hasUnsentEdit(db, st.csgStudentId)) continue
            // The server gave this ID to a teacher-added learner while another row here holds it (ID_IN_USE):
            // its record is about that learner, so it must not overwrite (or add) anyone.
            if (heldForCollision(db, hub, st.csgStudentId)) continue
            val row = db.rawQuery(
                "SELECT id, name, class_id, gender, name_simulated FROM students WHERE csg_student_id = ?;", arrayOf(st.csgStudentId)
            ).use { c -> if (c.moveToFirst()) arrayOf(c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getInt(4)) else null }
            // Version 1 = never changed on the server since it was first stored (e.g. only seeded), so it
            // can't be newer than a learner already here, who may have been renamed or moved since.
            if (row != null && st.version == 1) continue
            val sim = if (st.nameSimulated ?: nameSimulated) 1 else 0
            // A server that leaves gender blank must not wipe the one already stored.
            val gender = st.gender ?: row?.get(3) as String?
            if (row == null) {
                if (removedHere(db, hub, rc.csgClassId, st)) continue // removed on this phone: stays removed
                db.insertOrThrow("students", null, ContentValues().apply {
                    put("name", st.name)
                    // Admission no. shown to teachers = the numeric tail of the CSG id (unique within a school).
                    put("admission_no", st.admissionNo ?: st.csgStudentId.substringAfterLast('-'))
                    put("desk", "")
                    put("class_id", classId); put("school_id", schoolId); put("csg_student_id", st.csgStudentId)
                    put("gender", gender); put("name_simulated", sim)
                })
                added++
            } else if (row[1] != st.name || row[2] != classId || row[3] != gender || row[4] != sim) {
                db.execSQL(
                    "UPDATE students SET name = ?, class_id = ?, gender = ?, name_simulated = ?, school_id = ? WHERE id = ?;",
                    arrayOf<Any?>(st.name, classId, gender, sim, schoolId, row[0] as Long)
                )
                updated++
            }
            // For a teacher-added learner, take the rest of the server's copy and remember it as such. The
            // version only moves forward together with every field it stands for.
            val tracked = db.rawQuery(
                "SELECT s.id, s.admission_no FROM hub_learners h JOIN students s ON s.id = h.student_id " +
                    "WHERE h.csg_id = ? AND s.csg_student_id = ?;", arrayOf(st.csgStudentId, st.csgStudentId)
            ).use { c -> if (c.moveToFirst()) c.getLong(0) to c.getString(1) else null }
            val admission = st.admissionNo
            if (tracked != null && admission != null) {
                if (tracked.second != admission) {
                    db.execSQL("UPDATE students SET admission_no = ? WHERE id = ?;", arrayOf<Any>(admission, tracked.first))
                    if (row != null && row[1] == st.name && row[2] == classId && row[3] == gender && row[4] == sim) updated++
                }
                db.execSQL(
                    "UPDATE hub_learners SET base_name = ?, base_admission = ?, base_class = ?, version = IFNULL(?, version) " +
                        "WHERE student_id = ?;", arrayOf<Any?>(st.name, admission, rc.csgClassId, st.version, tracked.first)
                )
            }
        }
        return added to updated
    }

    private fun heldForCollision(db: SQLiteDatabase, hub: String?, csgId: String): Boolean =
        hub != null && db.rawQuery(
            "SELECT 1 FROM hub_learners WHERE csg_id = ? AND hub = ? AND error LIKE '${HubLearnerSync.ID_IN_USE}%' " +
                // A teacher-added learner this server hasn't accepted yet: its record under their ID may be
                // someone else's, which the create will find out.
                "UNION ALL SELECT 1 FROM students s LEFT JOIN hub_learners h ON h.student_id = s.id " +
                "WHERE s.csg_student_id = ? AND s.added_by_teacher = 1 AND IFNULL(h.hub, '') <> ?;", arrayOf(csgId, hub, csgId, hub)
        ).use { it.moveToFirst() }

    private fun hasUnsentEdit(db: SQLiteDatabase, csgId: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM students s JOIN hub_learners h ON h.student_id = s.id " +
                "WHERE s.csg_student_id = ? AND (s.name <> h.base_name OR s.admission_no <> h.base_admission);", arrayOf(csgId)
        ).use { it.moveToFirst() }

    /** The server's [st] is a learner a teacher added on this phone and has since removed. Removal isn't
     *  propagated, so without this a refresh would bring them back. */
    private fun removedHere(db: SQLiteDatabase, hub: String?, csgClassId: String, st: RosterStudent): Boolean =
        db.rawQuery(
            // Only learners the server has, or may have: a refused create left nothing there.
            "SELECT h.csg_id, h.hub, h.base_name, h.payload, IFNULL(h.mutation_id, '') FROM hub_learners h " +
                "WHERE (h.csg_id IS NOT NULL OR IFNULL(h.mutation_id, '') <> '') " +
                // the record under such an ID is another learner's
                "AND IFNULL(h.error, '') NOT LIKE '${HubLearnerSync.ID_HELD_BY_OTHER}%' " +
                "AND NOT EXISTS (SELECT 1 FROM students s WHERE s.id = h.student_id);", null
        ).use { c ->
            var found = false
            while (!found && c.moveToNext()) {
                val sent = if (c.isNull(3)) null else runCatching { JSONObject(c.getString(3)) }.getOrNull()
                // IDs repeat between servers, so on another address the name has to match too.
                val byId = !c.isNull(0) && c.getString(0) == st.csgStudentId &&
                    ((!c.isNull(1) && c.getString(1) == hub) || (!c.isNull(2) && c.getString(2) == st.name))
                // Removed while the server's answer was still unknown: match what was sent.
                val unanswered = c.getString(4).isNotEmpty() && (c.isNull(0) || c.isNull(1) || c.getString(1) != hub)
                found = byId || (unanswered && sent != null && sent.optString("class_id") == csgClassId &&
                    sent.optString("admission_no") == st.admissionNo &&
                    sent.optString("name").trim().replace(Regex("\\s+"), " ") == st.name)
            }
            found
        }
}
