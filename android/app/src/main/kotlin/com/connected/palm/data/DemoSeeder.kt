package com.connected.palm.data

import android.content.Context

/**
 * First-run seeding. Demo TEACHERS are still local (the app has local login only; Cognito owns real
 * authentication -- see CLAUDE.md), but classes and learners now come from the bundled school rosters
 * via [RosterImporter] (CSG-shaped ids such as SCH01-0001). Idempotent: teachers are inserted only
 * into an empty `teachers` table, the rosters only when the bundled asset is new or changed, and the
 * default demo school is chosen only if none was picked before. Seeded learners start without a
 * palm; teachers have no PIN until set up on the lock screen. Devices that ran the earlier demo
 * ("Grade 4 East" ...) keep those rows untouched, but they have no school and so are not listed.
 */
object DemoSeeder {
    const val DEFAULT_SCHOOL_ID = "SCH01"

    private val TeacherNames = listOf("Mrs. Akinyi Ochieng", "Mr. Kamau Githinji", "Ms. Halima Abdi", "Mr. Joseph Kiprop")

    fun seedIfNeeded(context: Context, repo: ClassRepository) {
        if (repo.teacherCount() == 0) {
            repo.inTransaction { TeacherNames.forEach { repo.insertTeacher(it) } }
        }
        // Debug builds give teachers without a PIN the demo one (existing installs too); no-op in release.
        DemoTeacherPins.apply(repo)
        // First run, or the bundled roster changed since last import (idempotent upsert; see RosterImporter).
        RosterImporter(context).importIfChanged()
        if (repo.activeSchoolId() == null) {
            val default = repo.schools().firstOrNull { it.schoolId == DEFAULT_SCHOOL_ID } ?: repo.schools().firstOrNull()
            default?.let { repo.setActiveSchoolId(it.schoolId) }
        }
    }
}
