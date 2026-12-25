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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Finds the stream of the song a connected computer plays, so that it starts sooner when it moves
 * to the phone: once a song and none of its sound, while [LinkNow.near]. It is kept until the
 * computer has another song.
 */
internal class LinkAhead(private val link: LinkSession, private val services: YtmServices) : PlaybackPart {
    override fun attach(player: SwapPlayer, scope: CoroutineScope) {
        scope.launch {
            var found: String? = null
            link.now.map { if (it.near) song(it) else null }.distinctUntilChangedBy { it?.id }.collectLatest { song ->
                if (song == null || song.id == found) return@collectLatest
                found = null
                services.ahead.drop(this@LinkAhead)
                delay(SETTLED_MS)
                services.findAhead(song.toMediaItem(), this@LinkAhead)
                found = song.id
            }
        }
    }

    override fun detach() = services.ahead.drop(this)

    internal companion object {
        /** Someone skipping through songs there doesn't have each one looked up. */
        const val SETTLED_MS = 1_000L

        /** The song that could move here: the picked computer's, else that of the first that has one. */
        fun song(now: LinkNow): Track? = now.chosen?.let(::of) ?: now.computers.firstNotNullOfOrNull(::of)

        /** A jam's music stays in it. */
        private fun of(c: ComputerState): Track? =
            c.remote.playing?.state?.takeIf { c.on && LinkCaps.PLAY in c.caps && !it.jam }?.track
    }
}
