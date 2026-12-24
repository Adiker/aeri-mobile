package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.grapedjuice.ytmrs.BuildConfig
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.Tab
import io.github.grapedjuice.ytmrs.ui.openInBrowser

/** Settings › About. */
internal val aboutSection = SettingsSection(
    page = SettingsPage.About,
    group = R.string.grp_app,
    icon = Icons.Info,
    title = R.string.set_about,
    detail = { aboutDetail(it) },
    words = "version license source github update updates check automatic download wifi test builds nightly skip what's new install",
) { AboutPage(it) }

/** The version, or the update there is. */
@Composable
private fun aboutDetail(model: AppModel): String {
    val update by model.services.updates.state.collectAsState()
    return updateLine(LocalUi.current, update)
        ?: stringResource(R.string.set_about_detail, BuildConfig.VERSION_NAME)
}

@Composable
private fun AboutPage(model: AppModel) {
    val context = LocalContext.current
    val ui = LocalUi.current
    Column {
        Group(stringResource(R.string.app_name)) {
            NavRow(Icons.Info, stringResource(R.string.version), BuildConfig.VERSION_NAME, chevron = false) {}
            Divider()
            NavRow(Icons.Shield, stringResource(R.string.license), stringResource(R.string.license_name), chevron = false) {}
            Divider()
            NavRow(Icons.Code, stringResource(R.string.source_code), REPO.removePrefix("https://"), trailing = Icons.External) {
                openInBrowser(context, REPO)
            }
            Divider()
            NavRow(Icons.CirclePlay, stringResource(R.string.steps_again), stringResource(R.string.steps_again_detail), chevron = false) {
                model.firstSteps.start()
                ui.nav.select(Tab.Home)
            }
        }
        Note(stringResource(R.string.about_note))
        UpdatesGroup(model)
    }
}

/** This app's own code. */
private const val REPO = "https://github.com/grapedjuice/aeri-mobile"
