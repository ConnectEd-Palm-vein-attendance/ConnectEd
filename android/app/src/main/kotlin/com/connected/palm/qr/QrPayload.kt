package com.connected.palm.qr

import com.connected.palm.data.Student

// Implements: FR-03 (QR identification fallback). The QR carries ONLY a system-generated student
// identifier -- never a name, never biometric data -- and is resolved against the cached assigned
// roster on the phone (Consent-Gate-and-Governance.md).

/** What a scanned QR resolves to, before it is matched against the active class roster. */
sealed interface QrPayload {
    /** `CSG:<csg_student_id>` -- a learner on the imported CSG roster (e.g. CSG:SCH01-0010). */
    data class Csg(val csgStudentId: String) : QrPayload

    /** `LOC:<install token>:<local id>` -- a teacher-added learner. The
     *  token is a random per-install value (ClassRepository.installToken), the number is this
     *  phone's own students.id. A card only resolves on the phone whose token it carries; a guessed
     *  `LOC:<id>` or a card from another phone is "not a card from this phone". Marks for such a
     *  learner are held as local_only until the cloud service has accepted them under an ID (HubLearnerSync). */
    data class Local(val installToken: String, val localId: Long) : QrPayload

    companion object {
        private val CSG = Regex("^CSG:([A-Za-z0-9][A-Za-z0-9-]{0,31})$")
        private val LOC = Regex("^LOC:([0-9a-f]{16}):([0-9]{1,15})$")

        /** Strict: exactly one of the two forms, nothing before/after (not even whitespace). */
        fun parse(raw: String): QrPayload? {
            CSG.matchEntire(raw)?.let { return Csg(it.groupValues[1]) }
            LOC.matchEntire(raw)?.let { m -> m.groupValues[2].toLongOrNull()?.let { return Local(m.groupValues[1], it) } }
            return null
        }

        /** The text to encode for [student]; null only if the stored CSG id isn't encodable. */
        fun encode(student: Student, installToken: String): String? {
            // A teacher-added learner keeps the phone's own card even once the server has given them an ID:
            // old cards stay valid, and a card never carries an ID that a change of server would alter.
            val csg = student.csgStudentId.takeUnless { student.addedByTeacher }
            return (if (csg != null) "CSG:$csg" else "LOC:$installToken:${student.id}").takeIf { parse(it) != null }
        }
    }
}
