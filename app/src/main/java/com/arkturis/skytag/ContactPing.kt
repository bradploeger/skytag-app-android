package com.arkturis.skytag

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Decides when a new contact deserves a ping (a sound or a vibration). However many arrive together, that's one ping, and there's a pause between
 * pings so busy airspace doesn't turn into a steady tone. No Android code, so it can be unit tested.
 */
class ContactWatch {
    private val lastSeen = HashMap<String, Long>()
    private var filter: Any? = null
    private var lastLook: Long? = null
    private var lastPing: Long? = null

    /**
     * Give it the contacts now on display, about once a second. [shown] is whatever decides which contacts those are (range
     * and so on): when that changes, or after a break, what's there is taken as already known.
     */
    fun look(contacts: Collection<String>, shown: Any, nowMs: Long): Boolean {
        val known = lastLook?.let { nowMs - it in 0..BREAK_MS } == true && filter == shown
        // An empty display is still waiting for its first contacts, so it doesn't count as a look.
        if (contacts.isNotEmpty() || known) { lastLook = nowMs; filter = shown }
        lastSeen.values.removeAll { nowMs - it > FORGET_MS }
        val new = contacts.any { it !in lastSeen }
        contacts.forEach { lastSeen[it] = nowMs }
        if (!known || !new || lastPing?.let { nowMs - it in 0 until GAP_MS } == true) return false
        lastPing = nowMs
        return true
    }

    companion object {
        /** Shortest time between pings. */
        const val GAP_MS = 5_000L
        /** A contact gone this long is new again. Shorter gaps are usually patchy reception or the edge of the range. */
        const val FORGET_MS = 10 * 60_000L
        /** Not looking for this long (app in the background, 3D view open) starts afresh. */
        const val BREAK_MS = 15_000L
    }
}

/**
 * The contact ping: a soft sonar-like tone with a fading echo, made here rather than played from a
 * recording, or a vibration. Each comes short or long. */
class ContactPing(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else context.getSystemService(Vibrator::class.java)
    private var track: AudioTrack? = null
    private var trackLong = false

    /** False on devices without a vibrator, such as many tablets. */
    val canVibrate: Boolean get() = vibrator?.hasVibrator() == true

    fun play(alert: ContactAlert, long: Boolean) = when (alert) {
        ContactAlert.OFF -> Unit
        ContactAlert.SOUND -> sound(long)
        ContactAlert.VIBRATE -> vibrate(long)
    }

    /** Two quick pulses, or one steady buzz. Both feel different from the single tick when a sighting locks on. */
    private fun vibrate(long: Boolean) {
        val v = vibrator ?: return
        val effect =
            if (long) VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)
            else VibrationEffect.createWaveform(longArrayOf(0, 35, 90, 35), -1)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA)) else v.vibrate(effect)
        }
    }

    /** Plays at the media volume, over any music. Silent when the phone is set to silent or vibrate. */
    private fun sound(long: Boolean) {
        if (audio?.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        runCatching {
            if (trackLong != long) release()
            val t = track ?: build(long).also { track = it; trackLong = long }
            if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
        }
    }

    fun release() { runCatching { track?.release() }; track = null }

    private fun build(long: Boolean): AudioTrack {
        val pcm = samples(long)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build(),
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
            .also { it.write(pcm, 0, pcm.size) }
    }

    companion object {
        const val RATE = 44_100

        internal fun samples(long: Boolean): ShortArray {
            val seconds = if (long) 2.6 else 1.1
            val fade = if (long) 2.0 else 5.5
            val echo = if (long) 0.42 else 0.19
            fun tone(t: Double): Double {
                if (t < 0) return 0.0
                val swell = min(t / 0.006, 1.0)   // a softened start, so it doesn't click
                return swell * exp(-t * fade) * (sin(2 * PI * 1180 * t) + 0.35 * sin(2 * PI * 1770 * t) * exp(-t * 6)) / 1.35
            }
            val n = (RATE * seconds).toInt()
            return ShortArray(n) { i ->
                val t = i / RATE.toDouble()
                val end = min((seconds - t) / 0.05, 1.0)
                ((tone(t) + 0.3 * tone(t - echo) + 0.1 * tone(t - 2 * echo)) / 1.4 * end * 0.45 * Short.MAX_VALUE).toInt().toShort()
            }
        }
    }
}
