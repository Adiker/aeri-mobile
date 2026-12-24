package io.github.grapedjuice.ytmrs.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Why playback stopped by itself. */
enum class StopReason {
    /** There is no network. */
    Offline,

    /** One of the account's own uploads would not play. */
    Upload,

    /** Songs would not play, after more than one try. */
    Songs;

    internal companion object {
        /** The reason a song failed for. [uploaded]: it is one of the account's own. */
        fun of(online: Boolean, uploaded: Boolean): StopReason = when {
            !online -> Offline
            uploaded -> Upload
            else -> Songs
        }
    }
}

/** Playback stopped by itself, once: the next stop is another one, whatever its [reason]. */
class PlaybackStop internal constructor(val reason: StopReason)

/**
 * The last time playback stopped by itself, until the listener has been told why. It is kept for
 * the whole process, so a screen that is made again doesn't tell it a second time, and one that
 * was not there still does.
 */
class PlaybackStops {
    private val _untold = MutableStateFlow<PlaybackStop?>(null)

    /** The stop to tell of; null when there is none, or it has been told. */
    val untold: StateFlow<PlaybackStop?> = _untold

    /** The listener knows of [stop] now. */
    fun told(stop: PlaybackStop) {
        _untold.compareAndSet(stop, null)
    }

    internal fun stopped(reason: StopReason) {
        _untold.value = PlaybackStop(reason)
    }

    /** It plays again, or tries to: what stopped it is no news any more. */
    internal fun over() {
        _untold.value = null
    }
}
