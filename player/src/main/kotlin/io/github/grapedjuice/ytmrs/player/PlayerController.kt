package io.github.grapedjuice.ytmrs.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import io.github.grapedjuice.ytmrs.innertube.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the UI shows about the player. */
data class PlayerState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    /**
     * Play is wanted (the person pressed play and nothing stopped it): what the play button
     * and the seek bar's wave show, so a moment of buffering does not flip them.
     */
    val playWhenReady: Boolean = false,
    /** Playback stopped on an error (offline, or songs that would not play). */
    val failed: Boolean = false,
    val title: String? = null,
    val artist: String? = null,
    val artworkUri: String? = null,
    val durationMs: Long = 0,
    /** The song's video id. */
    val mediaId: String? = null,
    /** Waiting for the stream. */
    val buffering: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    /** Songs in the queue. */
    val queueSize: Int = 0,
    val shuffle: Boolean = false,
    /** [Player.REPEAT_MODE_OFF], [Player.REPEAT_MODE_ONE] or [Player.REPEAT_MODE_ALL]. */
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
)

/** An item taken out of the queue, to put back on Undo. */
data class Removed(val index: Int, val item: MediaItem)

/**
 * A song moved from list index [from] to [to], to put back on Undo: [item] as it was, and
 * [after], the list index (before the move) of the song it followed in play order.
 */
data class Moved(val from: Int, val to: Int, val after: Int, val item: MediaItem)

/**
 * Small facade over a [MediaController] connected to [PlaybackService].
 * Call [connect] when the UI becomes visible and [release] when it goes away;
 * playback itself lives in the service and keeps going.
 */
class PlayerController(context: Context) {
    private val appContext = context.applicationContext
    private val services = YtmServices.get(appContext)
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _queue = MutableStateFlow(QueueView())
    /** The Up next view; it changes only when the queue or the current song does. */
    val queue: StateFlow<QueueView> = _queue.asStateFlow()

    val sleep: StateFlow<Sleep> get() = services.sleepTimer.state
    val autoplay: StateFlow<Boolean> get() = services.queueSettings.autoplay
    val banned: StateFlow<Set<String>> get() = services.queueSettings.banned
    val source: StateFlow<PlaySource?> get() = services.queueSettings.source

