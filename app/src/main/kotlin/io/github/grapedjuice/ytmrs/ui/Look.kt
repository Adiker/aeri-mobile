package io.github.grapedjuice.ytmrs.ui

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.edit
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.themes.BuiltInThemes
import io.github.grapedjuice.ytmrs.player.themes.ThemeAccent
import io.github.grapedjuice.ytmrs.player.themes.ThemeAlign
import io.github.grapedjuice.ytmrs.player.themes.ThemeFile
import io.github.grapedjuice.ytmrs.player.themes.ThemeMode
import io.github.grapedjuice.ytmrs.player.themes.ThemePages
import io.github.grapedjuice.ytmrs.player.themes.ThemePaint
import io.github.grapedjuice.ytmrs.player.themes.ThemeShape
import io.github.grapedjuice.ytmrs.player.themes.Themes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Dark or light pages: as the phone is set, or one of them always. */
enum class LookMode { System, Light, Dark, Black }

/** How round everything is, times what the theme says. */
enum class Rounding(val times: Float) { Square(0f), Small(0.5f), Standard(1f), Round(1.35f) }

/** How big text is, times the phone's own font size. */
enum class TextSize(val times: Float) { Small(0.9f), Standard(1f), Large(1.15f) }

/** What is behind the pages and Now Playing: the theme's own ([kind] is null), or one picked in its place. */
enum class LookBackground(val kind: BackdropKind?) {
    Theme(null), Fade(BackdropKind.Fade), Cover(BackdropKind.Cover), Plain(BackdropKind.Plain), Drifting(BackdropKind.Lights);

    companion object {
        /** The one saved as [name]. "Lights" was the design's own background until the fade was, so who picked that has the fade now. */
        fun saved(name: String?): LookBackground = if (name == "Lights") Fade else entries.firstOrNull { it.name == name } ?: Theme
    }
}

/** Where the accent comes from, when it isn't the theme's own. */
sealed interface AccentChoice {
    data object Cover : AccentChoice
    data class Fixed(val rgb: Int) : AccentChoice
}

/** Everything Settings › Theme and Appearance set. As it is here, the app looks as designed. */
data class Look(
    val mode: LookMode = LookMode.Dark,
    val theme: ThemeFile = BuiltInThemes.aeri,
    /** Null is the theme's own. */
    val accent: AccentChoice? = null,
    val rounding: Rounding = Rounding.Standard,
    val text: TextSize = TextSize.Standard,
    val background: LookBackground = LookBackground.Theme,
    /** "Theme motion": the blurred cover flows and a record turns while music plays. Off until it is picked, whatever a theme asks for. */
    val moves: Boolean = false,
    val dimBright: Boolean = false,
    val hideCovers: Boolean = false,
)

/** The accents to pick from when it is one color everywhere. */
val FixedAccents = listOf(0xFF3048, 0xFFB347, 0x3FD49A, 0x4FA8FF, 0x9B6BFF, 0xFF5C8A)

/**
 * The saved [Look], and the changes to it. A theme that is updated while in use changes on the
 * screen at once; one that is removed gives way to the app's own.
 */
