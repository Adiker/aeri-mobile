package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.Normalization
import io.github.grapedjuice.ytmrs.player.RoomSize
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.player.toTrack
import io.github.grapedjuice.ytmrs.ui.settings.Segmented
import io.github.grapedjuice.ytmrs.ui.settings.Toggle
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt

/** The reverb: how much of it and, once there is any, the room. As Settings and Now Playing's sheet both show it ([ring]: the color it sits on). */
@Composable
internal fun ReverbControls(enabled: Boolean, ring: Color) {
    val sound = YtmServices.get(LocalContext.current).soundPrefs
    val amount by sound.reverb.collectAsState()
    val room by sound.room.collectAsState()
    Column(Modifier.padding(horizontal = 14.dp)) {
        Stepped(
            amount.toFloat(), 0f, 100f, 5f, 0f, enabled, stringResource(R.string.reverb),
            if (amount == 0) stringResource(R.string.off) else stringResource(R.string.percent, amount),
            stringResource(R.string.less_reverb), stringResource(R.string.more_reverb), ring,
        ) { sound.setReverb(it.roundToInt()) }
        if (enabled && amount > 0) {
            Box(Modifier.padding(top = 2.dp, bottom = 12.dp)) {
                Segmented(listOf(stringResource(R.string.room_room), stringResource(R.string.room_hall), stringResource(R.string.room_big_hall)), room.ordinal) {
                    sound.setRoom(RoomSize.entries[it])
                }
            }
        }
    }
}

/** The left/right balance. */
@Composable
internal fun BalanceControl(ring: Color) {
    val sound = YtmServices.get(LocalContext.current).soundPrefs
    val balance by sound.balance.collectAsState()
    Column(Modifier.padding(horizontal = 14.dp)) {
        Stepped(
            balance.toFloat(), -100f, 100f, 5f, 0f, true, stringResource(R.string.balance),
            when {
                balance == 0 -> stringResource(R.string.balance_center)
                balance < 0 -> stringResource(R.string.balance_left, -balance)
                else -> stringResource(R.string.balance_right, balance)
            },
            stringResource(R.string.more_left), stringResource(R.string.more_right), ring,
        ) { sound.setBalance(it.roundToInt()) }
    }
}

/** In a song's info: how far normalization turns it up or down. Nothing while it is off, or before YouTube has said how loud the song is. */
@Composable
internal fun LoudnessInfo(ui: Ui, track: Track) {
    val services = YtmServices.get(LocalContext.current)
    val norm by services.playbackPrefs.normalization.collectAsState()
    val state by ui.player.state.collectAsState()
    val loudness = services.loudness[track.id]
    if (norm == Normalization.Off || (loudness == null && state.mediaId != track.id)) return
    // To a tenth of a dB, as it is shown.
    val tenths = (norm.db(loudness) * 10f).roundToInt()
    val db = NumberFormat.getNumberInstance().format(abs(tenths) / 10.0)
    InfoLabel(stringResource(R.string.normalization))
    Text(
        when {
            tenths > 0 -> stringResource(R.string.turned_up, db)
            tenths < 0 -> stringResource(R.string.turned_down, db)
            loudness == null -> stringResource(R.string.loudness_unknown)
            else -> stringResource(R.string.loudness_level)
        },
        color = Ytm.text, fontSize = 14.5.sp,
    )
}

/** "Remember for this song": the song that plays keeps the sound that is in, and what it is changed to while it plays. */
@Composable
internal fun RememberSong(ui: Ui) {
    val services = YtmServices.get(LocalContext.current)
    val memory = services.soundMemory
    val own by memory.own.collectAsState()
    val inUse by services.playbackPrefs.tempoOn.collectAsState()
    val jam by ui.player.jam.state.collectAsState()
    val queue by ui.player.queue.collectAsState()
    val track = queue.current?.item?.toTrack() ?: return
    Toggle(stringResource(R.string.remember_song), stringResource(R.string.remember_song_detail, track.title), own) { on ->
        if (on) {
            memory.remember(track, tempoInUse = inUse && !jam.active)
        } else {
            val gone = memory.forget(setOf(track.id))
            if (gone.isNotEmpty()) ui.toast(ui.plural(R.plurals.song_sounds_forgotten, 1, 1)) { memory.putBack(gone) }
        }
    }
}
