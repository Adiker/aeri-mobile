package io.github.grapedjuice.ytmrs.ui.settings

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.themes.BuiltInThemes
import io.github.grapedjuice.ytmrs.player.themes.ThemeFile
import io.github.grapedjuice.ytmrs.player.themes.ThemeSite
import io.github.grapedjuice.ytmrs.player.themes.ThemeUpdate
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.BusyRing
import io.github.grapedjuice.ytmrs.ui.Choice
import io.github.grapedjuice.ytmrs.ui.ChoiceMenu
import io.github.grapedjuice.ytmrs.ui.ConfirmAsk
import io.github.grapedjuice.ytmrs.ui.IconButton
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.Look
import io.github.grapedjuice.ytmrs.ui.Sheet
import io.github.grapedjuice.ytmrs.ui.ThemesModel
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import kotlinx.coroutines.flow.first

/** The themes that didn't come with the app: who made each, and its menu to update or remove it. */
@Composable
internal fun InstalledThemes(all: List<ThemeFile>, look: Look, themes: ThemesModel, ui: Ui) {
    val updates by remember(themes) { themes.store.updates }.collectAsState(emptyList())
    val busy by themes.busy.collectAsState()
    Group(stringResource(R.string.grp_installed)) {
        all.forEachIndexed { i, t ->
            if (i > 0) Divider()
            val update = updates.firstOrNull { it.theme.id == t.id }
            val maker = t.creators.firstOrNull()?.let { stringResource(R.string.theme_by, it) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Radio(t.name, if (update != null) stringResource(R.string.theme_update_out) else maker, look.theme.id == t.id, enabled = true) { themes.use(t) }
                }
                if (t.id in busy) {
                    Box(Modifier.padding(end = 4.dp).size(44.dp), contentAlignment = Alignment.Center) { BusyRing(Ytm.dim, 20.dp) }
                } else {
                    IconButton(Icons.MoreV, stringResource(R.string.theme_more, t.name), { ui.openChoice(menu(ui, themes, t, update)) }, modifier = Modifier.padding(end = 4.dp))
                }
            }
        }
        if (updates.size > 1) {
            Divider()
            NavRow(Icons.Refresh, stringResource(R.string.theme_update_all), null, chevron = false) { themes.update(updates) }
        }
    }
}

private fun menu(ui: Ui, themes: ThemesModel, theme: ThemeFile, update: ThemeUpdate?): ChoiceMenu {
    val rows = buildList {
        if (update != null) add(Choice(ui.string(R.string.theme_update), update.version.changelog.ifEmpty { null }) to { themes.update(listOf(update)) })
        add(Choice(ui.string(R.string.remove)) to { themes.remove(theme) })
    }
    return ChoiceMenu(theme.name, rows.map { it.first }) { rows[it].second() }
}

/** Opens the phone's file picker for a theme's file. */
@Composable
internal fun rememberThemeFile(model: AppModel, ui: Ui): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) model.themes.installFile(uri) }
    return {
        try {
            // File managers give .json many types, so every file can be picked; what is no theme says so.
            launcher.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            ui.toast(ui.string(R.string.lyrics_no_file_picker))
        }
    }
}

/** Asks about a theme a link is to, and about newer versions of the installed ones, once no other sheet is up. */
@Composable
internal fun ThemeQuestions(themes: ThemesModel, ui: Ui) {
    LaunchedEffect(Unit) {
        themes.link.collect { id ->
            if (id == null) return@collect
            themes.link.value = null
            ui.ask(linkQuestion(ui, themes, id))
        }
    }
    LaunchedEffect(Unit) {
        themes.offer.collect { all ->
            if (all.isEmpty()) return@collect
            snapshotFlow { ui.sheet == Sheet.None && ui.over == Sheet.None }.first { it }
            themes.offer.value = emptyList()
            ui.ask(updateQuestion(ui, themes, all))
            themes.store.saw(all)
        }
    }
}

private suspend fun linkQuestion(ui: Ui, themes: ThemesModel, id: String): ConfirmAsk {
    val built = BuiltInThemes.all.firstOrNull { it.id == BuiltInThemes.current(id) }
    if (built != null) {
        return ConfirmAsk(ui.string(R.string.theme_switch), ui.string(R.string.theme_switch_body, built.name), ui.string(R.string.theme_switch_do)) { themes.use(built) }
    }
    val had = themes.installed().firstOrNull { it.id == id }
    val body = ui.string(R.string.theme_install_body, id) + if (had != null) " " + ui.string(R.string.theme_install_replaces, ThemeSite.shown(had.name, 60)) else ""
    return ConfirmAsk(ui.string(R.string.theme_install), body, ui.string(R.string.theme_install_do)) { themes.install(id) }
}

private fun updateQuestion(ui: Ui, themes: ThemesModel, all: List<ThemeUpdate>): ConfirmAsk {
    val one = all.singleOrNull()
    if (one == null) {
        val names = all.joinToString("\n") { ThemeSite.shown(it.theme.name, 60) }
        return ConfirmAsk(ui.string(R.string.themes_update_title, all.size), ui.string(R.string.themes_update_body) + "\n\n" + names, ui.string(R.string.theme_update_all)) { themes.update(all) }
    }
    val news = one.version.changelog
    val body = ui.string(R.string.theme_update_body) + if (news.isNotEmpty()) "\n\n" + ui.string(R.string.theme_whats_new, news) else ""
    return ConfirmAsk(ui.string(R.string.theme_update_title, ThemeSite.shown(one.theme.name, 60)), body, ui.string(R.string.theme_update)) { themes.update(all) }
}