class LookPrefs(context: Context, private val themes: Themes) {
    private val app = context.applicationContext
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + disk)
    private val prefs by lazy { app.getSharedPreferences("look", Context.MODE_PRIVATE) }

    private val _look = MutableStateFlow<Look?>(null)

    /** How the app looks, or null until it is read: a few ms, in which nothing is drawn. */
    val look: StateFlow<Look?> = _look.asStateFlow()

    init {
        scope.launch {
            // Whatever a restored backup put in there, the app opens.
            publish(try { read() } catch (_: ClassCastException) { Look() })
            themes.installed.collect { all -> if (all != null) follow(all) }
        }
    }

    private suspend fun read(): Look {
        val id = BuiltInThemes.current(prefs.getString(THEME, null) ?: BuiltInThemes.DEFAULT)
        return Look(
            mode = pick(MODE, LookMode.entries) ?: LookMode.Dark,
            theme = BuiltInThemes.all.firstOrNull { it.id == id } ?: themes.load().firstOrNull { it.id == id } ?: BuiltInThemes.aeri,
            accent = when (val a = prefs.getString(ACCENT, null)) {
                null -> null
                COVER -> AccentChoice.Cover
                else -> ThemeFile.rgb(a)?.let { AccentChoice.Fixed(it) }
            },
            rounding = pick(ROUNDING, Rounding.entries) ?: Rounding.Standard,
            text = pick(TEXT, TextSize.entries) ?: TextSize.Standard,
            background = LookBackground.saved(prefs.getString(BACKGROUND, null)),
            moves = prefs.getBoolean(MOVES, false),
            dimBright = prefs.getBoolean(DIM_BRIGHT, false),
            hideCovers = prefs.getBoolean(HIDE_COVERS, false),
        )
    }

    fun setMode(mode: LookMode) = change { it.copy(mode = mode) }

    /** Puts [theme] to use with its own accent and background; the mode, corners and text size stay as picked. */
    fun use(theme: ThemeFile) = change { it.copy(theme = theme, accent = null, background = LookBackground.Theme) }

    fun setAccent(accent: AccentChoice?) = change { it.copy(accent = accent) }

    fun setRounding(rounding: Rounding) = change { it.copy(rounding = rounding) }

    fun setText(size: TextSize) = change { it.copy(text = size) }

    fun setBackground(background: LookBackground) = change { it.copy(background = background) }

    fun setMoves(on: Boolean) = change { it.copy(moves = on) }

    fun setDimBright(on: Boolean) = change { it.copy(dimBright = on) }

    fun setHideCovers(on: Boolean) = change { it.copy(hideCovers = on) }

    /** The installed themes changed: the one in use may be a new version, or gone. */
    private fun follow(all: List<ThemeFile>) {
        val now = _look.value?.theme ?: return
        if (BuiltInThemes.has(now.id)) return
        val theme = all.firstOrNull { it.id == now.id }
        if (theme == null) use(BuiltInThemes.aeri) else if (theme != now) change { it.copy(theme = theme) }
    }

    private fun change(to: (Look) -> Look) {
        val next = to(_look.value ?: return)
        publish(next)
        scope.launch { save(next) }
    }

    private fun publish(look: Look) {
        uiFont = fontOf(look.theme)
        _look.value = look
    }

    private fun save(look: Look) = prefs.edit {
        putString(MODE, look.mode.name)
        putString(THEME, look.theme.id)
        when (val a = look.accent) {
            null -> remove(ACCENT)
            AccentChoice.Cover -> putString(ACCENT, COVER)
            is AccentChoice.Fixed -> putString(ACCENT, hex(a.rgb))
        }
        putString(ROUNDING, look.rounding.name)
        putString(TEXT, look.text.name)
        putString(BACKGROUND, look.background.name)
        putBoolean(MOVES, look.moves)
        putBoolean(DIM_BRIGHT, look.dimBright)
        putBoolean(HIDE_COVERS, look.hideCovers)
    }

    private fun <E : Enum<E>> pick(key: String, all: List<E>): E? = prefs.getString(key, null)?.let { name -> all.firstOrNull { it.name == name } }

    private companion object {
        const val MODE = "mode"
        const val THEME = "theme"
        const val ACCENT = "accent"
        const val COVER = "cover"
        const val ROUNDING = "rounding"
        const val TEXT = "text"
        const val BACKGROUND = "background"
        const val MOVES = "theme_motion"
        const val DIM_BRIGHT = "dim_bright"
        const val HIDE_COVERS = "hide_covers"
    }
}

/** "#rrggbb". */
internal fun hex(rgb: Int): String = "#%06x".format(java.util.Locale.ROOT, rgb and 0xFFFFFF)

internal fun opaque(rgb: Int): Color = Color(rgb or (0xFF shl 24))

