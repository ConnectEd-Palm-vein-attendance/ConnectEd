package com.connected.palm.palm

enum class PalmDeviceState { Disconnected, Connecting, Ready, Enrolling, Faulted }

/** Coarse guidance derived from JXPalmApiListener.onDistance(). */
enum class PalmPosition { None, TooClose, TooFar, Good }

/**
 * Distance thresholds for the on-screen "raise / lower / hold still" guide.
 *
 * The Windows SDK (`JXPalm_GetPalmHeight`) documents this as millimetres, usable band
 * ~60-150mm on the same PV915 module. The Android callback (`onDistance(float)`) is presumed
 * to report the same underlying sensor reading, but the Android SDK guide does not document
 * its unit or range explicitly. Treat these as a starting point: the activity log prints raw
 * onDistance() samples, so the zone below can be recalibrated from real readings once this
 * runs against actual hardware.
 */
object PalmZone {
    const val DISPLAY_MIN_MM = 40f
    const val DISPLAY_MAX_MM = 220f
    const val GOOD_MIN_MM = 65f
    const val GOOD_MAX_MM = 150f
    const val NO_PALM_LOW_MM = 45f
    const val NO_PALM_HIGH_MM = 300f

    fun fraction(mm: Float): Float =
        ((mm - DISPLAY_MIN_MM) / (DISPLAY_MAX_MM - DISPLAY_MIN_MM)).coerceIn(0f, 1f)

    val goodBandBottomFraction: Float get() = fraction(GOOD_MIN_MM)
    val goodBandHeightFraction: Float get() = fraction(GOOD_MAX_MM) - fraction(GOOD_MIN_MM)

    fun classify(mm: Float): PalmPosition = when {
        mm <= NO_PALM_LOW_MM || mm >= NO_PALM_HIGH_MM -> PalmPosition.None
        mm < GOOD_MIN_MM -> PalmPosition.TooClose
        mm > GOOD_MAX_MM -> PalmPosition.TooFar
        else -> PalmPosition.Good
    }
}

/**
 * Match-score scale for `JXPalmApi.dbIdentify` / `verify` on the ANDROID SDK.
 * This is a *different* native library from the Windows one, with its own score scale --
 * the vendor's own Android demo compares the raw dbIdentify() return value against 650,
 * unlike the Windows DLL's 0-100 scale (threshold 65). Do not conflate the two.
 */
object PalmMatch {
    const val IDENTIFY_THRESHOLD = 650
}

data class PalmTracking(val distanceMm: Float, val position: PalmPosition)

/** Live snapshot the UI renders every frame. */
data class PalmUiFrame(
    val bitmap: android.graphics.Bitmap?,
    val palmRect: IntArray?,
)

/** [verTemplate] is the final capture's verification template (what live recognition feeds to
 *  dbIdentify) -- used to check the new registration template really identifies. */
data class EnrollOutcome(
    val success: Boolean,
    val template: ByteArray?,
    val message: String,
    val verTemplate: ByteArray? = null,
)

/** One successful live recognition, already thresholded by PalmScanner. */
data class PalmMatchEvent(val userId: String, val score: Int)

data class IdentifyOutcome(val matched: Boolean, val userId: String?, val score: Int, val message: String)
