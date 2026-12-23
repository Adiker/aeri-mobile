package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.themes.BuiltInThemes
import io.github.grapedjuice.ytmrs.player.themes.ThemeAccent
import io.github.grapedjuice.ytmrs.player.themes.ThemeFile
import io.github.grapedjuice.ytmrs.ui.AccentChoice
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.CoverColors
import io.github.grapedjuice.ytmrs.ui.FixedAccents
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalHideCovers
import io.github.grapedjuice.ytmrs.ui.LocalLook
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.Look
import io.github.grapedjuice.ytmrs.ui.LookBackground
import io.github.grapedjuice.ytmrs.ui.LookMode
import io.github.grapedjuice.ytmrs.ui.LookPrefs
import io.github.grapedjuice.ytmrs.ui.Palette
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.ThemeSpec
import io.github.grapedjuice.ytmrs.ui.Tokens
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.drawPageStill
import io.github.grapedjuice.ytmrs.ui.drawWash
import io.github.grapedjuice.ytmrs.ui.glowAt
import io.github.grapedjuice.ytmrs.ui.icon
import io.github.grapedjuice.ytmrs.ui.minTouchTarget
import io.github.grapedjuice.ytmrs.ui.rememberPageBlur
import io.github.grapedjuice.ytmrs.ui.opaque
import io.github.grapedjuice.ytmrs.ui.rememberCoverColors
import io.github.grapedjuice.ytmrs.ui.specOf
import io.github.grapedjuice.ytmrs.ui.tight
import kotlin.math.roundToInt

internal val PaletteIcon = icon(
    "palette",
    "M12 22a10 10 0 1 1 10-11 5 5 0 0 1-5 5h-2.2a1.75 1.75 0 0 0-1.4 2.8l.3 .4a1.75 1.75 0 0 1-1.7 2.8z",
    "M13.5 6.5h.01", "M17.5 10.5h.01", "M6.5 12.5h.01", "M8.5 7.5h.01",
)

/** Settings › Theme. */
internal val themeSection = SettingsSection(
    page = SettingsPage.Theme,
    group = R.string.grp_look,
    icon = PaletteIcon,
    title = R.string.set_theme,
    detail = { it.look.look.collectAsState().value?.theme?.name.orEmpty() },
    words = "themes preset colors color source mode system light dark black amoled accent album art",
) { ThemePage(it) }

/** Light or dark, where the accent comes from, and the themes, each drawn small as the app would look in it. */
@Composable
private fun ThemePage(model: AppModel) {
    val ui = LocalUi.current
    val prefs = model.look
    val look = LocalLook.current
    val themes = model.services.themes
    val installed by themes.installed.collectAsState()
    LaunchedEffect(Unit) { themes.load() }
    Column {
        Group(stringResource(R.string.grp_colors)) {
            Opt(stringResource(R.string.look_mode), stringResource(R.string.look_mode_detail)) {
                Segmented(
                    listOf(R.string.look_mode_system, R.string.look_mode_light, R.string.look_mode_dark, R.string.look_mode_black).map { stringResource(it) },
                    look.mode.ordinal,
                ) { prefs.setMode(LookMode.entries[it]) }
            }
            Divider()
            ColorSource(look, prefs)
        }
        Group(stringResource(R.string.grp_themes)) {
            ThemeGrid(BuiltInThemes.all + installed.orEmpty(), look) { prefs.use(it) }
            Divider()
            NavRow(PaletteIcon, stringResource(R.string.browse_themes), stringResource(R.string.browse_themes_detail)) { ui.go(Route.Settings(SettingsPage.ThemeGallery)) }
            Divider()
            NavRow(Icons.Download, stringResource(R.string.import_theme), stringResource(R.string.import_theme_detail), chevron = false, onClick = rememberThemeFile(model, ui))
        }
        installed?.takeIf { it.isNotEmpty() }?.let { InstalledThemes(it, look, model.themes, ui) }
        Note(stringResource(R.string.themes_note))
    }
}

