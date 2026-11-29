package com.connected.palm.data

// Plain wording for the teacher-facing Sync & Stats screen: no service names, codes or addresses
// (those are on the Setup screen). Pure functions of the sync results.

object SyncWording {

    /** One line for the attendance upload of a "Sync now" press. [waiting] = marks still to send;
     *  [refused] = the server's earlier refusal still stands; [broken] = set up but unusable. */
    fun attendance(
        result: SyncRunResult, practice: Boolean, online: Boolean, waiting: Int, refused: Boolean = false, broken: Boolean = false,
    ): String {
        if (broken) return "Attendance: $NEEDS_SETUP"
        if (result is SyncRunResult.NotConfigured) return "Attendance: sync isn't set up on this phone."
        if (practice) return when (result) {
            is SyncRunResult.Completed ->
                "Practice only: ${marks(result.synced)} processed on this phone. Nothing was really sent."
            else -> "Practice only: nothing was really sent. ${marks(waiting)} waiting."
        }
        return when (result) {
            is SyncRunResult.Completed -> buildString {
                append("Attendance: ${marks(result.synced)} uploaded.")
                append(newLearners(result.learnersAdded))
                if (result.learnersDeferred > 0) append(" A learner couldn't be uploaded yet; it will be tried again.")
                val refusedLearners = result.learnersRejected
                if (refusedLearners > 0) {
                    append(" $refusedLearners learner${if (refusedLearners == 1) "" else "s"} couldn't be added or changed (listed below).")
                }
                if (result.failed > 0) append(" ${marks(result.failed)} not accepted (listed below).")
                if (result.retrying > 0) append(" ${marks(result.retrying)} will be tried again.")
            }
            // Nothing to send says nothing about the server, so an earlier refusal is still the news.
            SyncRunResult.NothingDue -> when {
                refused -> "Attendance: $REFUSED"
                waiting == 0 -> "Attendance: nothing waiting to upload."
                else -> "Attendance: ${marks(waiting)} still waiting."
            }
            is SyncRunResult.Offline ->
                "Attendance: " + notSent(online, result.busy) + " ${marks(waiting)} waiting." + newLearners(result.learnersAdded)
            is SyncRunResult.Blocked -> "Attendance: $REFUSED" + newLearners(result.learnersAdded)
            SyncRunResult.LocalFailure -> "Attendance: couldn't read the records on this phone. Nothing was lost."
            is SyncRunResult.NotConfigured -> "" // handled above
        }
    }

    private fun newLearners(added: Int): String =
        if (added == 0) "" else " $added new learner${if (added == 1) "" else "s"} added to the school list."

    /** The stored reasons of marks refused because the school's list lacks the learner or class. */
    const val UNKNOWN_LEARNER = "The school's online list doesn't have this learner"
    const val UNKNOWN_CLASS = "The school's online list doesn't have this class"

    /** Why a mark is in the "not accepted" list. */
    fun markReason(message: String?): String = when (message) {
        UNKNOWN_LEARNER, UNKNOWN_CLASS ->
            "Not uploaded: ${message.replaceFirstChar { it.lowercase() }}. The mark is kept on this phone. " +
                "Ask your administrator to add it, then tap Retry."
        else -> "Not accepted. Tap Retry; if it happens again, tell your administrator."
    }

    /** Why a teacher-added learner was refused. */
    fun learnerReason(message: String): String = when {
        message.startsWith(HubLearnerSync.ID_HELD_BY_OTHER) ->
            "the school's online list already has a different learner under this learner's ID. Ask your " +
                "administrator to sort this out; their marks are kept on this phone."
        message.startsWith(HubLearnerSync.ID_IN_USE) ->
            "another learner on this phone already has the ID the school gave them. Ask your administrator to sort " +
                "this out; their marks are kept on this phone."
        "Admission number" in message -> "the admission number is already used at this school. Change it on the Learners tab."
        "withdrawn" in message -> "the school has withdrawn this learner."
        "Unknown class" in message -> "this class isn't on the school's list."
        else -> "not accepted. Check the learner's details, then tap Sync now."
    }

    fun classLists(result: RosterRefreshResult): String = "Class lists: " + when (result) {
        is RosterRefreshResult.Done -> {
            val unchecked = result.classesUnknown
            val note = if (unchecked > 0) " $unchecked class${if (unchecked == 1) "" else "es"} couldn't be checked." else ""
            when {
                result.classes == 0 -> "none were checked.$note"
                result.studentsAdded > 0 || result.studentsUpdated > 0 ->
                    "${result.studentsAdded} added, ${result.studentsUpdated} changed.$note"
                unchecked > 0 -> "no changes in those checked.$note"
                else -> "up to date."
            }
        }
        RosterRefreshResult.LessonOpen -> "not updated while a lesson is open."
        RosterRefreshResult.LearnersPending -> "not updated until the new learners have uploaded."
        is RosterRefreshResult.Waiting -> "not updated, the service asked us to wait."
        is RosterRefreshResult.Refused -> REFUSED
        is RosterRefreshResult.Failed -> "couldn't be updated. Nothing was changed."
    }

    /** A stored sync-run outcome in teacher words; a practice run never reads as an upload. */
    fun runOutcome(stored: String, practice: Boolean = false): String = if (practice) "Practice run, nothing really sent" else when (stored) {
        "Completed" -> "Uploaded"
        "Completed with failures" -> "Uploaded, some not accepted"
        "Completed, some retrying" -> "Uploaded, some to try again"
        "Offline" -> "Couldn't connect"
        "Blocked" -> "Not allowed to upload"
        else -> "Stopped early"
    }

    /** Why nothing went: no network, a wait the service asked for, or it couldn't be reached. */
    private fun notSent(online: Boolean, busy: Boolean): String = when {
        !online -> "no internet connection. It will upload when the connection returns."
        busy -> "the service asked us to wait. It will try again shortly."
        else -> "couldn't reach the service. It will try again automatically."
    }

    private const val REFUSED = "this phone isn't allowed to upload. Ask your administrator to check the setup."
    private const val NEEDS_SETUP = "sync needs to be set up again. Close and reopen the app, or ask your administrator."

    private fun marks(n: Int) = "$n mark${if (n == 1) "" else "s"}"
}
