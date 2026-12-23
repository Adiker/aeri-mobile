package io.github.grapedjuice.ytmrs.player

import io.github.grapedjuice.ytmrs.innertube.Track
import kotlinx.coroutines.flow.Flow

/**
 * The listener's library, which the app keeps and the playback service asks: for the
 * notification, the widgets and the car, all of which work with no screen open. The app gives
 * it in [YtmServices.libraryOf]. Called on the main thread.
 */
interface AppLibrary {
    /** Ticks when [isLiked] may answer differently. */
    val likeChanges: Flow<*>

    /** Whether the song [id] is liked: on the account while signed in, else on the phone. */
    fun isLiked(id: String): Boolean

    /** Likes [track], or takes the like back. [isLiked] says so at once; a change the account refuses is undone. */
    fun setLiked(track: Track, on: Boolean)

    /** Finds out from the account whether [id] is liked, when nothing here knows yet. */
    fun lookUpLike(id: String)
}
