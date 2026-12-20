package io.github.grapedjuice.ytmrs.player

import android.app.PendingIntent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import io.github.grapedjuice.ytmrs.innertube.NeedsAccount
import io.github.grapedjuice.ytmrs.innertube.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns the player. Running as a media session service gives background play,
 * the media notification, lock screen and headset/Bluetooth buttons.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private lateinit var services: YtmServices
    private var radioJob: Job? = null

    /** Fade when pausing: turns the music down and up around a pause, and holds the song's normalized volume. */
    private lateinit var fader: PauseFader

    /** Tells YouTube about each play (signed in), and how much of it was heard. */
    private lateinit var reporter: PlayReporter

    /**
     * The song whose radio could not be fetched (offline when it started): asked for again when
     * the network comes back, or as the song nears its end with nothing after it.
     */
    private var radioPending: String? = null
    private var radioTriedAt = 0L
    private val radioCheck = object : Runnable {
        override fun run() {
            val p = session?.player ?: return
            if (p.isPlaying) {
                val left = p.duration - p.currentPosition
                if (p.duration > 0 && left in 0..RADIO_RETRY_BEFORE_END_MS && !p.hasNextMediaItem()) retryRadio(lazy = true)
                main.postDelayed(this, RADIO_CHECK_MS)
            }
        }
    }

    /** Songs (by id) that started playing in the queue as it is: "Shuffle only unplayed album tracks" leaves them behind. */
    private val played = HashSet<String>()

    /** Smart shuffle's fetch of songs to mix in. */
    private var mixJob: Job? = null

    /** Counts the plays, a new number for every song that starts: what scrobbling tells them apart by. */
    private var plays = 0L
    private val scrobbleTick = object : Runnable {
        override fun run() {
            val p = session?.player ?: return
            if (!p.isPlaying) return
            scrobble(p)
            main.postDelayed(this, SCROBBLE_TICK_MS)
        }
    }

    /** Tries per song after a stream error, each re-resolving its stream. */
    private val retries = HashMap<String, Int>()

    /** Songs skipped in a row because they failed; playback stops after [MAX_SKIPS]. */
    private var skipped = 0

    /** Network failures retried in a row while online (a connection the network change cut). */
    private var netRetries = 0

    /** Playback stopped because the network went away; it starts again when it comes back. */
    private var waitingForNetwork = false
        set(v) {
            field = v
            if (!v) networkStop = false
            publishWaiting()
        }

    /** The stop was for the network (not a song that failed while paused and online): what the UI is told. */
    private var networkStop = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    /** The queue on disk, put back when the service starts again. */
    private lateinit var store: QueueStore

    /** Done once the saved queue is back in the player (or there was none to put back). */
    private val restored = kotlinx.coroutines.CompletableDeferred<Unit>()
    private val saveSoon = Runnable { saveQueue() }
    private val saveWhilePlaying = object : Runnable {
        override fun run() {
            saveQueue()
            if (session?.player?.isPlaying == true) {
                services.playbackPrefs.noteListened(System.currentTimeMillis() / 1000)
                main.postDelayed(this, SAVE_EVERY_MS)
            }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(DefaultMediaNotificationProvider(this).apply { setSmallIcon(R.drawable.ic_playback) })
        services = YtmServices.get(this)
        val attributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        // The equalizer sits in the audio chain ahead of the player's own silence skipping and speed change.
        val eq = EqAudioProcessor(services.playbackPrefs.eqParams)
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(eq))
                    .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(attributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMediaSourceFactory(ResolvingMediaSource.Factory(services, scope))
            .build()
        fader = PauseFader(player, main, enabled = { services.playbackPrefs.fadeWhenPausing.value })
        reporter = PlayReporter(services.api, services.scripts, scope) {
            withContext(Dispatchers.Main) {
                PlayPoint(
                    player.currentMediaItem?.mediaId, player.currentPosition.coerceAtLeast(0) / 1000.0,
                    over = player.playbackState == Player.STATE_ENDED || player.mediaItemCount == 0,
                    playing = player.isPlaying,
                )
            }
        }
        player.addListener(Recovery(player))
        watchNetwork(player)
        player.setShuffleOrder(QueueShuffleOrder(IntArray(0)))
        player.addListener(QueueRules(player))
        player.addListener(Sound(player))
        store = QueueStore { java.io.File(filesDir, "queue.json") }
        player.addListener(Saver())
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                main.removeCallbacks(radioCheck)
                if (isPlaying && radioPending != null) main.postDelayed(radioCheck, RADIO_CHECK_MS)
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) publishWaiting()
            }
        })
        restoreQueue(player)
        services.jam.attach(player)
        // While in a jam the service stays up, paused or not, so the room is kept.
        services.onJamChanged = { main.post { triggerNotificationUpdate() } }
        scope.launch {
            services.playbackPrefs.skipSilence.collect { on -> main.post { player.skipSilenceEnabled = on } }
        }
        scope.launch { services.playbackPrefs.normalization.collect { main.post { applyGain(player) } } }
        // Speed and pitch, back to normal while in a jam: everyone hears the same moment of the song.
        scope.launch {
            val prefs = services.playbackPrefs
            combine(prefs.tempoOn, prefs.speed, prefs.keepPitch, prefs.transpose, services.jam.state) { on, speed, keep, transpose, jam ->
                Tempo.params(on, jam.active, speed, keep, transpose)
            }.collect { t ->
                main.post {
                    val want = PlaybackParameters(t.speed, t.pitch)
                    if (player.playbackParameters != want) player.playbackParameters = want
                }
            }
        }
        // Smart shuffle switched on mixes into the queue as it is; off, its songs still to come go.
        scope.launch {
            // Once the saved setting is read: until then it only looks off.
            services.playbackPrefs.loaded.await()
            services.playbackPrefs.smartShuffle.collect { on -> main.post { if (on) smartMix(player) else dropMixed(player) } }
        }
        // Called on the playback thread as a song resolves: read the player on its own thread.
        services.onLoudness = { id -> main.post { if (player.currentMediaItem?.mediaId == id) applyGain(player) } }
        services.sleepTimer.target = object : SleepTarget {
            override fun pause() = fader.pause { player.pause() }
            override fun pauseAtEndOfSong(on: Boolean) {
                player.pauseAtEndOfMediaItems = on
            }
        }

        // Cover art over the same HTTP stack as everything else; the app's image loader reads it
        // through its disk cache when it gives one, so downloaded songs show their covers offline.
        val network = DefaultDataSource.Factory(this, OkHttpDataSource.Factory(services.http))
        val direct = DataSourceBitmapLoader.Builder(this).setDataSourceFactory(network).build()
        val artwork = YtmServices.artworkLoader?.invoke(this, direct) ?: direct
        // A jam guest's controls (the notification's, a headset's, the app's) become requests to the host.
        val builder = MediaSession.Builder(this, JamGuardPlayer(player, services.jam, fader))
            .setBitmapLoader(CacheBitmapLoader(artwork))
            .setCallback(Callback())
        // Tapping the notification opens the app's launcher activity.
        packageManager.getLaunchIntentForPackage(packageName)?.let { intent ->
            builder.setSessionActivity(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        session = builder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    @OptIn(UnstableApi::class)
    override fun onDestroy() {
        main.removeCallbacks(saveSoon)
        main.removeCallbacks(saveWhilePlaying)
        main.removeCallbacks(radioCheck)
        main.removeCallbacks(scrobbleTick)
        saveQueue()
        networkCallback?.let { cb ->
            try {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
            } catch (_: IllegalArgumentException) {
            }
        }
        networkCallback = null
        services.sleepTimer.target = null
        services.onLoudness = null
        services.onJamChanged = null
        session?.player?.let { (it as? JamGuardPlayer)?.wrappedPlayer?.let(services.jam::detach) }
        services.setWaitingForNetwork(false)
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Items from the UI carry only an id and metadata; the stream is resolved when they play. */
    @OptIn(UnstableApi::class)
    private inner class Callback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            // A jam host's own songs are its turn in the jam.
            Futures.immediateFuture(mediaItems.map { services.jam.stampHostAdd(playable(it)) }.toMutableList())

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val items = mediaItems.map(::playable)
            radioJob?.cancel()
            radioPending = null
            mixJob?.cancel()
            // A new queue: nothing in it has played yet.
            played.clear()
            val only = items.singleOrNull()
            if (only != null && only.requestMetadata.extras?.getBoolean(EXTRA_RADIO) == true && !services.jam.guest) startRadio(only.mediaId)
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs))
        }

        /**
         * Play pressed with nothing queued (a headset or Bluetooth button after the app was
         * closed, or the system's media controls): the queue saved last time, where it stopped.
         */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            // A jam guest plays the host's queue, not one from before.
            if (services.jam.guest) {
                result.setException(UnsupportedOperationException("in a jam"))
                return result
            }
            scope.launch {
                // The service may only just have started: its own restore goes first, so the two never mix.
                restored.await()
                main.post {
                    val player = exoPlayer(mediaSession.player)
                    val queue = player?.let(::queueNow)?.takeIf { it.allowed(services.playbackPrefs.hideExplicit.value) }
                    if (player == null || queue == null) {
                        result.setException(UnsupportedOperationException("nothing to resume"))
                        return@post
                    }
                    if (isForPlayback) {
                        // The session sets the items again itself: into an empty player, so the
                        // shuffle order waiting there is the one they get.
                        player.clearMediaItems()
                        readyFor(player, queue)
                    }
                    result.set(MediaSession.MediaItemsWithStartPosition(queue.mediaItems().map(::playable), queue.index, queue.positionMs))
                }
            }
            return result
        }

        private fun playable(item: MediaItem): MediaItem = item.buildUpon().setUri(ChunkedDataSource.uriFor(item.mediaId)).build()
    }

    private fun SavedQueue.mediaItems(): List<MediaItem> = items.map { it.track.toMediaItem(origin = it.origin).withMixed(it.mixed) }

    /** The player itself, behind the one the session hands out ([JamGuardPlayer]). */
    @OptIn(UnstableApi::class)
    private fun exoPlayer(player: Player?): ExoPlayer? = (if (player is JamGuardPlayer) player.wrappedPlayer else player) as? ExoPlayer

    /** Puts the saved queue back, paused where it stopped, unless something was played meanwhile. */
    private fun restoreQueue(player: ExoPlayer) {
        scope.launch {
            val saved = try {
                // Once the settings are read: until then hidden songs only look allowed.
                services.playbackPrefs.loaded.await()
                store.read()?.takeIf { it.allowed(services.playbackPrefs.hideExplicit.value) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            main.post {
                if (saved != null && player.mediaItemCount == 0) {
                    readyFor(player, saved)
                    // Not prepared: nothing loads until Play is pressed.
                    player.setMediaItems(saved.mediaItems(), saved.index, saved.positionMs)
                }
                restored.complete(Unit)
            }
        }
    }

    /**
     * Readies the empty [player] for the songs of [queue], set next: where they were played
     * from, the modes, and the shuffle order they had, so the songs after the current one (and
     * before it) stay where they were.
     */
    @OptIn(UnstableApi::class)
    private fun readyFor(player: ExoPlayer, queue: SavedQueue) {
        services.queueSettings.source.value = queue.source
        queue.shuffleOrder()?.let { player.setShuffleOrder(QueueShuffleOrder.restoring(it)) }
        player.shuffleModeEnabled = queue.shuffle
        player.repeatMode = queue.repeatMode
    }

    /** The queue and the place in it as they are now, or null when it is empty. */
    private fun queueNow(p: Player): SavedQueue? {
        if (p.mediaItemCount == 0) return null
        val items = (0 until p.mediaItemCount).map { i -> p.getMediaItemAt(i).let { SavedItem(it.toTrack(), it.origin, it.mixed) } }
        return SavedQueue(
            items, p.currentMediaItemIndex.coerceAtLeast(0), p.currentPosition.coerceAtLeast(0),
            p.shuffleModeEnabled, p.repeatMode, services.queueSettings.source.value,
            order = if (p.shuffleModeEnabled) QueuePlan.playOrder(PlayerQueue(p)) else null,
        )
    }

    /** Saves the queue and the place in it as they are now (the file is written off the main thread). */
    private fun saveQueue() {
        store.save(queueNow(session?.player ?: return))
    }

    /** Saves the queue a moment after it changes, and every so often while it plays. */
    private inner class Saver : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                main.removeCallbacks(saveSoon)
                main.postDelayed(saveSoon, 500)
            }
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) {
                main.removeCallbacks(saveWhilePlaying)
                if (player.isPlaying) main.postDelayed(saveWhilePlaying, SAVE_EVERY_MS)
            }
        }
    }

    /**
     * Appends the song's radio, so playback goes on after it, unless something else was played
     * meanwhile. When it cannot be fetched (offline), it is asked for again later ([retryRadio]).
     */
    private fun startRadio(seed: String) {
        radioPending = null
        radioTriedAt = android.os.SystemClock.elapsedRealtime()
        radioJob = scope.launch {
            val tracks = try {
                services.api.radio(seed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "no radio for $seed: ${redact(e.toString())}")
                main.post {
                    if (radioQueue(seed)) {
                        radioPending = seed
                        if (session?.player?.isPlaying == true) {
                            main.removeCallbacks(radioCheck)
                            main.postDelayed(radioCheck, RADIO_CHECK_MS)
                        }
                    }
                }
                return@launch
            }
            val banned = services.queueSettings.banned.value
            val clean = services.playbackPrefs.hideExplicit.value
            val items = tracks.filter { it.id != seed && !it.isBannedBy(banned) && !(clean && it.explicit) }.map { it.toMediaItem(origin = Origin.Auto) }
            main.post {
                val p = session?.player ?: return@post
                if (radioQueue(seed)) p.addMediaItems(items)
            }
        }
    }

    /** The queue is still [seed] and songs the person added: anything else played instead means its radio is not wanted. */
    private fun radioQueue(seed: String): Boolean {
        val p = session?.player ?: return false
        return p.mediaItemCount >= 1 && p.getMediaItemAt(0).mediaId == seed &&
            (1 until p.mediaItemCount).all { p.getMediaItemAt(it).origin == Origin.User }
    }

    /**
     * Asks again for a radio that could not be fetched: when the network is back, or ([lazy])
     * as the song nears its end with nothing after it. Never while offline, never more than
     * every [RADIO_RETRY_GAP_MS] for the lazy one, and not for a jam guest (the host's queue plays).
     */
    private fun retryRadio(lazy: Boolean) {
        val seed = radioPending ?: return
        if (services.jam.guest || !online() || radioJob?.isActive == true) return
        if (lazy && android.os.SystemClock.elapsedRealtime() - radioTriedAt < RADIO_RETRY_GAP_MS) return
        if (!radioQueue(seed)) {
            radioPending = null
            return
        }
        startRadio(seed)
    }

    /**
     * Smart shuffle: while shuffling, songs like the one playing are mixed into what is still
     * to come, one after every three ([ShuffleRules.mixSlots]). Not in a jam.
     */
    @OptIn(UnstableApi::class)
    private fun smartMix(player: ExoPlayer) {
        mixJob?.cancel()
        if (!mixable(player)) return
        val seed = player.currentMediaItem?.mediaId ?: return
        mixJob = scope.launch {
            val tracks = try {
                services.api.radio(seed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "nothing to mix in for $seed: ${redact(e.toString())}")
                return@launch
            }
            main.post {
                // Still shuffling the queue this was asked for.
                if (!mixable(player)) return@post
                if (player.currentMediaItem?.mediaId != seed) return@post
                val banned = services.queueSettings.banned.value
                val clean = services.playbackPrefs.hideExplicit.value
                val queued = (0 until player.mediaItemCount).mapTo(HashSet()) { player.getMediaItemAt(it).mediaId }
                val fresh = ShuffleRules.mixable(tracks, { it.id }, queued) { it.isBannedBy(banned) || (clean && it.explicit) }
                val slots = ShuffleRules.mixSlots(upcoming(player).size, fresh.size)
                slots.forEachIndexed { k, after ->
                    // The song it follows in the play order: the queue's own `after`-th, past the k mixed in so far.
                    val before = upcoming(player).getOrNull(after + k - 1) ?: return@forEachIndexed
                    // Put right behind it in the list, which the shuffle order plays right after it.
                    player.addMediaItem(before + 1, fresh[k].toMediaItem(origin = Origin.Context).withMixed(true))
                }
                if (slots.isNotEmpty()) Log.i(TAG, "smart shuffle mixed in ${slots.size} songs")
                logOrder(player, "mixed")
            }
        }
    }

    /**
     * Whether Smart shuffle has something to do: on, shuffling, and nothing mixed into what is
     * to come already (a queue put back at launch keeps its own). Not in a jam, whose queue is
     * everyone's.
     */
    private fun mixable(player: ExoPlayer): Boolean =
        services.playbackPrefs.smartShuffle.value && player.shuffleModeEnabled && !services.jam.active &&
            upcoming(player).none { player.getMediaItemAt(it).mixed }

    /** The list indices of the songs still to come, in the order they will play. */
    @OptIn(UnstableApi::class)
    private fun upcoming(player: ExoPlayer): List<Int> {
        val timeline = player.currentTimeline
        val out = ArrayList<Int>()
        if (timeline.isEmpty) return out
        var i = timeline.getNextWindowIndex(player.currentMediaItemIndex, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < timeline.windowCount) {
            out += i
            i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        }
        return out
    }

    /** Debug builds say what plays next after a shuffle: each song's place in the list, a mixed-in one starred. */
    private fun logOrder(player: ExoPlayer, why: String) {
        if (!BuildConfig.DEBUG) return
        val order = upcoming(player).joinToString(" ") { if (player.getMediaItemAt(it).mixed) "$it*" else "$it" }
        Log.d(TAG, "play order ($why): at ${player.currentMediaItemIndex}, then $order")
    }

    /** Smart shuffle's songs go again once shuffle (or the setting) is switched off: all but the one playing and those already heard. */
    private fun dropMixed(player: ExoPlayer) {
        mixJob?.cancel()
        if (services.jam.guest) return
        val current = player.currentMediaItemIndex
        for (i in player.mediaItemCount - 1 downTo 0) {
            val item = player.getMediaItemAt(i)
            if (item.mixed && i != current && item.mediaId !in played) player.removeMediaItem(i)
        }
    }

    /** Tells the scrobbler where the song is. */
    private fun scrobble(p: Player) {
        val item = p.currentMediaItem ?: return
        val track = item.toTrack()
        val length = p.duration.takeIf { it > 0 } ?: ((track.duration ?: 0) * 1000L)
        services.scrobbler.tick(plays, track, p.currentPosition.coerceAtLeast(0), length, p.playbackParameters.speed)
    }

    /** While in a jam the service stays in the foreground, paused too, so the room is not dropped. */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired || services.jam.active)
    }

    /** The song's volume for normalization, from its loudness once its stream is known. */
    private fun applyGain(player: ExoPlayer) {
        val id = player.currentMediaItem?.mediaId ?: return
        fader.setBase(services.playbackPrefs.normalization.value.gain(services.loudness[id]))
    }

    /**
     * Each song gets its normalized volume, and goes into the history once it really plays (a
     * queue put back at launch does not count until it is played).
     */
    private inner class Sound(private val player: ExoPlayer) : Player.Listener {
        /** The song last put in the history, so a pause and play does not add it again. */
        private var recorded: String? = null

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem == null) return
            applyGain(player)
            recorded = null
            if (player.isPlaying) record()
        }

        override fun onEvents(player: Player, events: Player.Events) {
            // A play being reported is not looked at while paused: say when that may have changed.
            if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                reporter.playbackChanged()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Where another device's play is judged against: the last moment something played here.
            services.playbackPrefs.noteListened(System.currentTimeMillis() / 1000)
            if (isPlaying) record()
            main.removeCallbacks(scrobbleTick)
            if (isPlaying) main.post(scrobbleTick)
        }

        private fun record() {
            val item = player.currentMediaItem ?: return
            if (item.mediaId == recorded) return
            recorded = item.mediaId
            played += item.mediaId
            plays++
            services.history.record(item.toTrack())
            // A new play for the account's history (not a song picked up part way; a jam guest
            // joining the host's song is one wherever it comes in).
            reporter.started(item.mediaId, player.currentPosition.coerceAtLeast(0) / 1000.0, services.jam.playBegan(item.mediaId))
        }
    }

    /**
     * The queue's own rules: shuffling keeps the person's added songs next; with autoplay off,
     * playback stops where the autoplay songs begin; the sleep timer hears about songs ending.
     */
    @OptIn(UnstableApi::class)
    private inner class QueueRules(private val player: ExoPlayer) : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (!shuffleModeEnabled) {
                dropMixed(player)
                return logOrder(player, "in order")
            }
            if (player.mediaItemCount == 0) return
            val count = player.mediaItemCount
            val current = player.currentMediaItemIndex
            val added = (current + 1 until count).takeWhile { player.getMediaItemAt(it).origin == Origin.User }
            // During an album, with the setting on, only tracks not heard yet in this queue are shuffled.
            val unplayedOnly = services.playbackPrefs.shuffleUnplayedAlbums.value &&
                services.queueSettings.source.value?.kind == SourceKind.Album && !services.jam.active
            val heard = if (unplayedOnly) (0 until count).filterTo(HashSet()) { player.getMediaItemAt(it).mediaId in played } else emptySet()
            player.setShuffleOrder(QueueShuffleOrder(ShuffleRules.order(count, current, added, heard, unplayedOnly)))
            logOrder(player, if (unplayedOnly) "shuffled, unplayed only, heard ${heard.sorted()}" else "shuffled")
            smartMix(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || mediaItem == null) return
            if (mediaItem.origin == Origin.Auto && !services.queueSettings.autoplay.value) player.pause()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) services.sleepTimer.songEnded()
        }
    }

    /**
     * A stream that fails is resolved again (a fresh URL, or HLS once files are refused on
     * this network); a song that keeps failing is skipped. The song blamed is the one the
     * error belongs to, which near a song's end can be the next one.
     */
    private inner class Recovery(private val player: ExoPlayer) : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                player.currentMediaItem?.let { retries.remove(it.mediaId) }
                skipped = 0
                netRetries = 0
                waitingForNetwork = false
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val causes = generateSequence(error as Throwable) { it.cause }.take(20).toList()
            val index = failedIndex(error, causes) ?: return
            val id = player.getMediaItemAt(index).mediaId
            // Being offline is not the song's fault: stay on it, paused, and play again once
            // the network is back (or when the person presses play).
            if (isNetworkError(error, causes) || !online() || !player.playWhenReady) {
                // Paused, nothing is skipped either: Play tries the song again.
                Log.w(TAG, "playback stopped (offline or paused) on $id")
                if (index != player.currentMediaItemIndex) player.seekTo(index, 0)
                // Online again but the request still failed (a connection the switch cut): try
                // again shortly, a few times, before waiting for the network to come back.
                if (player.playWhenReady && online() && netRetries < MAX_NET_RETRIES) {
                    netRetries++
                    main.postDelayed({ if (player.playerError != null) player.prepare() }, NET_RETRY_MS)
                    return
                }
                networkStop = isNetworkError(error, causes) || !online()
                waitingForNetwork = true
                player.pause()
                return
            }
            val refused = causes.filterIsInstance<StreamRefused>().firstOrNull()
            val needsAccount = causes.any { it is NeedsAccount }
            Log.w(TAG, "playback error on $id: ${redact(causes.joinToString(" <- ") { it.toString() })}")
            when {
                refused != null -> services.resolver.noteRefusal(refused.videoId, refused.source)
                // Only a real 403 on the HLS stream counts against it, not being offline.
                causes.any { it is HttpDataSource.InvalidResponseCodeException && it.responseCode == 403 } ->
                    services.resolver.noteRefusal(id, Source.VisionOsHls)
            }
            val tries = (retries[id] ?: 0) + 1
            retries[id] = tries
            if (tries <= MAX_RETRIES && !needsAccount) {
                if (index != player.currentMediaItemIndex) player.seekTo(index, 0)
                player.prepare()
                return
            }
            // A jam guest does not skip ahead of the host: it waits on the song for the host's next word.
            if (services.jam.guest) {
                Log.w(TAG, "a jam guest's song would not play: waiting for the host")
                player.pause()
                return
            }
            // A few songs in a row failing means something else is wrong: stop on this one.
            skipped++
            if (skipped >= MAX_SKIPS) {
                Log.w(TAG, "playback stopped after $skipped failed songs in a row")
                skipped = 0
                if (index != player.currentMediaItemIndex) player.seekTo(index, 0)
                player.pause()
                return
            }
            if (index + 1 < player.mediaItemCount) {
                player.seekTo(index + 1, 0)
                player.prepare()
            }
        }

        /** The queue index of the song [error] belongs to: named by our own exceptions, else by the failed period, else the current one. */
        @OptIn(UnstableApi::class)
        private fun failedIndex(error: PlaybackException, causes: List<Throwable>): Int? {
            if (player.mediaItemCount == 0) return null
            val named = causes.filterIsInstance<SongIOException>().firstOrNull()?.videoId
            if (named != null) {
                val current = player.currentMediaItemIndex
                // The same song can be in the queue twice: prefer the current one, then the next ones.
                val order = (current until player.mediaItemCount) + (0 until current)
                order.firstOrNull { player.getMediaItemAt(it).mediaId == named }?.let { return it }
            }
            val period = (error as? ExoPlaybackException)?.mediaPeriodId
            if (period != null) {
                val timeline = player.currentTimeline
                val p = timeline.getIndexOfPeriod(period.periodUid)
                if (p != C.INDEX_UNSET) return timeline.getPeriod(p, Timeline.Period()).windowIndex
            }
            return player.currentMediaItemIndex
        }
    }

    /** Whether some network is up and reaches the internet. */
    private fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /**
     * Tells the UI whether playback is held up by the network: stopped for it and starting again
     * once it is back, or wanting to play but stuck loading with no network.
     */
    private fun publishWaiting() {
        val p = session?.player
        val stalled = p != null && p.playWhenReady && p.playbackState == Player.STATE_BUFFERING && !online()
        services.setWaitingForNetwork((waitingForNetwork && networkStop) || stalled)
    }

    /** Starts the song again when the network comes back after playback stopped for it. */
    private fun watchNetwork(player: ExoPlayer) {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                main.post {
                    // A radio that could not be fetched offline is asked for now.
                    retryRadio(lazy = false)
                    if (!waitingForNetwork) {
                        publishWaiting()
                        return@post
                    }
                    waitingForNetwork = false
                    player.currentMediaItem?.let { retries.remove(it.mediaId) }
                    player.prepare()
                    player.play()
                }
            }

            override fun onLost(network: Network) {
                main.post { publishWaiting() }
            }
        }
        val request = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching { cm.registerNetworkCallback(request, callback) }.onSuccess { networkCallback = callback }
    }

    private companion object {
        const val TAG = "aeri"
        const val MAX_RETRIES = 2
        const val MAX_NET_RETRIES = 5
        const val NET_RETRY_MS = 2000L

        /** How often the place in the song is saved while playing. */
        const val SAVE_EVERY_MS = 15_000L

        /** How often the scrobbler hears where the song is while it plays. */
        const val SCROBBLE_TICK_MS = 1_000L

        /** While a radio is owed: how often to look, how near the end to ask again, and how far apart the asks. */
        const val RADIO_CHECK_MS = 5_000L
        const val RADIO_RETRY_BEFORE_END_MS = 30_000L
        const val RADIO_RETRY_GAP_MS = 30_000L

        /** Songs that may fail one after another before playback stops instead of skipping on. */
        const val MAX_SKIPS = 3

        /**
         * A failure to reach the network at all (no route, no DNS, a timeout, a connection the
         * network change cut), not a refusal: the song stays and plays again once back online.
         */
        fun isNetworkError(error: PlaybackException, causes: List<Throwable>): Boolean =
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                causes.any {
                    it is UnknownHostException || it is ConnectException || it is java.io.InterruptedIOException ||
                        it is NoRouteToHostException || it is javax.net.ssl.SSLException ||
                        (it is java.io.IOException && it.message == "Canceled")
                }

        /** Error text without any URL in it: stream URLs are personal and expire anyway. */
        fun redact(text: String): String = text.replace(Regex("""https?://\S+"""), "<url>")
    }
}
