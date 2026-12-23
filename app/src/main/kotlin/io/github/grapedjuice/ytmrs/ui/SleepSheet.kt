package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.Sleep

/** The sleep timer: Off, 5, 15 or 30 minutes, an hour, or the end of the song. */
@Composable
internal fun SleepOptions(ui: Ui) {
    val sleep by ui.player.sleep.collectAsState()
    val player = ui.player
    Column(Modifier.padding(bottom = sheetBottom())) {
        SheetTitle(stringResource(R.string.sleep_timer))
        fun pick(label: String, act: () -> Unit) {
            act()
            ui.closeSheet()
            ui.toast(label)
        }
        SleepRow(stringResource(R.string.off), sleep == Sleep.Off) { pick(ui.string(R.string.toast_sleep_off)) { player.sleepOff() } }
        listOf(5, 15, 30, 60).forEach { m ->
            val on = (sleep as? Sleep.After)?.minutes == m
            SleepRow(if (m == 60) stringResource(R.string.sleep_one_hour) else pluralStringResource(R.plurals.sleep_minutes, m, m), on) { pick(ui.plural(R.plurals.toast_sleep_minutes, m, m)) { player.sleepAfter(m) } }
        }
        SleepRow(stringResource(R.string.sleep_end_of_song), sleep == Sleep.EndOfSong) { pick(ui.string(R.string.toast_sleep_end)) { player.sleepAtEndOfSong() } }
    }
}

@Composable
private fun SleepRow(label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = onClick).padding(horizontal = 20.dp)
            .semantics { stateDescription = if (on) label else "" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Moon, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = Ytm.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (on) Icon(Icons.Check, contentDescription = null, tint = Ytm.accent, modifier = Modifier.size(22.dp))
    }
}
