package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.UpdateState
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.SheetButton
import io.github.grapedjuice.ytmrs.ui.openInBrowser
import io.github.grapedjuice.ytmrs.ui.pluralString

/** Settings › About's Updates group: where the check stands, Check now, and Automatic updates. */
@Composable
internal fun UpdatesGroup(model: AppModel) {
    val updates = model.services.updates
    val context = LocalContext.current
    val state by updates.state.collectAsState()
    val auto by updates.auto.collectAsState()
    Group(stringResource(R.string.grp_updates)) {
        val s = state
        val status = when (s) {
            UpdateState.Idle -> null
            UpdateState.Checking -> stringResource(R.string.checking_for_updates)
            UpdateState.UpToDate -> stringResource(R.string.up_to_date, updates.version)
            is UpdateState.Available -> stringResource(R.string.update_available, s.update.version)
            is UpdateState.Limited -> pluralString(R.plurals.update_rate_limited, s.minutes, s.minutes)
            is UpdateState.Failed -> stringResource(if (s.offline) R.string.update_failed_offline else R.string.update_failed)
        }
        Service(stringResource(R.string.check_for_updates), status ?: stringResource(R.string.version_is, updates.version)) {
            if (s is UpdateState.Available) {
                SheetButton(stringResource(R.string.download), filled = true, enabled = true) { openInBrowser(context, s.update.url) }
            } else {
                SheetButton(stringResource(R.string.check_now), filled = false, enabled = s != UpdateState.Checking) { updates.check() }
            }
        }
        Divider()
        Toggle(stringResource(R.string.automatic_updates), stringResource(R.string.automatic_updates_detail), auto) { updates.setAuto(it) }
    }
}
