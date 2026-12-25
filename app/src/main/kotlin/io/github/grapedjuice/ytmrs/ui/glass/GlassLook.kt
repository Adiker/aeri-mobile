package io.github.grapedjuice.ytmrs.ui.glass

import androidx.compose.ui.graphics.compositeOver
import io.github.grapedjuice.ytmrs.ui.BackdropKind
import io.github.grapedjuice.ytmrs.ui.Corners
import io.github.grapedjuice.ytmrs.ui.Look
import io.github.grapedjuice.ytmrs.ui.LookStyle
import io.github.grapedjuice.ytmrs.ui.Palette
import io.github.grapedjuice.ytmrs.ui.ThemeSpec
import io.github.grapedjuice.ytmrs.ui.Tokens
import io.github.grapedjuice.ytmrs.ui.Tone

/**
 * What the Liquid Glass look is by itself in [tone]; [io.github.grapedjuice.ytmrs.ui.specOf] puts the choices in [look] on top.
 * The blurred cover is behind the pages and Now Playing, so that glass has something to show, and the
 * bars are round at their ends.
 */
@Suppress("UNUSED_PARAMETER")
internal fun glassSpec(look: Look, tone: Tone): ThemeSpec = ThemeSpec(
    style = LookStyle.Glass,
    tone = tone,
    corners = Corners(card = 1.1f, panel = 1.15f, sheet = 1.25f, bar = 1.25f),
    pages = BackdropKind.Cover,
    player = BackdropKind.Cover,
)

/** How solid a toast is: it lies over anything, and has to be read at once. */
internal const val TOAST = 0.72f

/**
 * How much the page fades where it runs under the dock and under the status bar. Glass is there to show
 * the page, so it only gets quieter there, enough for the clock and for the bars to stand out.
 */
internal const val DOCK_VEIL = 0.5f
internal const val TOP_VEIL = 0.6f

/** How strong the accent is in the drop on the selected tab, at most. */
private const val DROP = 0.34f

/**
 * The design's tokens [base] as the Liquid Glass look has them. The colors of the surfaces stay solid (how
 * much of one lies on a piece of glass is [GlassKind.tint]), but what is written on them has glass behind it
 * now, and is made to read there ([GlassInk]). A page with a cover of its own passes through here twice: the
 * second time changes nothing.
 */
@Suppress("UNUSED_PARAMETER")
internal fun glassTokens(base: Tokens, spec: ThemeSpec): Tokens {
    val light = base.light
    val bars = listOf(base.navBg, base.miniBg, base.menu).map { GlassInk.worst(it, GlassKind.Bar.tint) }
    val sheets = listOf(base.menu, base.search, base.miniBg).map { GlassInk.worst(it, GlassKind.Sheet.tint) }
    val toast = listOf(GlassInk.worst(base.toastBg, TOAST))
    val text = Palette.readable(base.text, bars, 7.0, light)
    // As much accent on the selected tab as its name still reads on.
    var drop = DROP
    while (drop > 0.1f && bars.any { Palette.contrast(text, base.accent.copy(alpha = drop).compositeOver(it)) < 4.5 }) drop -= 0.02f
    return base.copy(
        text = text,
        dim = Palette.readable(base.dim, bars + sheets, 4.5, light),
        faint = Palette.readable(base.faint, sheets, 4.5, light),
        // On bars it is only in icons.
        accentText = Palette.readable(Palette.readable(base.accentText, sheets, 4.5, light), bars, 3.0, light),
        error = Palette.readable(base.error, sheets, 4.5, light),
        navSel = base.accent.copy(alpha = drop), navSelFg = text,
        navFgDim = Palette.readable(base.navFgDim, bars, 4.5, light),
        // A toast is dark in light mode too.
        toastText = Palette.readable(base.toastText, toast, 7.0, false),
        accentOnDark = Palette.readable(base.accentOnDark, toast, 4.5, false),
    )
}
