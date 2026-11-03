package com.connected.palm.data

/** [hasPin] is derived from `pin_hash IS NOT NULL`; the hash/salt themselves never leave
 *  ClassRepository.pinCredentials(). */
data class Teacher(val id: Long, val name: String, val palmUserId: String?, val hasPin: Boolean)

/** [schoolId]/[csgClassId] are the CSG-shaped identifiers (e.g. SCH01 / SCH01-F1A); null for legacy demo classes. */
data class SchoolClass(
    val id: Long,
    val name: String,
    val teacherId: Long,
    val schoolId: String? = null,
    val csgClassId: String? = null,
)

/** A school from the imported roster. */
data class School(val schoolId: String, val name: String, val type: String)

data class Student(
    val id: Long,
    val name: String,
    val admissionNo: String,
    val desk: String,
    val classId: Long,
    val palmUserId: String?,
    /** True for learners a teacher added in-app (the only ones that may be edited/removed). */
    val addedByTeacher: Boolean = false,
    /** The real key towards CSG (e.g. SCH01-0001); null for teacher-added learners. */
    val csgStudentId: String? = null,
    val schoolId: String? = null,
    val gender: String? = null,
    /** True when [name] was generated for the demo (the source data holds no names). */
    val nameSimulated: Boolean = false,
)

enum class AttendanceStatus { Present, Absent }
/** How a mark was captured. Stored by name in attendance.method / sync_queue.method (TEXT, no CHECK),
 *  so adding [Qr] needs no migration. Implements: FR-03 (QR = capture_method QR, no biometric data). */
enum class MarkMethod { Palm, Manual, Qr }

data class AttendanceMark(val status: AttendanceStatus, val method: MarkMethod, val markedAt: Long)

/** One attendance session: a class on a date, started explicitly by a teacher. */
data class AttendanceSession(
    val id: Long,
    val classId: Long,
    val sessionDate: String,
    val startedAt: Long,
    val endedAt: Long?,
    val startedBy: Long,
    /** Optional lesson name ("Lesson 2"); several sessions can share one class and day. */
    val title: String? = null,
) {
    val isOpen: Boolean get() = endedAt == null
}

/** A session plus its tallies, for the History list. */
data class SessionSummary(val session: AttendanceSession, val present: Int, val absent: Int)

/** One learner's line in a session's detail view. [mark] is null if never marked. */
data class SessionRosterRow(val student: Student, val mark: AttendanceMark?)

/** Result of the guarded attendance write. */
sealed interface MarkOutcome {
    data object Written : MarkOutcome
    /** The student already had a mark that must not change; [existing] is the stored one. */
    data class AlreadyMarked(val existing: AttendanceMark) : MarkOutcome
    data object NotAllowed : MarkOutcome
}