/** What the app draws with for [look], on a phone that is dark by itself or not ([systemDark]). */
internal fun specOf(look: Look, systemDark: Boolean): ThemeSpec {
    val tone = when (look.mode) {
        LookMode.System -> if (systemDark) Tone.Dark else Tone.Light
        LookMode.Light -> Tone.Light
        LookMode.Dark -> Tone.Dark
        LookMode.Black -> Tone.Black
    }
    // The app's own theme is the design as it is, not a reading of the computer's file for it.
    val own = if (look.theme.id == BuiltInThemes.DEFAULT) ThemeSpec() else themeSpec(look.theme)
    return own.copy(
        tone = tone,
        accent = when (val a = look.accent) {
            null -> own.accent
            AccentChoice.Cover -> null
            is AccentChoice.Fixed -> opaque(a.rgb)
        },
        // Themes are made for dark pages: on light and black ones, only their shapes, type and accent count.
        colors = if (tone == Tone.Dark) own.colors else FixedColors(),
        nowPlaying = if (tone == Tone.Light) own.nowPlaying.copy(seek = own.nowPlaying.seek.copy(color = null)) else own.nowPlaying,
        corners = own.corners * look.rounding.times,
        pages = look.background.kind ?: own.pages,
        player = look.background.kind ?: own.player,
        moves = look.moves,
        dimBright = look.dimBright,
    )
}

/**
 * A theme's file as the phone takes it: what the file leaves out keeps the design's own value.
 * Its sizes are for a computer's window, so corners grow a little here.
 */
private fun themeSpec(t: ThemeFile): ThemeSpec {
    val bg = t.background
    val app = t.app
    // Left out, what is behind the pages stays the design's; the player's is always the file's.
    val pages = when (app.pages) {
        null -> BackdropKind.Fade
        ThemePages.Same -> kindOf(bg.mode)
        ThemePages.StillCover -> BackdropKind.Cover
        ThemePages.Accent -> BackdropKind.Accent
        ThemePages.Solid -> BackdropKind.Plain
    }
    // Behind the pages the cover is calmer, and only moves when they have the player's own background.
    val calm = app.pages == ThemePages.Same && bg.mode != ThemeMode.StillCover
    // A corner of r on the computer as a share of the design's, so many times as big here and no bigger than most (dp).
    fun round(r: Float?, times: Float, most: Float, design: Float) = if (r == null) 1f else (r * times).coerceAtMost(most) / design
    return ThemeSpec(
        accent = (t.accent as? ThemeAccent.Fixed)?.let { opaque(it.rgb) },
        colors = FixedColors(
            bg = (bg.solid ?: SOLID.takeIf { pages == BackdropKind.Plain || pages == BackdropKind.Accent || bg.mode == ThemeMode.Solid })?.let(::opaque),
            text = app.textColor.color(),
            dim = app.textDim.color(),
            menu = app.menuColor.color(),
            mini = t.bar.color.color(),
            player = (app.playerSolid ?: bg.solid ?: SOLID).let(::opaque),
            sung = t.sung.color(),
        ),
        corners = Corners(
            card = round(app.cardRadius, 1.5f, 24f, 20f),
            cover = t.cover.radiusShare?.let { (it * COVER_SIDE).coerceAtMost(40f) / 24f } ?: round(t.cover.radius, 2f, 40f, 24f),
            thumb = round(app.thumbRadius, 1.5f, 16f, 12f),
            panel = round(app.panelRadius, 1.5f, 32f, 24f),
            sheet = round(app.panelRadius, 1.5f, 32f, 28f),
            bar = round(t.bar.radius, 1f, 40f, 24f),
            button = round(app.searchRadius, 1f, 21f, 21f),
        ),
        font = fontOf(t),
        pages = pages,
        player = kindOf(bg.mode),
        pagesCover = CoverLook(
            warp = if (calm) bg.intensity * 0.9f else 0f,
            speed = bg.speed.coerceAtMost(FASTEST),
            zoom = (app.pageScale ?: if (calm) bg.scale - 0.08f else bg.scale).coerceAtLeast(0.5f),
            saturation = app.pageSaturation ?: if (calm) bg.saturation * 0.9f else bg.saturation,
            contrast = app.pageContrast,
            level = app.pageDim ?: bg.pageDim,
            moreBlur = bg.blurPasses - USUAL_BLUR,
        ),
        playerCover = CoverLook(
            warp = if (bg.mode == ThemeMode.StillCover) 0f else bg.intensity,
            speed = bg.speed.coerceAtMost(FASTEST),
            zoom = bg.scale,
            saturation = bg.saturation,
            contrast = bg.contrast,
            // Over a second cover, the number says how much of the first one there is; the rest is the second.
            level = bg.playerDim + (bg.layer?.let { (1f - bg.playerDim).coerceAtLeast(0f) * it.opacity * (it.brightness ?: 1f) } ?: 0f),
            autoDim = bg.autoDim,
            autoDimFrom = bg.autoDimFrom,
            moreBlur = bg.blurPasses - USUAL_BLUR,
        ),
        shade = bg.scrimGradient ?: ((0.6f * bg.scrim).coerceAtMost(0.95f) to (1.4f * bg.scrim).coerceAtMost(0.95f)),
        wash = (0.18f * (app.pageDim ?: bg.pageDim) / 0.5f).coerceAtMost(0.4f),
        nowPlaying = playerLook(t),
    )
}

