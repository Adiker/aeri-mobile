package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What the pages are: dark, light, or dark on pure black (for screens that turn black pixels off). */
enum class Tone { Dark, Light, Black }

/** What is drawn behind the pages, and behind Now Playing. */
enum class BackdropKind {
    /** The design's own: a little of the cover's color at the top, fading straight down into the page's. It stands still. */
    Fade,

    /** Soft lights in the cover's colors that drift while music plays. */
    Lights,

    /** One flat color. */
    Plain,

    /** The playing cover, blurred into its colors. It moves only when [ThemeSpec.moves]. With no cover, the fade. */
    Cover,

    /** The accent coming in from the top of the pages, and one flat color with some of it behind Now Playing. */
    Accent,
}

/** How the blurred cover looks behind something ([BackdropKind.Cover]), in a theme file's own numbers. */
@Immutable
data class CoverLook(
    /** How far the cover is pushed out of shape; 0 leaves it as it is, and it never moves. */
    val warp: Float = 1f,
    /** How fast it flows, where it does. */
    val speed: Float = 1f,
    val zoom: Float = 1.2f,
    val saturation: Float = 1.5f,
    val contrast: Float = 1f,
    /** How bright, before what [CoverBlur] takes off so the text reads. */
    val level: Float = 0.6f,
    /** How much of that a white cover loses, and how bright a cover has to be to lose any. */
    val autoDim: Float = 0f,
    val autoDimFrom: Float = 0f,
    /** Blurred this many times more than usual. */
    val moreBlur: Int = 0,
)

/** Colors a theme sets itself, for dark pages. What it leaves out (null) is made from the cover, as usual. */
@Immutable
data class FixedColors(
    val bg: Color? = null,
    val text: Color? = null,
    val dim: Color? = null,
    val menu: Color? = null,
    val mini: Color? = null,
    /** Behind Now Playing, when that is [BackdropKind.Plain] or [BackdropKind.Accent]. */
    val player: Color? = null,
    /** Sung lyrics. */
    val sung: Color? = null,
)

/**
 * How round each kind of thing is, against the design: 1 is as designed, 0 is square. The
 * screens keep the design's own numbers and ask for them here: `Ytm.corners.thumb(12)`.
 */
@Immutable
data class Corners(
    /** Pictures on cards and tiles, and the big picture on Search. */
    val card: Float = 1f,
    /** The cover on Now Playing and at the top of an album or playlist. */
    val cover: Float = 1f,
    /** Small covers in rows, and the shape a pressed row or link shows. */
    val thumb: Float = 1f,
    /** Groups in Settings, boxes, choices side by side, toasts. */
    val panel: Float = 1f,
    /** The top of a sheet. */
    val sheet: Float = 1f,
    /** The mini player and the bar with the tabs. */
    val bar: Float = 1f,
    /** Buttons, chips and fields. */
    val button: Float = 1f,
) {
    fun card(r: Int): RoundedCornerShape = RoundedCornerShape((r * card).dp)
    fun cover(r: Int): RoundedCornerShape = RoundedCornerShape((r * cover).dp)
    fun thumb(r: Int): RoundedCornerShape = RoundedCornerShape((r * thumb).dp)
    fun panel(r: Int): RoundedCornerShape = RoundedCornerShape((r * panel).dp)
    fun bar(r: Int): RoundedCornerShape = RoundedCornerShape((r * bar).dp)
    fun button(r: Int): RoundedCornerShape = RoundedCornerShape((r * button).dp)
    fun button(r: Dp): RoundedCornerShape = RoundedCornerShape(r * button)

    /** A sheet's shape: round at the top only. */
    fun sheet(r: Int): RoundedCornerShape = (r * sheet).dp.let { RoundedCornerShape(topStart = it, topEnd = it) }

    /** What a card with a picture shows while pressed: as round as the picture at its top, nearly square under it. */
    fun cardPress(r: Int): RoundedCornerShape =
        (r * card).dp.let { RoundedCornerShape(it, it, minOf(4f, r * card).dp, minOf(4f, r * card).dp) }

    /** All of it [k] times as round. */
    operator fun times(k: Float): Corners =
        if (k == 1f) this else Corners(card * k, cover * k, thumb * k, panel * k, sheet * k, bar * k, button * k)
}

/** Where Now Playing's title and artist stand. */
enum class TitleAt { Start, Center, End }

/** The seek bar, on Now Playing and under the lyrics; sizes in dp. */
@Immutable
data class SeekLook(
    val height: Float = 12f,
    val radius: Float = 6f,
    /** The part that has played, or null for the accent. */
    val color: Color? = null,
    /** How strong the rest of it is, or null for the design's. */
    val track: Float? = null,
    /** Whether the knob always shows, or only under a finger. */
    val knob: Boolean = true,
)

/**
 * What a theme changes on Now Playing: all of it is here, for the screen to read. As it is, it is
 * the design's.
 */
@Immutable
data class PlayerLook(
    /** A round cover, in place of one with the theme's corners. */
    val round: Boolean = false,
    /** Seconds the round cover takes to turn once, or 0 when it doesn't turn. It turns only when [ThemeSpec.moves]. */
    val turnSecs: Float = 0f,
    /** A record's grooves, and the hole in its middle. */
    val grooves: Boolean = false,
    /** The cover's side, of the room it has. */
    val size: Float = 1f,
    val titleAt: TitleAt = TitleAt.Start,
    /** The title's and the artist's text, in sp. */
    val title: Float = 24f,
    val artist: Float = 15.5f,
    val seek: SeekLook = SeekLook(),
)

/**
 * How the app looks, but for the playing cover: what [Palette.tokens] makes the colors with, and
 * the shapes and type the screens ask for. As it is here, it is the app's own design; a theme or
 * a choice in Settings changes a part of it.
 */
@Immutable
data class ThemeSpec(
    /** Which of the three looks this is. */
    val style: LookStyle = LookStyle.Aeri,
    val tone: Tone = Tone.Dark,
    /** One accent for every cover, or null for each cover's own. */
    val accent: Color? = null,
    val colors: FixedColors = FixedColors(),
    val corners: Corners = Corners(),
    /** The interface's type, or null for the phone's own. */
    val font: FontFamily? = null,
    val pages: BackdropKind = BackdropKind.Fade,
    val player: BackdropKind = BackdropKind.Fade,
    /** The blurred cover, calmer behind the pages than behind Now Playing. */
    val pagesCover: CoverLook = CoverLook(warp = 0.9f, zoom = 1.12f, saturation = 1.35f, level = 0.5f),
    val playerCover: CoverLook = CoverLook(),
    /** Black over Now Playing's blurred cover, at its top and at its bottom. */
    val shade: Pair<Float, Float> = 0.18f to 0.42f,
    /** How strong the accent is at the top of the pages, for [BackdropKind.Accent]. */
    val wash: Float = 0.18f,
    val nowPlaying: PlayerLook = PlayerLook(),
    /** "Theme motion": the blurred cover flows and a record turns while music plays. Off until someone picks it. */
    val moves: Boolean = false,
    /** Less light behind the text when the cover is a bright one. */
    val dimBright: Boolean = false,
)

/** The look in use. */
val LocalSpec = compositionLocalOf { ThemeSpec() }

/**
 * The type of every text the app draws, or null for the phone's own. The text styles are made in
 * plain functions, so this is one value for the app; reading it in composition follows a change.
 */
var uiFont: FontFamily? by mutableStateOf(null)
