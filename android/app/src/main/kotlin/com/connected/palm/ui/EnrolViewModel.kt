package com.connected.palm.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class EnrolStep(val index: Int, val label: String) {
    Details(1, "Learner Details"),
    Scan(2, "Palm Scan"),
    Result(3, "Result"),
}

/**
 * State and orchestration of the New Enrol wizard, hoisted out of the composable so leaving and
 * returning to the tab (or rotating) keeps the half-filled form, the step, and -- most
 * importantly -- the id of the learner row already created, so a failed or cancelled scan retries
 * against that same row instead of inserting a duplicate admission number. Scoped to the
 * activity like the other ViewModels; cleared by [reset] on lock and "Enrol another learner".
 * Collaborators ([PalmViewModel], [SessionViewModel]) are passed in per call rather than held.
 */
class EnrolViewModel : ViewModel() {

    var step by mutableStateOf(EnrolStep.Details); private set
    /** The learner row being enrolled: preselected from the Learners tab, or created by [start]. */
    var studentId by mutableStateOf<Long?>(null); private set
    var name by mutableStateOf("")
    var admissionNo by mutableStateOf("")
    var desk by mutableStateOf("")
    var consentAcknowledged by mutableStateOf(false)
    var formError by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null); private set
    /** True while a learner row is being created / the scan is being kicked off. */
    var creating by mutableStateOf(false); private set

    // Synchronous guard: set before anything is launched, so a double-tap can't start twice.
    private var starting = false
    private var attempt = 0

    fun reset() {
        attempt++
        step = EnrolStep.Details
        studentId = null
        name = ""; admissionNo = ""; desk = ""
        consentAcknowledged = false
        formError = null
        notice = null
    }

    /** "Enrol palm" on a Learners row: enrol that existing learner, from a clean form. */
    fun preselect(id: Long) {
        reset()
        studentId = id
    }

    /** The remembered learner is no longer in the active class (deleted, or a different class). */
    fun dropStale() {
        studentId = null
        notice = "That learner is no longer in this class. Enter the details below."
    }

    fun changeLearner() {
        studentId = null
        notice = null
        formError = null
    }

    fun retry() {
        step = EnrolStep.Details
    }

    /** Cancel on the scan step: back to the form; the learner row (if any) is kept for retry. */
    fun cancel(palm: PalmViewModel) {
        attempt++
        step = EnrolStep.Details
        palm.cancelEnroll()
    }

    /** Creates the learner row if needed (for the ACTIVE class), then runs the palm enrolment and
     *  moves Scan -> Result when it truly finishes (stored, linked and matcher-primed, or failed). */
    fun start(palm: PalmViewModel, session: SessionViewModel) {
        if (starting) return
        starting = true
        creating = true
        val myAttempt = ++attempt
        viewModelScope.launch {
            var started = false
            try {
                var target = session.students.firstOrNull { it.id == studentId }
                if (target == null) {
                    // (a) A learner who already has a palm can't be enrolled again from the form.
                    val typedName = name.trim()
                    val typedAdm = admissionNo.trim()
                    session.students.firstOrNull {
                        it.palmUserId != null &&
                            (it.admissionNo.equals(typedAdm, ignoreCase = true) || it.name.equals(typedName, ignoreCase = true))
                    }?.let { enrolled ->
                        formError = "${enrolled.name} is already enrolled."
                        return@launch
                    }
                    when (val result = session.addStudent(name, admissionNo, desk)) {
                        is StudentEdit.Ok -> {
                            target = result.student
                            studentId = result.student.id
                        }
                        is StudentEdit.Invalid -> {
                            formError = result.message
                            return@launch
                        }
                    }
                }
                if (target.palmUserId != null) {
                    formError = "${target.name} is already enrolled."
                    return@launch
                }
                formError = null
                notice = null
                // Duplicate full names are fine across a real roster: the device-user label falls
                // back to "Name (ADM n)". enroll() stores the palm, links it to the learner
                // (awaited), then primes the matcher -- success is only reported after all three,
                // so the next scan on the Attendance tab resolves and marks this learner.
                val learner = target
                started = palm.enroll(
                    learner.name,
                    fallbackName = "${learner.name} (ADM ${learner.admissionNo})",
                ) { user -> session.linkStudentPalm(learner.id, user.userId) }
                step = if (started) EnrolStep.Scan else EnrolStep.Result
            } finally {
                starting = false
                creating = false
            }
            if (started) {
                snapshotFlow { palm.isBusy }.first { !it }
                // Cancel / reset / a newer attempt may already have moved the wizard on.
                if (myAttempt == attempt && step == EnrolStep.Scan) step = EnrolStep.Result
            }
        }
    }
}