/** Now Playing as [t] has it, in sizes for a phone. */
private fun playerLook(t: ThemeFile): PlayerLook {
    val bar = t.bar
    // A line a finger can still find; the corners a file leaves out are as round as the design's.
    val height = bar.progressPx?.coerceIn(3f, 8f) ?: 12f
    return PlayerLook(
        round = t.cover.shape == ThemeShape.Record || t.cover.shape == ThemeShape.Circle,
        turnSecs = if (t.cover.shape == ThemeShape.Record) t.cover.spinSecs.coerceAtLeast(4f) else 0f,
        grooves = t.cover.shape == ThemeShape.Record && t.cover.recordDetails,
        size = t.cover.size?.coerceIn(0.7f, 1f) ?: 1f,
        titleAt = when (t.title.align) {
            null, ThemeAlign.Left -> TitleAt.Start
            ThemeAlign.Center -> TitleAt.Center
            ThemeAlign.Right -> TitleAt.End
        },
        title = t.title.titlePx?.let { (it * 24f / 28f).coerceIn(18f, 30f) } ?: 24f,
        artist = t.title.artistPx?.let { (it * 15.5f / 17f).coerceIn(13f, 20f) } ?: 15.5f,
        seek = SeekLook(
            height = height,
            radius = (bar.progressRadius ?: height).coerceAtMost(height / 2f),
            color = bar.progressColor.color(),
            track = bar.progressTrack?.coerceIn(0.1f, 0.5f),
            knob = bar.progressThumb != false,
        ),
    )
}

private fun kindOf(mode: ThemeMode): BackdropKind = when (mode) {
    ThemeMode.Warped, ThemeMode.StillCover, ThemeMode.FullBleed -> BackdropKind.Cover
    ThemeMode.AccentGradient -> BackdropKind.Accent
    ThemeMode.Solid -> BackdropKind.Plain
}

/** The fastest a blurred cover flows, however fast a theme has it in a computer's window. */
private const val FASTEST = 4f

/** How often a theme file has the cover blurred when it doesn't say. */
private const val USUAL_BLUR = 6

/** The flat color of a theme that asks for one without saying which, as on the computer. */
private const val SOLID = 0x030303

/** About how wide the cover is on Now Playing, in dp, for corners given as a share of it. */
private const val COVER_SIDE = 342f

/** A color a theme sets itself; "the accent" isn't one, and reads as left out. */
private fun ThemePaint?.color(): Color? = (this as? ThemePaint.Rgb)?.let { opaque(it.rgb) }

private val Figtree by lazy {
    FontFamily(
        Font(R.font.figtree_regular, FontWeight.Normal), Font(R.font.figtree_medium, FontWeight.Medium),
        Font(R.font.figtree_semibold, FontWeight.SemiBold), Font(R.font.figtree_extrabold, FontWeight.ExtraBold),
    )
}

private val GoogleSansFlex by lazy {
    FontFamily(
        Font(R.font.google_sans_flex_regular, FontWeight.Normal), Font(R.font.google_sans_flex_medium, FontWeight.Medium),
        Font(R.font.google_sans_flex_semibold, FontWeight.SemiBold), Font(R.font.google_sans_flex_bold, FontWeight.Bold),
    )
}

/** The type a theme asks for, of the two the app has; null, the phone's own, for any other. */
internal fun fontOf(t: ThemeFile): FontFamily? = when (t.app.font?.lowercase()?.filterNot { it.isWhitespace() }) {
    "figtree", "spotifymixuititle", "spotifymix", "circular" -> Figtree
    "googlesansflex", "googlesans" -> GoogleSansFlex
    else -> null
}
