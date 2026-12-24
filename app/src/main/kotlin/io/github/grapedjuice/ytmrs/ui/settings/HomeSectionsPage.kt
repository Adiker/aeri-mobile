package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.IconButton
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.Load
import io.github.grapedjuice.ytmrs.ui.LocalContentFilter
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.Switch
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.home.HomeIcons
import io.github.grapedjuice.ytmrs.ui.home.HomeLayout
import io.github.grapedjuice.ytmrs.ui.home.HomeParts
import io.github.grapedjuice.ytmrs.ui.home.TopSongs
import io.github.grapedjuice.ytmrs.ui.home.move
import io.github.grapedjuice.ytmrs.ui.tight

/** Home's sections, opened from Settings › Content and from Home itself. */
internal val homeSectionsSection = SettingsSection(
    page = SettingsPage.HomeSections,
    group = null,
    icon = Icons.Home,
    title = R.string.home_sections,
) { HomeSectionsPage(it) }

@Composable
private fun HomeSectionsPage(model: AppModel) {
    val ui = LocalUi.current
    val prefs = model.library.home
    val setup by prefs.setup.collectAsState()
    val home by model.home.collectAsState()
    val own by model.ownRows.own.collectAsState()
    val top by model.topSongs.top.collectAsState()
    val library by model.library.remote.collectAsState()
    val player by ui.player.state.collectAsState()
    val filter = LocalContentFilter.current
    val page = (home as? Load.Ready)?.value
    val loaded = player.mediaId != null
    val parts = remember(page, own, top, library.artists, setup, filter, loaded) {
        val followed: List<Card> = (library.artists as? Load.Ready)?.value.orEmpty()
        val main = page?.chips?.none { it.selected } ?: true
        val all = HomeParts.of(page?.let { HomeLayout(filter.home(it)) }, main, setup, own.by(filter), if (main) top.by(filter) else TopSongs(), followed, loaded) { ui.string(it) }
        HomeParts.arranged(all, setup.order)
    }
    val shown = parts.filterNot { setup.hides(it.name) }
    Column {
        Group(stringResource(R.string.sections_now)) {
            if (parts.isEmpty()) Text(stringResource(R.string.sections_none), color = Ytm.dim, fontSize = 13.5.sp, modifier = Modifier.padding(14.dp))
            parts.forEachIndexed { i, p ->
                key(p.key) {
                    if (i > 0) Divider()
                    val at = shown.indexOf(p)
                    SectionRow(
                        p.title, on = at >= 0, up = at > 0, down = at in 0 until shown.lastIndex,
                        onMove = { by -> prefs.move(parts, p, by) },
                        onShow = { prefs.hide(p.name, p.title, !it) },
                    )
                }
            }
        }
        // Hidden ones YouTube Music isn't sending today.
        val gone = setup.hidden.filter { h -> parts.none { it.name == h.first } }
        if (gone.isNotEmpty()) {
            Group(stringResource(R.string.sections_hidden)) {
                gone.forEachIndexed { i, (name, title) ->
                    if (i > 0) Divider()
                    Toggle(title, null, false) { prefs.hide(name, title, false) }
                }
            }
        }
        Note(stringResource(R.string.sections_note))
        if (setup.hidden.isNotEmpty() || setup.order.isNotEmpty()) {
            Group(stringResource(R.string.nav_home)) {
                NavRow(Icons.Refresh, stringResource(R.string.sections_reset), stringResource(R.string.sections_reset_detail), chevron = false) {
                    val before = setup
                    prefs.reset()
                    ui.toast(ui.string(R.string.toast_sections_reset), { prefs.replace(before) })
                }
            }
        }
    }
}

/** A section: its title, buttons that move it one place, and a switch that shows it. */
@Composable
private fun SectionRow(title: String, on: Boolean, up: Boolean, down: Boolean, onMove: (Int) -> Unit, onShow: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, color = if (on) Ytm.text else Ytm.dim, style = tight(15.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 6.dp),
        )
        IconButton(HomeIcons.Up, stringResource(R.string.move_up_name, title), { onMove(-1) }, iconSize = 18.dp, enabled = up)
        IconButton(HomeIcons.Down, stringResource(R.string.move_down_name, title), { onMove(1) }, iconSize = 18.dp, enabled = down)
        Switch(on, title) { onShow(it) }
    }
}
