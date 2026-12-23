package io.github.grapedjuice.ytmrs.player

import android.os.Handler
import android.os.SystemClock
import androidx.media3.common.Player

/**
 * Settings › Playback › Fade when pausing: the music is turned down over a fifth of a second
 * before it pauses, and up again over the same time when it plays. Off, it stops and starts
 * right away. It owns the player's volume: the song's normalized gain ([setBase]) times the
 * fade's own factor, so the two never undo each other.
 *
 * Everything runs on the main thread (the handler's looper).
 */
class PauseFader(
    private val player: Player,
    private val main: Handler,
    private val enabled: () -> Boolean,
    private val now: () -> Long = SystemClock::uptimeMillis,
) {
    /** The song's normalized volume. */
    var base = 1f
        private set

    /** How far this fade has turned it down, 1 for not at all. */
    var factor = 1f
        private set
    private var ramp: Ramp? = null

    private class Ramp(val from: Float, val to: Float, val startedAt: Long, val onDone: () -> Unit)

    private val step = object : Runnable {
        override fun run() {
            val r = ramp ?: return
            val t = now() - r.startedAt
            factor = factorAt(r.from, r.to, t, FADE_MS)
            apply()
            if (t >= FADE_MS) {
                ramp = null
                if (BuildConfig.DEBUG) android.util.Log.d("aeri", "fade to ${r.to} done, volume ${player.volume}")
                r.onDone()
            } else {
                main.postDelayed(this, STEP_MS)
            }
        }
    }

    /** The song's own volume for normalization. */
    fun setBase(gain: Float) {
        base = gain
        apply()
    }

    private fun apply() {
        player.volume = base * factor
    }

    private fun startRamp(to: Float, onDone: () -> Unit) {
        main.removeCallbacks(step)
        ramp = Ramp(factor, to, now(), onDone)
        step.run()
    }

    /** Pauses with [pause] (the real pause), after turning the music down when it plays and fading is on. */
    fun pause(pause: () -> Unit) {
        if (!enabled() || !player.playWhenReady) {
            cancelRamp()
            pause()
            return
        }
        // Already on its way down.
        if (ramp != null && ramp?.to == 0f) return
        startRamp(0f) {
            pause()
            // Back to full while paused: the next play starts from silence and turns up.
            factor = 1f
            apply()
            if (BuildConfig.DEBUG) android.util.Log.d("aeri", "paused, volume back to ${player.volume}")
        }
    }

    /** Plays with [play] (the real play), turning the music up from silence when fading is on. */
    fun play(play: () -> Unit) {
        val fading = ramp?.to == 0f
        if (!enabled() || (player.playWhenReady && !fading)) {
            cancelRamp()
            play()
            return
        }
        if (!fading) {
            // Starting from a stop: from silence.
            factor = 0f
            apply()
        }
        play()
        startRamp(1f) {}
    }

    private fun cancelRamp() {
        main.removeCallbacks(step)
        ramp = null
        factor = 1f
        apply()
    }

    companion object {
        const val FADE_MS = 200L
        private const val STEP_MS = 16L

        /** The fade's factor [elapsedMs] into a ramp of [durationMs] from [from] to [to]: a straight line. */
        fun factorAt(from: Float, to: Float, elapsedMs: Long, durationMs: Long): Float {
            if (durationMs <= 0 || elapsedMs >= durationMs) return to
            if (elapsedMs <= 0) return from
            return from + (to - from) * (elapsedMs.toFloat() / durationMs)
        }
    }
}
