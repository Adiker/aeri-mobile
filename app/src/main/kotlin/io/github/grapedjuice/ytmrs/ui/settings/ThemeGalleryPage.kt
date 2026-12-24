package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.themes.ThemeCard
import io.github.grapedjuice.ytmrs.player.themes.ThemeSite
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.Bone
import io.github.grapedjuice.ytmrs.ui.BusyRing
import io.github.grapedjuice.ytmrs.ui.CoverColors
import io.github.grapedjuice.ytmrs.ui.EmptyPage
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LineBones
import io.github.grapedjuice.ytmrs.ui.LocalLook
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.Look
import io.github.grapedjuice.ytmrs.ui.LookBackground
import io.github.grapedjuice.ytmrs.ui.NothingFound
import io.github.grapedjuice.ytmrs.ui.Palette
import io.github.grapedjuice.ytmrs.ui.PanelBones
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.SheetButton
import io.github.grapedjuice.ytmrs.ui.Skeleton
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.openInBrowser
import io.github.grapedjuice.ytmrs.ui.reason
import io.github.grapedjuice.ytmrs.ui.rememberCoverColors
import io.github.grapedjuice.ytmrs.ui.specOf
import io.github.grapedjuice.ytmrs.ui.tight
import java.text.NumberFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Settings › Theme › Browse themes. */
internal val themeGallerySection = SettingsSection(
    page = SettingsPage.ThemeGallery,
    group = null,
    icon = PaletteIcon,
    title = R.string.browse_themes,
) { ThemeGalleryPage(it) }

/** The themes people share on the theme site, the most downloaded first, and a search in all of them. The site is asked when this opens. */
@Composable
private fun ThemeGalleryPage(model: AppModel) {
    val ui = LocalUi.current
    val look = LocalLook.current
    val scope = rememberCoroutineScope()
    val themes = model.themes
    val store = themes.store
    val find = rememberTextFieldState()
    val list by store.gallery.collectAsState()
    val installed by model.services.themes.installed.collectAsState()
    val updates by remember(store) { store.updates }.collectAsState(emptyList())
    val busy by themes.busy.collectAsState()
    var tries by remember { mutableIntStateOf(0) }
    val query = find.text.toString().trim()
    val tried = remember { intArrayOf(0) }
    LaunchedEffect(query, tries) {
        // Not at every key while someone types.
        if (query.isNotEmpty()) delay(300)
        val again = tries != tried[0]
        tried[0] = tries
        store.show(query, again)
    }
    // Newer versions show on the cards here; the question about them is the daily one's.
    LaunchedEffect(Unit) {
        model.services.themes.load()
        store.check(every = CHECK_MS)
    }
    val state by ui.player.state.collectAsState()
    val cover = rememberCoverColors(state.artworkUri).first
    val art = rememberSmallCover(state.artworkUri)
    Column {
        SearchBox(find, R.string.search_themes)
        val failed = list.failed
        when {
            list.cards.isEmpty() && failed != null ->
                EmptyPage(PaletteIcon, stringResource(R.string.themes_failed), stringResource(reason(failed)), action = stringResource(R.string.retry)) { tries++ }
            list.cards.isEmpty() && (list.loading || list.query != query) -> ThemesSkeleton()
            list.cards.isEmpty() && query.isNotEmpty() -> NothingFound(stringResource(R.string.themes_no_match)) { find.clearText() }
            list.cards.isEmpty() -> EmptyPage(PaletteIcon, stringResource(R.string.themes_none), action = stringResource(R.string.retry)) { tries++ }
            else -> Group(stringResource(if (list.query.isEmpty()) R.string.grp_top_themes else R.string.grp_found_themes)) {
                list.cards.forEachIndexed { i, card ->
                    if (i > 0) Divider()
                    val has = installed?.firstOrNull { it.id == card.slug }
                    val update = updates.firstOrNull { it.theme.id == card.slug }
                    GalleryRow(card, look, cover, art) {
                        when {
                            card.slug in busy -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { BusyRing(Ytm.dim, 20.dp) }
                            update != null -> SheetButton(stringResource(R.string.theme_update), filled = true, enabled = true) { themes.update(listOf(update)) }
                            has == null -> SheetButton(stringResource(R.string.theme_install_do), filled = true, enabled = true) { themes.install(card.slug) }
                            has.id == look.theme.id -> Text(stringResource(R.string.theme_in_use), color = Ytm.dim, style = tight(13.sp, FontWeight.SemiBold), modifier = Modifier.padding(horizontal = 10.dp))
                            else -> SheetButton(stringResource(R.string.theme_use), filled = false, enabled = true) { themes.use(has) }
                        }
                    }
                }
                if (failed != null) {
                    Divider()
                    NavRow(Icons.Refresh, stringResource(R.string.retry), stringResource(reason(failed)), chevron = false) { tries++ }
                } else if (list.more) {
                    Divider()
                    if (list.loading) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.Center) { BusyRing(Ytm.dim, 20.dp) }
                    } else {
                        NavRow(Icons.ChevronDown, stringResource(R.string.show_more_themes), null, chevron = false) { scope.launch { store.more() } }
                    }
                }
            }
        }
        Group(stringResource(R.string.grp_theme_site)) {
            NavRow(Icons.External, stringResource(R.string.open_theme_site), stringResource(R.string.open_theme_site_detail), chevron = false) {
                if (!openInBrowser(ui.context, ThemeSite.GALLERY)) ui.toast(ui.string(R.string.theme_no_browser))
            }
        }
    }
}

/** The first themes while the site answers: the app drawn small, and the lines beside it. */
@Composable
private fun ThemesSkeleton() = Skeleton {
    PanelBones(titled = true) {
        repeat(4) { i ->
            Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Bone(Modifier.width(58.dp).aspectRatio(9f / 16f), Ytm.corners.thumb(10))
                Spacer(Modifier.width(12.dp))
                LineBones(i, Modifier.weight(1f))
            }
        }
    }
}

/** A theme on the site: the app drawn small in it, its name, who made it and how often it was downloaded. */
@Composable
private fun GalleryRow(card: ThemeCard, look: Look, cover: CoverColors?, art: ImageBitmap?, button: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 10.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        val theme = card.theme
        if (theme == null) {
            Box(Modifier.width(58.dp).aspectRatio(9f / 16f).clip(Ytm.corners.thumb(10)).background(Ytm.placeholder), contentAlignment = Alignment.Center) {
                Icon(PaletteIcon, contentDescription = null, tint = Ytm.faint, modifier = Modifier.size(22.dp))
            }
        } else {
            val dark = isSystemInDarkTheme()
            val spec = remember(theme, look, dark) { specOf(look.copy(theme = theme, accent = null, background = LookBackground.Theme), dark) }
            val tokens = remember(cover, spec) { Palette.tokens(cover, spec) }
            SmallPhone(tokens, spec, art, Modifier.width(58.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(card.name, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (card.owner.isNotEmpty()) Text(stringResource(R.string.theme_by, card.owner), color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (card.blurb.isNotEmpty()) Text(card.blurb, color = Ytm.dim, fontSize = 12.sp, lineHeight = 1.3.em, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            Text(
                pluralStringResource(R.plurals.theme_downloads, card.downloads.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), NumberFormat.getIntegerInstance().format(card.downloads)),
                color = Ytm.faint, fontSize = 12.sp, lineHeight = 1.35.em, modifier = Modifier.padding(top = 3.dp),
            )
        }
        button()
    }
}

/** How old the versions may be when the page opens. */
private const val CHECK_MS = 10 * 60 * 1000L
