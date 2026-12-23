package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.grapedjuice.ytmrs.BuildConfig
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.UpdateState
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.openInBrowser

/** Settings › About. */
internal val aboutSection = SettingsSection(
    page = SettingsPage.About,
    group = R.string.grp_app,
    icon = Icons.Info,
    title = R.string.set_about,
    detail = { aboutDetail(it) },
    words = "version license source github update updates check automatic download",
) { AboutPage(it) }

/** The version, or the update there is. */
@Composable
private fun aboutDetail(model: AppModel): String {
    val update by model.services.updates.state.collectAsState()
    return (update as? UpdateState.Available)?.let { stringResource(R.string.update_available, it.update.version) }
        ?: stringResource(R.string.set_about_detail, BuildConfig.VERSION_NAME)
}

@Composable
private fun AboutPage(model: AppModel) {
    val context = LocalContext.current
    Column {
        Group(stringResource(R.string.app_name)) {
            NavRow(Icons.Info, stringResource(R.string.version), BuildConfig.VERSION_NAME, chevron = false) {}
            Divider()
            NavRow(Icons.Shield, stringResource(R.string.license), stringResource(R.string.license_name), chevron = false) {}
            Divider()
            NavRow(Icons.Code, stringResource(R.string.source_code), REPO.removePrefix("https://"), trailing = Icons.External) {
                openInBrowser(context, REPO)
            }
        }
        Note(stringResource(R.string.about_note))
        UpdatesGroup(model)
    }
}

private const val REPO = "https://github.com/grapedjuice/ytm-rs"
