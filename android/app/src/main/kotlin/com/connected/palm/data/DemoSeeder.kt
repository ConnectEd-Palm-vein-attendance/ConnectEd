package com.connected.palm.data

/**
 * Seeds demo teachers/classes/students on first run so the app is usable before any real roster
 * import exists (this app is a bounded edge adapter -- roster ownership belongs upstream).
 * Idempotent: the bulk seed only runs against an empty `teachers` table, and the sample student
 * is re-checked separately so a DB seeded earlier still ends up with exactly one.
 * Seeded people have no palm and teachers have no PIN until set up on the lock screen.
 */
object DemoSeeder {
    const val SAMPLE_STUDENT_NAME = "Sample Student"

    private val TeacherNames = listOf("Mrs. Akinyi Ochieng", "Mr. Kamau Githinji", "Ms. Halima Abdi", "Mr. Joseph Kiprop")

    // (class name, index into TeacherNames) -- each teacher gets 1-2 classes.
    private val Classes = listOf(
        "Grade 4 East" to 0, "Grade 5 West" to 0, "Grade 6 North" to 1, "Grade 7 South" to 2, "Grade 8 East" to 3,
    )

    // The twelve names from the old hardcoded DemoRosterSeed (first name and surname paired by
    // index in class 1). Other classes shift the surname index so every full name stays unique,
    // which matters because the device `users` table rejects duplicate enrolment names.
    private val FirstNames = listOf(
        "Achieng", "Emmanuel", "Wanjiku", "Brian", "Faith", "Dennis", "Grace", "Peter", "Mercy", "Samuel", "Joyce", "Collins",
    )
    private val Surnames = listOf(
        "Odhiambo", "Chemweno", "Njoroge", "Kiptoo", "Nasimiyu", "Otieno", "Wambui", "Mwangi", "Chebet", "Kimani", "Atieno", "Barasa",
    )

    fun seedIfNeeded(repo: ClassRepository) {
        if (repo.teacherCount() == 0) {
            repo.inTransaction {
                val teacherIds = TeacherNames.map { repo.insertTeacher(it) }
                var admission = 400
                Classes.forEachIndexed { classIndex, (className, teacherIndex) ->
                    val classId = repo.insertClass(className, teacherIds[teacherIndex])
                    for (i in FirstNames.indices) {
                        // Class 1's 12th slot is the sample student (added below), so it holds 11 real names.
                        if (classIndex == 0 && i == FirstNames.lastIndex) continue
                        admission += 1
                        repo.insertStudent(
                            name = "${FirstNames[i]} ${Surnames[(i + classIndex) % Surnames.size]}",
                            admissionNo = "%04d".format(admission),
                            desk = "Desk ${i + 1}",
                            classId = classId,
                        )
                    }
                }
            }
        }
        val first = repo.firstClass() ?: return
        if (!repo.studentNamed(first.id, SAMPLE_STUDENT_NAME)) {
            repo.insertStudent(SAMPLE_STUDENT_NAME, "9999", "Desk 12", first.id)
        }
    }
}
