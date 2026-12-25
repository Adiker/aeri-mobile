package io.github.grapedjuice.ytmrs.player.link

import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.link.LinkCaps
import io.github.grapedjuice.ytmrs.player.PlaybackPart
import io.github.grapedjuice.ytmrs.player.SwapPlayer
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.player.findAhead
import io.github.grapedjuice.ytmrs.player.toMediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Finds the stream of the song a connected computer plays, so that it starts sooner when it moves
 * to the phone: once a song and none of its sound, while [LinkNow.near]. It is kept until the
 * computer has another song or none is connected any more: away from home the phone may be on
 * mobile data, for which another quality is picked.
 */
internal class LinkAhead(private val link: LinkSession, private val services: YtmServices) : PlaybackPart {
    override fun attach(player: SwapPlayer, scope: CoroutineScope) {
        scope.launch {
            val there = link.now.map { now -> There(on = now.computers.any { it.on }, song = if (now.near) song(now) else null) }
            follow(there, SETTLED_MS, drop = { services.ahead.drop(this@LinkAhead) }) { services.findAhead(it.toMediaItem(), this@LinkAhead) }
        }
    }

    override fun detach() = services.ahead.drop(this)

    /** Whether a computer is connected, and the [song] to find, or null for none now. */
    internal class There(val on: Boolean, val song: Track?)

    internal companion object {
        /** Someone skipping through songs there doesn't have each one looked up. */
        const val SETTLED_MS = 1_000L

        /**
         * Has each song of [there] found with [find] once it has stayed for [settledMs], and what was
         * found let go of with [drop] when it is of no use any more. A song is found again only
         * after another one, or once a computer is back.
         */
        suspend fun follow(there: Flow<There>, settledMs: Long, drop: () -> Unit, find: suspend (Track) -> Unit) {
            var found: String? = null
            there.distinctUntilChanged { a, b -> a.on == b.on && a.song?.id == b.song?.id }.collectLatest { t ->
                val song = t.song
                // With no song to find now, the last one may still move here.
                if (t.on && (song == null || song.id == found)) return@collectLatest
                found = null
                drop()
                if (song == null) return@collectLatest
                delay(settledMs)
                find(song)
                found = song.id
            }
        }

        /** The song that could move here: the picked computer's, else that of the first that has one. */
        fun song(now: LinkNow): Track? = now.chosen?.let(::of) ?: now.computers.firstNotNullOfOrNull(::of)

        /** A jam's music stays in it. */
        private fun of(c: ComputerState): Track? =
            c.remote.playing?.state?.takeIf { c.on && LinkCaps.PLAY in c.caps && !it.jam }?.track
    }
}
