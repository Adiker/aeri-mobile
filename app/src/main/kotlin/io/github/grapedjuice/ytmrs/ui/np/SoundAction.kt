package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.Tempo
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.player.episode
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.SpeedSheet

/**
 * The song's sound: opens the speed sheet. There while "Speed and effects" is on, or the song that
 * plays is remembered with a sound of its own, which a dot says, or is an episode.
 */
internal val soundAction = NpAction { scene ->
    val ui = scene.ui
    val services = YtmServices.get(LocalContext.current)
    val inUse by services.playbackPrefs.tempoOn.collectAsState()
    val own by services.soundMemory.own.collectAsState()
    val speed by services.playbackPrefs.speed.collectAsState()
    val transpose by services.playbackPrefs.transpose.collectAsState()
    val reverb by services.soundPrefs.reverb.collectAsState()
    val jam by ui.player.jam.state.collectAsState()
    val episode = scene.queue.current?.item?.episode == true
    if (scene.empty || scene.away || !(inUse || own || episode)) return@NpAction null
    val heard = inUse && !jam.active
    NpButton(
        Icons.Gauge, if (heard && speed != 1f) Tempo.times(speed) else stringResource(R.string.set_sound),
        on = heard && (Tempo.changed(speed, transpose) || reverb > 0), dot = if (own) stringResource(R.string.own_sound) else null,
    ) { ui.openSheet { SpeedSheet(ui) } }
}
