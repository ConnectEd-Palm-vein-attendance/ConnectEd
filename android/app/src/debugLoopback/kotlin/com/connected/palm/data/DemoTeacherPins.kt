package com.connected.palm.data

// DEBUG BUILDS ONLY (see build.gradle.kts). Release builds compile the empty version in
// src/releaseOnly instead, so the demo PIN is not in them.

/** Gives every seeded demo teacher without a PIN the shared demo PIN below. */
object DemoTeacherPins {
    /** Four digits, shared by all demo teachers. Public to anyone with this repo: demo data only. */
    private const val DEMO_PIN = "2580"

    /**
     * Runs on every app start. Only teachers with no PIN are touched ([ClassRepository.setPin] refuses
     * to overwrite one), and the lockout counters are left as they are. Once a teacher has a PIN the
     * lock screen asks for it, so first-claim setup is no longer offered. Blocking (PBKDF2, database).
     */
    fun apply(repo: ClassRepository) {
        for (teacher in repo.teachers()) {
            if (teacher.hasPin) continue
            val salt = PinHasher.newSalt()
            repo.setPin(teacher.id, PinHasher.hash(DEMO_PIN, salt), salt)
        }
    }
}