/** The theme's own accent (when it has one), the playing cover's, or one of six for everything. */
@Composable
private fun ColorSource(look: Look, prefs: LookPrefs) {
    val own = look.theme.accent is ThemeAccent.Fixed
    Opt(stringResource(R.string.color_source), stringResource(R.string.color_source_detail)) {}
    if (own) {
        Radio(stringResource(R.string.color_theme), stringResource(R.string.color_theme_detail, look.theme.name), look.accent == null, enabled = true) { prefs.setAccent(null) }
    }
    Radio(stringResource(R.string.color_cover), stringResource(R.string.color_cover_detail), look.accent == AccentChoice.Cover || (look.accent == null && !own), enabled = true) {
        prefs.setAccent(if (own) AccentChoice.Cover else null)
    }
    val fixed = (look.accent as? AccentChoice.Fixed)?.rgb
    Radio(stringResource(R.string.color_fixed), stringResource(R.string.color_fixed_detail), fixed != null, enabled = true) {
        if (fixed == null) prefs.setAccent(AccentChoice.Fixed(FixedAccents.first()))
    }
    Row(Modifier.padding(start = 46.dp, end = 12.dp, top = 2.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FixedAccents.forEachIndexed { i, rgb ->
            val on = rgb == fixed
            val label = stringResource(AccentNames[i])
            Box(
                Modifier.size(36.dp).minTouchTarget().semantics { contentDescription = label }
                    .selectable(on, interactionSource = null, indication = null, role = Role.RadioButton) { prefs.setAccent(AccentChoice.Fixed(rgb)) },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(if (on) 26.dp else 32.dp).background(opaque(rgb), CircleShape))
                if (on) Box(Modifier.size(36.dp).border(2.dp, Ytm.text, CircleShape))
            }
        }
    }
}

private val AccentNames = listOf(R.string.accent_red, R.string.accent_orange, R.string.accent_green, R.string.accent_blue, R.string.accent_purple, R.string.accent_pink)

