package io.github.grapedjuice.ytmrs.player

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** How songs sound, from the settings: each song's normalized volume, skipped silence, and speed and pitch. */
@OptIn(UnstableApi::class)
internal class Sound(private val services: YtmServices, private val main: Handler, private val fader: PauseFader) : PlaybackPart, Player.Listener {
    private lateinit var player: ExoPlayer

    override fun attach(player: ExoPlayer, scope: CoroutineScope) {
        this.player = player
        player.addListener(this)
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
        // Called on the playback thread as a song resolves: read the player on its own thread.
        services.onLoudness = { id -> main.post { if (player.currentMediaItem?.mediaId == id) applyGain(player) } }
    }

    override fun detach() {
        services.onLoudness = null
        player.removeListener(this)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (mediaItem != null) applyGain(player)
    }

    /** The song's volume for normalization, from its loudness once its stream is known. */
    private fun applyGain(player: ExoPlayer) {
        val id = player.currentMediaItem?.mediaId ?: return
        fader.setBase(services.playbackPrefs.normalization.value.gain(services.loudness[id]))
    }
}
