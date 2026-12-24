package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.Crossfeed
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.BalanceControl
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.ReverbControls
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.SpeedControls
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.pluralString

/** Settings › Sound. */
internal val soundSection = SettingsSection(
    page = SettingsPage.Sound,
    group = R.string.grp_listening,
    icon = Icons.Sliders,
    title = R.string.set_sound,
    detail = { stringResource(R.string.set_sound_detail) },
    words = "equalizer bands bass mids treble frequency preset headphone model autoeq clipping speed pitch transpose semitones reverb room hall echo headphones crossfeed mono one ear earbud balance left right remember songs own night quiet compressor output speaker bluetooth wired",
) { SoundPage(it) }

@Composable
private fun SoundPage(model: AppModel) {
    val ui = LocalUi.current
    val prefs = model.services.playbackPrefs
    val eqOn by prefs.eqOn.collectAsState()
    val eqGains by prefs.eqGains.collectAsState()
    val night by model.services.soundPrefs.night.collectAsState()
    Column {
        Group(stringResource(R.string.equalizer)) {
            NavRow(Icons.Sliders, stringResource(R.string.equalizer), if (eqOn) eqPresetName(eqGains) else stringResource(R.string.off)) {
                ui.go(Route.Settings(SettingsPage.Equalizer))
            }
            Divider()
            Toggle(stringResource(R.string.night), stringResource(R.string.night_detail), night) { model.services.soundPrefs.setNight(it) }
        }
        SpeedGroup(model)
        HeadphonesGroup(model)
        SongsGroup(model)
    }
}

/** The songs that play with a sound of their own. */
@Composable
private fun SongsGroup(model: AppModel) {
    val ui = LocalUi.current
    val songs by model.services.soundMemory.songs.collectAsState()
    Group(stringResource(R.string.grp_song_sounds)) {
        NavRow(
            Icons.Gauge, stringResource(R.string.remembered_songs),
            if (songs.isEmpty()) stringResource(R.string.remembered_songs_detail) else pluralString(R.plurals.songs_remembered, songs.size, songs.size),
        ) { ui.go(Route.Settings(SettingsPage.SongSounds)) }
    }
}

/** "Speed and effects": the switch, the speed, the transpose and the reverb. */
@Composable
private fun SpeedGroup(model: AppModel) {
    val ui = LocalUi.current
    val prefs = model.services.playbackPrefs
    val on by prefs.tempoOn.collectAsState()
    val keep by prefs.keepPitch.collectAsState()
    val jam by ui.player.jam.state.collectAsState()
    val enabled = on && !jam.active
    Group(stringResource(R.string.grp_speed)) {
        Toggle(stringResource(R.string.speed_and_effects), stringResource(R.string.speed_and_effects_detail), on) { prefs.setTempoOn(it) }
        if (jam.active) {
            Text(stringResource(R.string.speed_jam_note), color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp))
        }
        Divider()
        Column(Modifier.found(stringResource(R.string.speed)).found(stringResource(R.string.transpose))) {
            Spacer(Modifier.height(12.dp))
            SpeedControls(enabled, Ytm.surface)
            Detail(stringResource(R.string.transpose_detail), enabled)
        }
        Divider()
        Toggle(stringResource(R.string.keep_pitch), stringResource(R.string.keep_pitch_detail), keep, enabled = enabled) { prefs.setKeepPitch(it) }
        Divider()
        Column(Modifier.found(stringResource(R.string.reverb))) {
            Spacer(Modifier.height(12.dp))
            ReverbControls(enabled, Ytm.surface)
            Detail(stringResource(R.string.reverb_detail), enabled)
        }
    }
}

/** A control's words, under it. */
@Composable
private fun Detail(text: String, enabled: Boolean) {
    Text(
        text, color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f },
    )
}

/** What each ear gets: crossfeed, mono and the balance. */
@Composable
private fun HeadphonesGroup(model: AppModel) {
    val sound = model.services.soundPrefs
    val crossfeed by sound.crossfeed.collectAsState()
    val mono by sound.mono.collectAsState()
    Group(stringResource(R.string.grp_headphones)) {
        Opt(stringResource(R.string.crossfeed), stringResource(R.string.crossfeed_detail)) {
            Segmented(
                listOf(stringResource(R.string.off), stringResource(R.string.crossfeed_light), stringResource(R.string.crossfeed_medium), stringResource(R.string.crossfeed_strong)),
                crossfeed.ordinal,
            ) { sound.setCrossfeed(Crossfeed.entries[it]) }
        }
        Divider()
        Toggle(stringResource(R.string.mono_audio), stringResource(R.string.mono_audio_detail), mono) { sound.setMono(it) }
        Divider()
        Column(Modifier.found(stringResource(R.string.balance))) {
            Spacer(Modifier.height(12.dp))
            BalanceControl(Ytm.surface)
            Detail(stringResource(R.string.balance_detail), enabled = true)
        }
    }
}