/** The themes three to a row, each as the app would look in it with the song that is playing. */
@Composable
private fun ThemeGrid(all: List<ThemeFile>, look: Look, onPick: (ThemeFile) -> Unit) {
    val state by LocalUi.current.player.state.collectAsState()
    val cover = rememberCoverColors(state.artworkUri).first
    val art = rememberSmallCover(state.artworkUri)
    Column(Modifier.padding(horizontal = 10.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in all.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (t in row) ThemeCard(t, look, cover, art, Modifier.weight(1f)) { onPick(t) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ThemeCard(theme: ThemeFile, look: Look, cover: CoverColors?, art: ImageBitmap?, modifier: Modifier, onClick: () -> Unit) {
    val on = theme.id == look.theme.id
    val shape = Ytm.corners.panel(16)
    val dark = isSystemInDarkTheme()
    val spec = remember(theme, look, dark) { specOf(look.copy(theme = theme, accent = null, background = LookBackground.Theme), dark) }
    val tokens = remember(cover, spec) { Palette.tokens(cover, spec) }
    Column(
        modifier.clip(shape).border(1.5.dp, if (on) Ytm.accent else Color.Transparent, shape)
            .selectable(on, role = Role.RadioButton, onClick = onClick).padding(horizontal = 2.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SmallPhone(tokens, spec, art, Modifier.widthIn(max = 70.dp).fillMaxWidth())
        Spacer(Modifier.height(7.dp))
        Text(
            theme.name, color = if (on) Ytm.text else Ytm.dim, style = tight(11.5.sp, FontWeight.SemiBold), textAlign = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** The app drawn small in [t]'s colors and [spec]'s corners: Home with [art] on top, the mini player and the tabs. */
@Composable
internal fun SmallPhone(t: Tokens, spec: ThemeSpec, art: ImageBitmap?, modifier: Modifier = Modifier) {
    val blur = rememberPageBlur(art, spec)
    Canvas(modifier.aspectRatio(9f / 16f)) {
        val w = size.width
        val h = size.height
        // The design's own size for this picture is 70 wide.
        val k = w / 70f
        val frame = CornerRadius(10f * k)
        fun box(x: Float, y: Float, bw: Float, bh: Float, r: Float, draw: DrawScope.(Rect) -> Unit) {
            val rect = Rect(Offset(x, y), Size(bw, bh))
            clipPath(Path().apply { addRoundRect(RoundRect(rect, CornerRadius(minOf(r, bh / 2f)))) }) { draw(rect) }
        }
        fun fill(x: Float, y: Float, bw: Float, bh: Float, r: Float, color: Color) = box(x, y, bw, bh, r) { drawRect(color, it.topLeft, it.size) }
        fun cover(x: Float, y: Float, bw: Float, bh: Float, r: Float) = box(x, y, bw, bh, r) { to ->
            if (art == null) {
                drawRect(Brush.linearGradient(listOf(t.accent, t.accent.copy(alpha = 0.35f)), start = to.topLeft, end = to.bottomRight), to.topLeft, to.size)
            } else {
                // The middle of the cover, as wide as fits.
                val side = minOf(art.width / to.width, art.height / to.height)
                val sw = (to.width * side).roundToInt().coerceIn(1, art.width)
                val sh = (to.height * side).roundToInt().coerceIn(1, art.height)
                drawImage(
                    art, IntOffset((art.width - sw) / 2, (art.height - sh) / 2), IntSize(sw, sh),
                    IntOffset(to.left.roundToInt(), to.top.roundToInt()), IntSize(to.width.roundToInt().coerceAtLeast(1), to.height.roundToInt().coerceAtLeast(1)),
                )
            }
        }
        val card = maxOf(1.5f, 28f * spec.corners.card / 5f) * k
        val tile = maxOf(1f, 20f * spec.corners.card / 6f) * k
        val bar = maxOf(1.5f, 24f * spec.corners.bar / 5f) * k
        clipPath(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), frame)) }) {
            drawRect(t.bg)
            drawWash(t.wash)
            if (blur != null) drawPageStill(blur)
            if (t.glow1.alpha > 0f) {
                glowAt(Offset.Zero, 0.95f * w, 0.4f * h, t.glow1.copy(alpha = (t.glow1.alpha * 1.5f).coerceAtMost(1f)))
                glowAt(Offset(w, 0.55f * h), 0.85f * w, 0.35f * h, t.glow2.copy(alpha = (t.glow2.alpha * 1.4f).coerceAtMost(1f)))
            }
        }
        cover(0.09f * w, 0.1f * h, 0.74f * w, 0.31f * h, card)
        fill(0.87f * w, 0.1f * h, 0.13f * w, 0.31f * h, card, t.placeholder)
        fill(0.64f * w, 0.3f * h, 0.14f * w, 0.14f * w, 0.045f * w, t.accent)
        val gap = 3f * k
        val side = (0.82f * w - 2f * gap) / 3f
        for (i in 0 until 3) fill(0.09f * w + i * (side + gap), 0.46f * h, side, side, tile, t.placeholder)
        val barH = 0.085f * h
        val barY = 0.85f * h - barH
        fill(0.06f * w, barY, 0.88f * w, barH, bar, t.miniBg)
        cover(0.09f * w, barY + 0.2f * barH, 0.6f * barH, 0.6f * barH, bar * 0.6f)
        fill(0.91f * w - 0.5f * barH, barY + 0.25f * barH, 0.5f * barH, 0.5f * barH, 0.16f * barH, t.accent)
        val navH = 0.08f * h
        val navY = 0.965f * h - navH
        fill(0.2f * w, navY, 0.6f * w, navH, navH * spec.corners.bar, t.navBg)
        fill(0.242f * w, navY + 0.16f * navH, 0.252f * w, 0.68f * navH, navH * spec.corners.bar, t.navSel)
        drawRoundRect(Color.Gray.copy(alpha = 0.3f), Offset(0.5f, 0.5f), Size(w - 1f, h - 1f), frame, style = Stroke(1f))
    }
}

/** The cover small, to draw; null while it loads, with none and with covers hidden. */
@Composable
internal fun rememberSmallCover(url: String?): ImageBitmap? {
    val context = LocalContext.current
    val hidden = LocalHideCovers.current
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, hidden) {
        val request = if (url == null || hidden) null else ImageRequest.Builder(context).data(url).size(200).allowHardware(false).build()
        image = request?.let { SingletonImageLoader.get(context).execute(it) as? SuccessResult }?.image?.toBitmap()?.asImageBitmap()
    }
    return image
}
