package io.github.grapedjuice.ytmrs.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The sleep timer's setting. */
sealed interface Sleep {
    data object Off : Sleep
    /** Pauses [minutes] after it was set, at [endsAtMs] on the timer's clock. */
    data class After(val minutes: Int, val endsAtMs: Long) : Sleep
    /** Pauses when the playing song ends. */
    data object EndOfSong : Sleep
}

/** What the sleep timer acts on: the playback service's player. */
interface SleepTarget {
    fun pause()
    /** Pause when the current song ends instead of going on to the next one. */
    fun pauseAtEndOfSong(on: Boolean)
}

/**
 * Pauses playback after some minutes or at the end of the song. It lives for the process,
 * so it keeps running while the UI is gone; the playback service attaches itself as the
 * [target] and reports songs ending with [songEnded].
 *
 * [now] is the clock in milliseconds; [schedule] runs a callback after a delay and returns
 * a way to cancel it (a main-thread handler in the app, a fake in tests).
 */
class SleepTimer(
    private val now: () -> Long,
    private val schedule: (delayMs: Long, block: () -> Unit) -> () -> Unit,
) {
    private val _state = MutableStateFlow<Sleep>(Sleep.Off)
    val state: StateFlow<Sleep> = _state.asStateFlow()
    private var cancel: (() -> Unit)? = null

    var target: SleepTarget? = null
        set(value) {
            field = value
            // A service that comes back while "end of song" is set picks it up.
            value?.pauseAtEndOfSong(_state.value == Sleep.EndOfSong)
        }

    fun set(minutes: Int) {
        clear()
        val ends = now() + minutes * 60_000L
        _state.value = Sleep.After(minutes, ends)
        cancel = schedule(minutes * 60_000L) { fire() }
    }

    fun endOfSong() {
        clear()
        _state.value = Sleep.EndOfSong
        target?.pauseAtEndOfSong(true)
    }

    fun off() {
        clear()
        _state.value = Sleep.Off
    }

    /** A jam plays one song for everyone: with [jamActive] the timer is off, whenever and however the jam began. */
    fun followJam(jamActive: Boolean) {
        if (jamActive && _state.value != Sleep.Off) off()
    }

    /** The service saw the song end and pause because of [Sleep.EndOfSong]. */
    fun songEnded() {
        if (_state.value == Sleep.EndOfSong) off()
    }

    /** Minutes left (rounded up), or null when not counting down. */
    fun minutesLeft(): Int? {
        val s = _state.value as? Sleep.After ?: return null
        val ms = (s.endsAtMs - now()).coerceAtLeast(0)
        return ((ms + 59_999) / 60_000).toInt()
    }

    private fun fire() {
        cancel = null
        _state.value = Sleep.Off
        target?.pause()
    }

    private fun clear() {
        cancel?.invoke()
        cancel = null
        if (_state.value == Sleep.EndOfSong) target?.pauseAtEndOfSong(false)
    }
}
