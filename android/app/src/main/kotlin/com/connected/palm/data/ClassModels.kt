package com.connected.palm.data

/** [hasPin] is derived from `pin_hash IS NOT NULL`; the hash/salt themselves never leave
 *  ClassRepository.pinCredentials(). */
data class Teacher(val id: Long, val name: String, val palmUserId: String?, val hasPin: Boolean)

data class SchoolClass(val id: Long, val name: String, val teacherId: Long)

data class Student(
    val id: Long,
    val name: String,
    val admissionNo: String,
    val desk: String,
    val classId: Long,
    val palmUserId: String?,
    /** True for learners a teacher added in-app (the only ones that may be edited/removed). */
    val addedByTeacher: Boolean = false,
)

enum class AttendanceStatus { Present, Absent }
enum class MarkMethod { Palm, Manual }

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
