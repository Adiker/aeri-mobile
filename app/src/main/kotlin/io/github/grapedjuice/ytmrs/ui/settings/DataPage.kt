package io.github.grapedjuice.ytmrs.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.ConfirmAsk
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.SheetButton
import io.github.grapedjuice.ytmrs.ui.pluralString
import java.text.NumberFormat

/** Settings › Your data. */
internal val dataSection = SettingsSection(
    page = SettingsPage.Data,
    group = R.string.grp_app,
    icon = Icons.History,
    title = R.string.set_data,
    detail = { stringResource(R.string.set_data_detail) },
    words = "listening history plays keep clear private",
) { DataPage(it) }

@Composable
private fun DataPage(model: AppModel) {
    Column {
        HistoryGroup(model)
    }
}

/** Keep listening history, and what is kept so far. */
@Composable
private fun HistoryGroup(model: AppModel) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val listening = model.services.listening
    val keep by listening.keep.collectAsState()
    val changes by listening.changes.collectAsState()
    var kept by remember { mutableStateOf<Pair<Int, Long>?>(null) }
    LaunchedEffect(changes) { kept = listening.plays().size to listening.bytes() }
    Group(stringResource(R.string.listening_history)) {
        Toggle(stringResource(R.string.keep_history), stringResource(R.string.keep_history_detail), keep) { listening.setKeep(it) }
        Divider()
        val k = kept
        val detail = if (k == null) "…" else {
            pluralString(R.plurals.plays_count, k.first, NumberFormat.getIntegerInstance().format(k.first)) + " · " + Formatter.formatShortFileSize(context, k.second)
        }
        Opt(stringResource(R.string.history_data), detail) {
            val recent by model.services.history.tracks.collectAsState()
            SheetButton(stringResource(R.string.clear_history), filled = false, enabled = (k?.first ?: 0) > 0 || recent.isNotEmpty()) {
                ui.ask(
                    ConfirmAsk(ui.string(R.string.history_clear_title), ui.string(R.string.history_clear_body), ui.string(R.string.clear_history)) {
                        listening.clear()
                        ui.toast(ui.string(R.string.toast_history_cleared))
                    },
                )
            }
        }
    }
}
