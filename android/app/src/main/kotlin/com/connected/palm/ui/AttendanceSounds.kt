package com.connected.palm.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.connected.palm.R
import java.util.concurrent.ConcurrentHashMap

/** Short feedback tones for scans (res/raw/ding.wav, res/raw/reject.wav). SoundPool, not
 *  MediaPlayer: it preloads decoded samples so the ding lands within a few ms of a match.
 *  Played on the media stream, so the volume follows the phone's media volume. */
class AttendanceSounds(context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    // load() is async; a sample is only played once the load-complete callback has reported it
    // (the callback arrives on SoundPool's own thread, hence the concurrent set). A tone asked
    // for before then is skipped rather than queued -- a late ding would be misleading.
    private val loaded: MutableSet<Int> = ConcurrentHashMap.newKeySet()

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status -> if (status == 0) loaded.add(sampleId) }
    }

    private val dingId = pool.load(context.applicationContext, R.raw.ding, 1)
    private val rejectId = pool.load(context.applicationContext, R.raw.reject, 1)
    private val alreadyId = pool.load(context.applicationContext, R.raw.already, 1)

    fun ding() = play(dingId)
    fun reject() = play(rejectId)
    /** Soft tone for "already marked present" -- deliberately not the success ding. */
    fun already() = play(alreadyId)
    fun release() = pool.release()

    private fun play(id: Int) {
        if (id in loaded) pool.play(id, 1f, 1f, 1, 0, 1f)
    }
}
