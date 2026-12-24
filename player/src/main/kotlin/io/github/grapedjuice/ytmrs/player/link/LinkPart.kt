package io.github.grapedjuice.ytmrs.player.link

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import io.github.grapedjuice.ytmrs.player.PlaybackPart
import io.github.grapedjuice.ytmrs.player.SavedQueue
import io.github.grapedjuice.ytmrs.player.SwapPlayer
import io.github.grapedjuice.ytmrs.player.toTrack
import kotlinx.coroutines.CoroutineScope

/**
 * Lends the phone's player to [link], which moves the music to a computer and back. [queueNow]
 * reads the queue as it is, [putBack] puts one in its place, playing or not, and [stop] pauses
 * as the pause button does and ends a cast.
 */
@OptIn(UnstableApi::class)
internal class LinkPart(
    private val link: LinkSession,
    private val queueNow: () -> SavedQueue?,
    private val putBack: (SavedQueue, Boolean) -> Unit,
    private val stop: () -> Unit,
) : PlaybackPart, LinkHost {
    private lateinit var player: SwapPlayer

    override fun attach(player: SwapPlayer, scope: CoroutineScope) {
        this.player = player
        link.host = this
    }

    override fun detach() {
        link.host = null
    }

    override val playing: Boolean get() = !Util.shouldShowPlayButton(player)
    override val ready: Boolean get() = player.playbackState == Player.STATE_READY
    override val sounding: Boolean get() = player.isPlaying
    override val failed: Boolean get() = player.playerError != null
    override val songId: String? get() = player.currentMediaItem?.toTrack()?.id
    override val positionMs: Long get() = player.currentPosition

    override fun queue(): SavedQueue? = queueNow()
    override fun load(queue: SavedQueue, play: Boolean) = putBack(queue, play)
    override fun start(at: Long?) {
        if (at != null) player.seekTo(at)
        player.playWhenReady = true
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }

    override fun pause() = stop()
}