    /**
     * True while playback is held up because there is no network (stopped on a network error,
     * or stuck loading offline) and it starts again by itself once the network is back.
     */
    val waitingForNetwork: StateFlow<Boolean> get() = services.waitingForNetwork

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish(player)
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                )
            ) {
                publishQueue(player)
            }
        }
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val pending = MediaController.Builder(appContext, token).buildAsync()
        future = pending
        pending.addListener({
            if (future !== pending) return@addListener
            val connected = runCatching { pending.get() }.getOrNull()
            if (connected == null) {
                // The connection failed: forget it, so the next connect() tries again.
                future = null
                return@addListener
            }
            controller = connected
            connected.addListener(listener)
            publish(connected)
            publishQueue(connected)
        }, ContextCompat.getMainExecutor(appContext))
    }

    fun release() {
        controller?.removeListener(listener)
        controller = null
        future?.let { MediaController.releaseFuture(it) }
        future = null
        _state.value = _state.value.copy(connected = false)
    }

    /** Replaces the queue with [item] and starts playing it. */
    fun play(item: MediaItem) {
        val c = controller ?: return
        c.setMediaItem(item)
        c.prepare()
        c.play()
    }

    /** Plays [track] now, and its radio after it. */
    fun play(track: Track) {
        services.queueSettings.source.value = PlaySource(SourceKind.Radio, track.title)
        play(track.toMediaItem(radio = true))
    }

    /**
     * Replaces the queue with [tracks] and plays from [index]. With Hide explicit on, explicit
     * songs are left out here, for every list the app plays from; the song at [index] (or the
     * first one after it that stays) starts.
     */
    fun play(tracks: List<Track>, index: Int = 0, source: PlaySource? = null) {
        val c = controller ?: return
        val (list, start) = QueuePlan.withoutExplicit(tracks, index, services.playbackPrefs.hideExplicit.value)
        if (list.isEmpty()) return
        services.queueSettings.source.value = source
        c.setMediaItems(list.map { it.toMediaItem() }, start, 0)
        if (c.shuffleModeEnabled) {
            // A new list gets a fresh shuffle that starts with the song chosen, so every other
            // song still plays after it (a plain shuffle could put some before it).
            c.shuffleModeEnabled = false
            c.shuffleModeEnabled = true
        }
        c.prepare()
        c.play()
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    /** The song before, whatever the position (a swipe always goes back a song). */
    fun previousSong() {
        controller?.seekToPreviousMediaItem()
    }

    /**
     * Skips [n] songs (back when negative), as several quick taps on Next or Previous do.
     * Going back restarts the song first when it is more than 3 s in.
     */
    fun jumpBy(n: Int) {
        val c = controller ?: return
        if (n == 0 || c.mediaItemCount == 0) return
        val timeline = c.currentTimeline
        val repeat = if (c.repeatMode == Player.REPEAT_MODE_ALL) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
        var i = c.currentMediaItemIndex
        if (n > 0) {
            repeat(n) {
                val nx = timeline.getNextWindowIndex(i, repeat, c.shuffleModeEnabled)
                if (nx != C.INDEX_UNSET) i = nx
            }
            if (i != c.currentMediaItemIndex) c.seekTo(i, 0)
        } else {
            var k = -n
            if (c.currentPosition > RESTART_MS) k--
            repeat(k) {
                val pv = timeline.getPreviousWindowIndex(i, repeat, c.shuffleModeEnabled)
                if (pv != C.INDEX_UNSET) i = pv
            }
            c.seekTo(i, 0)
        }
        if (!c.isPlaying) c.play()
    }

    /** Plays the queue item at list [index]. */
    fun skipTo(index: Int) {
        val c = controller ?: return
        if (index !in 0 until c.mediaItemCount) return
        c.seekTo(index, 0)
        c.play()
    }

    fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    @OptIn(UnstableApi::class)
    fun togglePlayPause() {
        val c = controller ?: return
        if (!Util.shouldShowPlayButton(c)) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
    }

    /** Off, then all, then one, then off. */
    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** Puts [track] right after the current song, in "Added by you"; or plays it when nothing is queued. */
    fun playNext(track: Track): Removed? = insertAdded(track) { QueuePlan.playNextAt(it) }

    /** Puts [track] after the other songs the person added. */
    fun addToQueue(track: Track): Removed? = insertAdded(track) { QueuePlan.addToQueueAt(it) }

    private fun insertAdded(track: Track, at: (QueueList) -> Int): Removed? {
        val c = controller ?: return null
        val item = track.toMediaItem(origin = Origin.User)
        if (c.mediaItemCount == 0) {
            play(track)
            return null
        }
        val index = at(PlayerQueue(c))
        c.addMediaItem(index, item)
        return Removed(index, item)
    }

    /**
     * Puts [tracks] (an album's, a playlist's) right after the current song, in their order,
     * in "Added by you"; or plays them as [source] when nothing is queued. Explicit songs stay
     * out with Hide explicit on. The inserted items come back for Undo.
     */
    fun playNext(tracks: List<Track>, source: PlaySource?): List<Removed> = insertAddedAll(tracks, source) { QueuePlan.playNextAt(it) }

    /** Puts [tracks] after the other songs the person added (or plays them, as [playNext]). */
    fun addToQueue(tracks: List<Track>, source: PlaySource?): List<Removed> = insertAddedAll(tracks, source) { QueuePlan.addToQueueAt(it) }

    private fun insertAddedAll(tracks: List<Track>, source: PlaySource?, at: (QueueList) -> Int): List<Removed> {
        val c = controller ?: return emptyList()
        val list = QueuePlan.withoutExplicit(tracks, 0, services.playbackPrefs.hideExplicit.value).first
        if (list.isEmpty()) return emptyList()
        if (c.mediaItemCount == 0) {
            play(list, 0, source)
            return emptyList()
        }
        val index = at(PlayerQueue(c))
        val items = list.map { it.toMediaItem(origin = Origin.User) }
        c.addMediaItems(index, items)
        return items.mapIndexed { i, item -> Removed(index + i, item) }
    }

    /** Takes just-inserted items back out (the last first, so the others keep their places). */
    fun undoInsertAll(inserted: List<Removed>) = inserted.sortedByDescending { it.index }.forEach(::undoInsert)

    /** Moves an added song from position [from] to [to] within "Added by you". */
    fun moveAdded(from: Int, to: Int) {
        val c = controller ?: return
        val (a, b) = QueuePlan.move(PlayerQueue(c), from, to) ?: return
        c.moveMediaItem(a, b)
    }

    /**
     * Moves the queued song at list [index] to play right after the current one, into
     * "Added by you", as Play next does (with shuffle on too). Null for the current song;
     * [undoMoveToNext] puts it back where it was, as it was.
     */
    fun moveToNext(index: Int): Moved? {
        val c = controller ?: return null
        val q = PlayerQueue(c)
        val to = QueuePlan.moveToNextAt(q, index) ?: return null
        val after = q.previousIndex(index)
        val item = c.getMediaItemAt(index)
        if (item.origin != Origin.User) c.replaceMediaItem(index, item.withOrigin(Origin.User))
        if (to != index) c.moveMediaItem(index, to)
        return Moved(index, to, after, item)
    }

    /**
     * Undoes [moveToNext], if the song is still where it was moved to: it goes back after the
     * song it followed (its old place in the list, or in the shuffle), as it was.
     */
    fun undoMoveToNext(moved: Moved) {
        val c = controller ?: return
        val i = moved.to
        if (i !in 0 until c.mediaItemCount || i == c.currentMediaItemIndex || c.getMediaItemAt(i).mediaId != moved.item.mediaId) return
        val back = QueuePlan.moveBackAt(moved.from, moved.to, moved.after).coerceIn(0, c.mediaItemCount - 1)
        if (back != i) c.moveMediaItem(i, back)
        if (c.getMediaItemAt(back).origin != moved.item.origin) c.replaceMediaItem(back, moved.item)
    }

    /** Takes the item at list [index] out of the queue; [restore] puts it back. */
    fun remove(index: Int): Removed? {
        val c = controller ?: return null
        if (index !in 0 until c.mediaItemCount || index == c.currentMediaItemIndex) return null
        val item = c.getMediaItemAt(index)
        c.removeMediaItem(index)
        return Removed(index, item)
    }

    fun restore(removed: Removed) {
        val c = controller ?: return
        c.addMediaItem(removed.index.coerceIn(0, c.mediaItemCount), removed.item)
    }

    /** Takes a just-inserted item back out, if it is still where it was put. */
    fun undoInsert(inserted: Removed) {
        val c = controller ?: return
        val i = inserted.index
        if (i in 0 until c.mediaItemCount && c.getMediaItemAt(i).mediaId == inserted.item.mediaId && i != c.currentMediaItemIndex) {
            c.removeMediaItem(i)
        }
    }

    /** Empties "Added by you"; the returned items put it back, in order. */
    fun clearAdded(): List<Removed> {
        val c = controller ?: return emptyList()
        val user = QueuePlan.user(PlayerQueue(c)).sorted()
        if (user.isEmpty()) return emptyList()
        val out = user.map { Removed(it, c.getMediaItemAt(it)) }
        // Added songs sit next to each other in the list.
        c.removeMediaItems(user.first(), user.last() + 1)
        return out
    }

    fun restoreAll(items: List<Removed>) = items.sortedBy { it.index }.forEach(::restore)

    fun setAutoplay(on: Boolean) = services.queueSettings.setAutoplay(on)

    /** Stops recommending [keys]' artist: banned from autoplay, and its autoplay songs leave the queue. */
    fun ban(keys: List<String>) {
        services.queueSettings.ban(keys)
        val c = controller ?: return
        val banned = services.queueSettings.banned.value
        for (i in c.mediaItemCount - 1 downTo 0) {
            val item = c.getMediaItemAt(i)
            if (i != c.currentMediaItemIndex && item.origin == Origin.Auto && item.isBannedBy(banned)) c.removeMediaItem(i)
        }
    }

    fun unban(keys: List<String>) = services.queueSettings.unban(keys)

    fun sleepAfter(minutes: Int) = services.sleepTimer.set(minutes)
    fun sleepAtEndOfSong() = services.sleepTimer.endOfSong()
    fun sleepOff() = services.sleepTimer.off()

    /** Current position; read it on a timer, the player does not push it. */
    fun positionMs(): Long = controller?.currentPosition ?: 0

    @OptIn(UnstableApi::class)
    private fun publish(player: Player) {
        val meta: MediaMetadata = player.mediaMetadata
        _state.value = PlayerState(
            connected = true,
            isPlaying = player.isPlaying,
            playWhenReady = !Util.shouldShowPlayButton(player),
            failed = player.playerError != null,
            title = meta.title?.toString(),
            artist = meta.artist?.toString(),
            artworkUri = meta.artworkUri?.toString(),
            // A queue put back after a restart is not loaded until Play: the song's own length
            // shows until the player knows it.
            durationMs = player.duration.takeIf { it > 0 } ?: meta.durationMs?.takeIf { it > 0 } ?: 0,
            mediaId = player.currentMediaItem?.mediaId,
            buffering = player.playbackState == Player.STATE_BUFFERING,
            hasNext = player.hasNextMediaItem(),
            hasPrevious = player.hasPreviousMediaItem(),
            queueSize = player.mediaItemCount,
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
        )
    }

    private fun publishQueue(player: Player) {
        _queue.value = queueView(player)
    }

    private companion object {
        const val RESTART_MS = 3000L
    }
}
