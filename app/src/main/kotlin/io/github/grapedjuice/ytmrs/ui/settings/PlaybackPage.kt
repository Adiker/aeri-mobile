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
import io.github.grapedjuice.ytmrs.player.Normalization
import io.github.grapedjuice.ytmrs.player.Quality
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.Choice
import io.github.grapedjuice.ytmrs.ui.ChoiceMenu
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.SpeedControls
import io.github.grapedjuice.ytmrs.ui.Ytm

/** Settings › Playback. */
internal val playbackSection = SettingsSection(
    page = SettingsPage.Playback,
    group = R.string.grp_listening,
    icon = Icons.CirclePlay,
    title = R.string.set_playback,
    detail = { stringResource(R.string.set_playback_detail) },
    words = "audio quality high premium 256 data saver mobile data normalization volume skip silence fade pause autoplay queue pick up other devices resume open equalizer bands bass mids treble frequency preset clipping speed pitch transpose semitones shuffle unplayed album smart notification lock screen buttons like repeat radio close played songs cache space data clear",
) { PlaybackPage(it) }

/** The quality choices, best first. */
internal val QUALITY_ORDER = listOf(Quality.High, Quality.Standard, Quality.Saver)

@Composable
internal fun qualityLabel(q: Quality): String = stringResource(
    when (q) {
        Quality.High -> R.string.quality_high
        Quality.Standard -> R.string.quality_standard
        Quality.Saver -> R.string.quality_saver
    },
)

@Composable
private fun PlaybackPage(model: AppModel) {
    val prefs = model.services.playbackPrefs
    val ui = LocalUi.current
    val quality by prefs.quality.collectAsState()
    val norm by prefs.normalization.collectAsState()
    val silence by prefs.skipSilence.collectAsState()
    val autoplay by ui.player.autoplay.collectAsState()
    val mobile by prefs.mobileQuality.collectAsState()
    val fade by prefs.fadeWhenPausing.collectAsState()
    val pickUp by prefs.pickUpQueue.collectAsState()
    val resume by prefs.resumeOnOpen.collectAsState()
    val skipOnDislike by prefs.skipOnDislike.collectAsState()
    val eqOn by prefs.eqOn.collectAsState()
    val eqGains by prefs.eqGains.collectAsState()
    val unplayed by prefs.shuffleUnplayedAlbums.collectAsState()
    val smart by prefs.smartShuffle.collectAsState()
    val labels = QUALITY_ORDER.map { it to qualityLabel(it) }.toMap()
    Column {
        Group(stringResource(R.string.grp_sound)) {
            Opt(stringResource(R.string.audio_quality), stringResource(R.string.audio_quality_detail)) {
                Segmented(QUALITY_ORDER.map { qualityLabel(it) }, QUALITY_ORDER.indexOf(quality)) { prefs.setQuality(QUALITY_ORDER[it]) }
            }
            Divider()
            NavRow(Icons.Sliders, stringResource(R.string.audio_quality_mobile), mobile?.let { qualityLabel(it) } ?: stringResource(R.string.quality_same_as_wifi)) {
                val options = listOf<Quality?>(null) + QUALITY_ORDER
                ui.openChoice(
                    ChoiceMenu(
                        ui.string(R.string.audio_quality_mobile),
                        options.map { q -> Choice(q?.let { labels.getValue(it) } ?: ui.string(R.string.quality_same_as_wifi), null, q == mobile) },
                    ) { prefs.setMobileQuality(options[it]) },
                )
            }
            Divider()
            Opt(stringResource(R.string.normalization), stringResource(R.string.normalization_detail)) {
                Segmented(listOf(stringResource(R.string.off), stringResource(R.string.norm_normal), stringResource(R.string.norm_quiet)), norm.ordinal) { prefs.setNormalization(Normalization.entries[it]) }
            }
            Divider()
            Toggle(stringResource(R.string.skip_silence), stringResource(R.string.skip_silence_detail), silence) { prefs.setSkipSilence(it) }
            Divider()
            Toggle(stringResource(R.string.fade_when_pausing), stringResource(R.string.fade_when_pausing_detail), fade) { prefs.setFadeWhenPausing(it) }
            Divider()
            NavRow(Icons.Sliders, stringResource(R.string.equalizer), if (eqOn) eqPresetName(eqGains) else stringResource(R.string.off)) {
                ui.go(Route.Settings(SettingsPage.Equalizer))
            }
        }
        SpeedGroup(model)
        Group(stringResource(R.string.grp_queue)) {
            Toggle(stringResource(R.string.autoplay), stringResource(R.string.autoplay_note), autoplay) { ui.player.setAutoplay(it) }
            Divider()
            Toggle(stringResource(R.string.pick_up_queue), stringResource(R.string.pick_up_queue_detail), pickUp) { prefs.setPickUpQueue(it) }
            Divider()
            Toggle(stringResource(R.string.resume_on_open), stringResource(R.string.resume_on_open_detail), resume) { prefs.setResumeOnOpen(it) }
            Divider()
            Toggle(stringResource(R.string.skip_on_dislike), stringResource(R.string.skip_on_dislike_detail), skipOnDislike) { prefs.setSkipOnDislike(it) }
            Divider()
            Toggle(stringResource(R.string.shuffle_unplayed_albums), stringResource(R.string.shuffle_unplayed_albums_detail), unplayed) { prefs.setShuffleUnplayedAlbums(it) }
            Divider()
            Toggle(stringResource(R.string.smart_shuffle), stringResource(R.string.smart_shuffle_detail), smart) { prefs.setSmartShuffle(it) }
        }
        NotificationGroup(model)
        PlayedSongsGroup(model)
    }
}

/** Settings › Playback's "Speed and effects" group. */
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
        Spacer(Modifier.height(12.dp))
        SpeedControls(enabled, Ytm.surface)
        Text(
            stringResource(R.string.transpose_detail), color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        )
        Divider()
        Toggle(stringResource(R.string.keep_pitch), stringResource(R.string.keep_pitch_detail), keep, enabled = enabled) { prefs.setKeepPitch(it) }
    }
}
