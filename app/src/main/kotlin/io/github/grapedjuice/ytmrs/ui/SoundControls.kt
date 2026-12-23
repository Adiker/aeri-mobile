package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.RoomSize
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.ui.settings.Segmented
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
