package io.github.grapedjuice.ytmrs.player

import android.os.Handler
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import io.github.grapedjuice.ytmrs.innertube.Want
import io.github.grapedjuice.ytmrs.innertube.Who
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** What [staleStreams] looks at in a queue item: its [id], and the stream the player holds for it, if that is YouTube's. */
internal class Prepared(val id: String, val found: Looked?)

/** With less than this left of the current song, the next one is left as it is: the player may be reading it already. */
internal const val NEXT_KEPT_MS = 30_000L

/** An item is prepared again no more often than this, so a bad network can't have it go round and round. */
internal const val REPLACE_GAP_MS = 30_000L

/**
 * The places of the [items] to prepare again, the [next] one first: what was found for them no
 * longer fits [want] and [who]. Never the [current] one, nor the next with little time [leftMs],
 * nor one that was [replacedAt] a moment before [now].
 */
internal fun staleStreams(
    items: List<Prepared>,
    want: Want,
    who: Who?,
    current: Int,
    next: Int,
    leftMs: Long,
    replacedAt: Map<String, Long>,
    now: Long,
): List<Int> = items.indices.filter { i ->
    val found = items[i].found
    found != null && !found.fits(want, who) && i != current && !(i == next && leftMs < NEXT_KEPT_MS) &&
        replacedAt[items[i].id].let { it == null || now - it >= REPLACE_GAP_MS }
}.sortedBy { it != next }

/**
 * The player holds on to the stream of every item it has prepared: the next one, those played
 * before. One that was standard for a passing reason, or was found before the quality changed,
 * would play like that when its turn comes, so such an item is put in its own place again, and
 * the player prepares it anew. Only in this phone's own queue while this phone plays it.
 */
@OptIn(UnstableApi::class)
internal class StaleStreams(private val services: YtmServices, private val main: Handler) : PlaybackPart, Player.Listener {
    private lateinit var player: SwapPlayer
    private var attached = false
    /** Whether the network was metered when last there was one; null when there has been none. */
    private var metered: Boolean? = null

    /** When each song was last prepared again. */
    private val replacedAt = HashMap<String, Long>()
    private val look = Runnable { replace() }

    /** For the next song's stream, which is found a moment after the song before it starts. */
    private val lookLater = Runnable { replace() }

    override fun attach(player: SwapPlayer, scope: CoroutineScope) {
        this.player = player
        attached = true
        metered = if (services.hasNetwork()) services.isMetered() else null
        player.addListener(this)
        val prefs = services.playbackPrefs
        scope.launch {
            // The quality in force follows the Premium answer too.
            combine(prefs.quality, prefs.mobileQuality, prefs.musicPremium) { _, _, _ -> }.drop(1).collect { soon() }
        }
    }

    override fun detach() {
        attached = false
        player.removeListener(this)
        main.removeCallbacks(look)
        main.removeCallbacks(lookLater)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // Not from inside the player's own telling.
        soon()
        main.removeCallbacks(lookLater)
        main.postDelayed(lookLater, LATER_MS)
    }

    /**
     * A queue item was prepared: perhaps the next one, long after the look that follows the
     * song before it, so its stream is looked at too.
     */
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason != Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE) return
        main.removeCallbacks(lookLater)
        main.postDelayed(lookLater, PREPARED_MS)
    }

    /** The network may have become metered, or stopped being it. On the main thread. */
    fun networkChanged() {
        // With none, what it was stands: offline counts as metered, and that would hide a change.
        if (!services.hasNetwork()) return
        val now = services.isMetered()
        if (now == metered) return
        metered = now
        soon()
    }

    private fun soon() {
        main.removeCallbacks(look)
        main.post(look)
    }

    private fun replace() {
        if (!attached || services.jam.active || player.elsewhere != null || services.link.now.value.picked != null) return
        // Offline there is nothing better to be had.
        if (!services.online.value) return
        val items = (0 until player.mediaItemCount).map { i ->
            player.getMediaItemAt(i).let { Prepared(it.mediaId, it.localConfiguration?.tag as? Looked) }
        }
        if (items.all { it.found == null }) return
        val now = SystemClock.elapsedRealtime()
        replacedAt.values.removeAll { now - it >= REPLACE_GAP_MS }
        val left = player.duration.takeIf { it != C.TIME_UNSET }?.minus(player.currentPosition) ?: Long.MAX_VALUE
        val stale = staleStreams(
            items, services.resolver.wantNow(), services.api.account?.who,
            player.currentMediaItemIndex, player.nextMediaItemIndex, left, replacedAt, now,
        )
        // One at a time: each keeps its place, in the shuffle order too.
        for (i in stale) {
            replacedAt[items[i].id] = now
            player.replaceMediaItem(i, player.getMediaItemAt(i))
        }
    }

    private companion object {
        const val LATER_MS = 10_000L
        const val PREPARED_MS = 5_000L
    }
}
