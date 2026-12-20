package io.github.grapedjuice.ytmrs.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.LocalIndication
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Every color the app draws with. Each one is derived from a single hue: the playing
 * song's cover, or a fixed red when nothing is playing or the cover has no color.
 */
@Immutable
data class Tokens(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val menu: Color,
    val search: Color,
    val text: Color,
    val dim: Color,
    val faint: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val navBg: Color,
    val navSel: Color,
    val navSelFg: Color,
    val navFgDim: Color,
    val miniBg: Color,
    val line: Color,
    val line2: Color,
    val ov2: Color,
    val fade: Color,
    val chipBg: Color,
    val chipSelBg: Color,
    val chipSelFg: Color,
    val placeholder: Color,
    /** The backdrop's two soft lights, top left and right middle, already at their strength. */
    val glow1: Color,
    val glow2: Color,
    /** Now Playing's backdrop: a vertical gradient from [npTop] through [npMid] to [bg]. */
    val npTop: Color,
    val npMid: Color,
    /** Now Playing's soft lights, from the cover. */
    val blob1: Color,
    val blob2: Color,
    val blob3: Color,
)

/**
 * The colors a cover gives: [seed] tints the surfaces, [accent] is its brightest strong color.
 * A black and white cover is [neutral]: gray surfaces and a near-white accent, not the red.
 */
data class CoverColors(val seed: Color, val accent: Color, val neutral: Boolean = false)

object Palette {
    val base = Color(0xFF0C0A0E)
    val fallbackAccent = Color(0xFFFF3048)
    private val fallbackGlow = listOf(Color(0xFFFF3048), Color(0xFF8A2433))

    /** The tokens for one color (a mood's), used as both seed and accent. */
    fun tokensFor(color: Color): Tokens = tokens(CoverColors(color, color))

    /** The tokens for a cover's colors, or the untinted ones when [cover] is null. */
    fun tokens(cover: CoverColors?): Tokens {
        val t: Base
        val rawAccent: Color
        val glows: List<Color>
        val seed: Color
        if (cover == null) {
            t = Base(
                bg = base, surface = Color.White.copy(alpha = 0.07f), surface2 = Color.White.copy(alpha = 0.12f),
                menu = Color(0xFF26222A), search = Color(0xFF26222A),
                text = Color(0xFFF2F0F5), dim = Color(0xFFB2ACBA), faint = Color(0xFF827C8C),
            )
            rawAccent = fallbackAccent
            glows = fallbackGlow
            seed = fallbackGlow[1]
        } else {
            t = if (cover.neutral) gray(cover.seed) else tint(cover.seed)
            rawAccent = cover.accent
            glows = listOf(cover.seed, cover.accent)
            seed = cover.seed
        }
        val a = liftLuma(rawAccent, 90.0)
        val navBase = mix(t.menu, t.bg, 0.3f)
        return Tokens(
            bg = t.bg, surface = t.surface, surface2 = t.surface2, menu = t.menu, search = t.search,
            text = t.text, dim = t.dim, faint = t.faint,
            accent = a, onAccent = onColor(a), accentSoft = a.copy(alpha = 0.2f),
            // Solid: nothing here blurs what is behind it, so rows would read through.
            navBg = navBase, navSel = a, navSelFg = onColor(a), navFgDim = t.dim,
            miniBg = mix(t.menu, a, 0.1f),
            line = Color.White.copy(alpha = 0.08f), line2 = Color.White.copy(alpha = 0.16f), ov2 = Color.White.copy(alpha = 0.14f),
            fade = t.bg.copy(alpha = 0.97f),
            chipBg = t.surface, chipSelBg = t.text, chipSelFg = t.bg,
            placeholder = t.surface2.compositeOver(t.bg),
            glow1 = glows[0].copy(alpha = 0.4f), glow2 = glows[1].copy(alpha = 0.3f),
            npTop = mix(seed, Color(0xFF1A0F0C), 0.45f), npMid = mix(seed, t.bg, 0.8f),
            blob1 = seed, blob2 = rawAccent,
            blob3 = if (cover?.neutral == true) hslColor(0f, 0f, 0.3f) else hslColor(hsl(seed).first + 26f, 0.58f, 0.44f),
        )
    }

    private class Base(
        val bg: Color, val surface: Color, val surface2: Color, val menu: Color, val search: Color,
        val text: Color, val dim: Color, val faint: Color,
    )

    /** A dark set of surfaces in the seed's hue. */
    private fun tint(seed: Color): Base {
        val (h, s0) = hsl(seed)
        val s = s0.coerceIn(0.22f, 0.62f)
        val light = hslColor(h, 0.45f, 0.72f)
        return Base(
            bg = hslColor(h, s * 0.55f, 0.085f),
            surface = light.copy(alpha = 0.085f),
            surface2 = light.copy(alpha = 0.15f),
            menu = hslColor(h, s * 0.42f, 0.145f),
            search = hslColor(h, s * 0.42f, 0.16f),
            text = hslColor(h, 0.4f, 0.965f),
            dim = hslColor(h, 0.18f, 0.77f),
            faint = hslColor(h, 0.12f, 0.62f),
        )
    }

    /** The surfaces of [tint] with no hue, for a black and white cover. */
    private fun gray(seed: Color): Base {
        fun g(l: Float) = hslColor(0f, 0f, l)
        val light = g(0.74f)
        return Base(
            bg = g(0.075f),
            surface = light.copy(alpha = 0.085f),
            surface2 = light.copy(alpha = 0.15f),
            menu = g(0.14f),
            search = g(0.155f),
            text = g(0.965f),
            dim = g(0.76f),
            faint = g(0.6f),
        )
    }

    // Color math, on sRGB 0..1 channels.

    fun hsl(c: Color): Triple<Float, Float, Float> {
        val r = c.red; val g = c.green; val b = c.blue
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2
        if (mx == mn) return Triple(0f, 0f, l)
        val d = mx - mn
        val s = if (l > 0.5f) d / (2 - mx - mn) else d / (mx + mn)
        var h = when (mx) {
            r -> (g - b) / d + (if (g < b) 6 else 0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
        h *= 60f
        return Triple(h, s, l)
    }

    fun hslColor(h: Float, s: Float, l: Float): Color {
        val hh = (((h % 360) + 360) % 360) / 360f
        fun f(n: Int): Float {
            val k = (n + hh * 12) % 12
            val a = s * min(l, 1 - l)
            return l - a * max(-1f, min(k - 3, min(9 - k, 1f)))
        }
        return Color(f(0).coerceIn(0f, 1f), f(8).coerceIn(0f, 1f), f(4).coerceIn(0f, 1f))
    }

    private fun luma(c: Color) = (0.299 * c.red + 0.587 * c.green + 0.114 * c.blue) * 255

    private fun lum(c: Color): Double {
        fun ch(v: Float) = if (v <= 0.03928f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val x = lum(a); val y = lum(b)
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    fun mix(a: Color, b: Color, t: Float) = Color(
        a.red + (b.red - a.red) * t,
        a.green + (b.green - a.green) * t,
        a.blue + (b.blue - a.blue) * t,
    )

    /** Lightens [c] in its own hue until it reads on a dark background. */
    private fun liftLuma(c: Color, minLuma: Double): Color {
        val (h, s, l0) = hsl(c)
        var l = l0
        var out = c
        var i = 0
        while (luma(out) < minLuma && i < 60) {
            l = min(1f, l + 0.015f)
            out = hslColor(h, s, l)
            i++
        }
        return out
    }

    /** White or the dark base, whichever reads better on [a]. */
    fun onColor(a: Color): Color = if (contrast(a, Color.White) >= contrast(a, base)) Color.White else base

    private fun Color.compositeOver(under: Color): Color {
        val al = alpha
        return Color(red * al + under.red * (1 - al), green * al + under.green * (1 - al), blue * al + under.blue * (1 - al))
    }

    /** The colors of a cover from its pixels (ARGB ints); a neutral set when it is close to gray. */
    fun fromPixels(pixels: IntArray): CoverColors? {
        val buckets = 24
        val weight = FloatArray(buckets)
        val sums = Array(buckets) { FloatArray(3) }
        val best = arrayOfNulls<Color>(buckets)
        val bestScore = FloatArray(buckets)
        var total = 0f
        for (p in pixels) {
            val c = Color(p)
            val (h, s, l) = hsl(c)
            // Strong, mid-light colors count most; near black, near white and gray barely.
            val w = s * (1 - abs(2 * l - 1))
            total += 1f
            if (w < 0.08f) continue
            val i = ((h / 360f * buckets).toInt()).coerceIn(0, buckets - 1)
            weight[i] += w
            sums[i][0] += c.red * w; sums[i][1] += c.green * w; sums[i][2] += c.blue * w
            val score = s * l
            if (score > bestScore[i]) { bestScore[i] = score; best[i] = c }
        }
        // Neighboring buckets are one color, so score each with its neighbors.
        val score = FloatArray(buckets) { weight[it] + 0.5f * (weight[(it + 1) % buckets] + weight[(it + buckets - 1) % buckets]) }
        if (total == 0f) return null
        val top = score.indices.maxByOrNull { score[it] } ?: return null
        // Close to gray all over (a black and white photo): a colorless theme, so the page
        // looks like its picture and not like the app's red.
        if (weight[top] / total < 0.02f) return CoverColors(Color(0xFF4A4A4E), Color(0xFFECEAEE), neutral = true)
        fun avg(i: Int) = Color(sums[i][0] / weight[i], sums[i][1] / weight[i], sums[i][2] / weight[i])
        val seed = avg(top)
        val accent = best[top] ?: seed
        return CoverColors(seed, accent)
    }
}

/** Every token eased from [a] to [b]: at 0 it is [a], at 1 it is [b]. */
fun lerpTokens(a: Tokens, b: Tokens, t: Float): Tokens {
    if (t <= 0f) return a
    if (t >= 1f) return b
    fun c(x: Color, y: Color) = lerp(x, y, t)
    return Tokens(
        bg = c(a.bg, b.bg), surface = c(a.surface, b.surface), surface2 = c(a.surface2, b.surface2), menu = c(a.menu, b.menu),
        search = c(a.search, b.search), text = c(a.text, b.text), dim = c(a.dim, b.dim), faint = c(a.faint, b.faint),
        accent = c(a.accent, b.accent), onAccent = c(a.onAccent, b.onAccent), accentSoft = c(a.accentSoft, b.accentSoft),
        navBg = c(a.navBg, b.navBg), navSel = c(a.navSel, b.navSel), navSelFg = c(a.navSelFg, b.navSelFg), navFgDim = c(a.navFgDim, b.navFgDim),
        miniBg = c(a.miniBg, b.miniBg), line = c(a.line, b.line), line2 = c(a.line2, b.line2), ov2 = c(a.ov2, b.ov2), fade = c(a.fade, b.fade),
        chipBg = c(a.chipBg, b.chipBg), chipSelBg = c(a.chipSelBg, b.chipSelBg), chipSelFg = c(a.chipSelFg, b.chipSelFg),
        placeholder = c(a.placeholder, b.placeholder), glow1 = c(a.glow1, b.glow1), glow2 = c(a.glow2, b.glow2),
        npTop = c(a.npTop, b.npTop), npMid = c(a.npMid, b.npMid), blob1 = c(a.blob1, b.blob1), blob2 = c(a.blob2, b.blob2), blob3 = c(a.blob3, b.blob3),
    )
}

/**
 * The tokens while a cover change eases them: [from] to [to] over [progress] (0 to 1).
 * Composition reads the target ([to]) and never the progress, so the tree recomposes once
 * per cover; what draws large areas reads [color] in its draw lambda, which follows the
 * progress frame by frame without recomposing.
 */
@Stable
class Theme(val from: Tokens, val to: Tokens, private val progress: Animatable<Float, AnimationVector1D> = Animatable(1f)) {
    /** Eases from [from] to [to] over 1.1 s (scaled by [motion]). */
    suspend fun run(motion: Motion) {
        progress.animateTo(1f, motion.fadeTween(1100, ColorEase))
    }

    /** The eased value of one token; read it while drawing. */
    fun color(pick: (Tokens) -> Color): Color {
        val t = progress.value
        return if (t >= 1f) pick(to) else lerp(pick(from), pick(to), t)
    }

    /** All tokens as they are drawn right now. */
    fun now(): Tokens = lerpTokens(from, to, progress.value)
}

private val untinted = Palette.tokens(null)

val LocalTheme = compositionLocalOf { Theme(untinted, untinted) }

/** The tokens of the current composition, read as `Ytm.text` and so on. */
object Ytm {
    val theme: Theme @Composable @ReadOnlyComposable get() = LocalTheme.current
    private val t: Tokens @Composable @ReadOnlyComposable get() = LocalTheme.current.to
    val bg @Composable @ReadOnlyComposable get() = t.bg
    val surface @Composable @ReadOnlyComposable get() = t.surface
    val surface2 @Composable @ReadOnlyComposable get() = t.surface2
    val search @Composable @ReadOnlyComposable get() = t.search
    val text @Composable @ReadOnlyComposable get() = t.text
    val dim @Composable @ReadOnlyComposable get() = t.dim
    val faint @Composable @ReadOnlyComposable get() = t.faint
    // The accent eases with the rest of the cover's colors (read as it moves) rather than jumping.
    val accent @Composable @ReadOnlyComposable get() = LocalTheme.current.color { it.accent }
    val onAccent @Composable @ReadOnlyComposable get() = LocalTheme.current.color { it.onAccent }
    val accentSoft @Composable @ReadOnlyComposable get() = LocalTheme.current.color { it.accentSoft }
    val navSelFg @Composable @ReadOnlyComposable get() = t.navSelFg
    val line @Composable @ReadOnlyComposable get() = t.line
    val placeholder @Composable @ReadOnlyComposable get() = t.placeholder
    val menu @Composable @ReadOnlyComposable get() = t.menu
    val line2 @Composable @ReadOnlyComposable get() = t.line2
    val ov2 @Composable @ReadOnlyComposable get() = t.ov2
    val chipSelBg @Composable @ReadOnlyComposable get() = t.chipSelBg
    val chipSelFg @Composable @ReadOnlyComposable get() = t.chipSelFg
    /**
     * The floating buttons' and the title pill's fill. Nothing here blurs what is behind it, so
     * this is the design's no-blur fallback: the menu color, solid, so rows under it can't show through.
     */
    val glass @Composable @ReadOnlyComposable get() = t.menu
}

/** Fills the node with one token, eased in the draw phase as the cover changes. */
fun Modifier.tokenBackground(theme: Theme, shape: Shape = RectangleShape, pick: (Tokens) -> Color): Modifier =
    if (shape == RectangleShape) {
        drawBehind { drawRect(theme.color(pick)) }
    } else {
        drawBehind { drawOutline(shape.createOutline(size, layoutDirection, this), theme.color(pick)) }
    }

/** Text with no added letter spacing (Material's body style adds 0.5), as the mockup's type has none. */
private val PlainType = Typography().let { t -> t.copy(bodyLarge = t.bodyLarge.copy(letterSpacing = 0.sp)) }

/**
 * Provides [target]'s tokens, easing to them over 1.1 s when the cover changes. Material
 * components still read a color scheme, so it is filled from the same tokens; nothing
 * comes from Material's own palette.
 */
@Composable
fun YtmTheme(target: Tokens, content: @Composable () -> Unit) {
    val last = remember { arrayOfNulls<Theme>(1) }
    val theme = remember(target) {
        val prev = last[0]
        if (prev == null) {
            Theme(target, target)
        } else {
            // Start from what is on screen now, mid-change or not, without making this a read.
            val from = Snapshot.withoutReadObservation { prev.now() }
            Theme(from, target, Animatable(0f))
        }.also { last[0] = it }
    }
    val motion = LocalMotion.current
    LaunchedEffect(theme) { theme.run(motion) }
    val t = theme.to
    val scheme = remember(t) {
        darkColorScheme(
            primary = t.accent, onPrimary = t.onAccent,
            secondary = t.accent, onSecondary = t.onAccent,
            background = t.bg, onBackground = t.text,
            surface = t.bg, onSurface = t.text, onSurfaceVariant = t.dim,
            surfaceContainer = t.menu, surfaceTint = Color.Transparent,
            outline = t.line2, outlineVariant = t.line,
        )
    }
    CompositionLocalProvider(LocalTheme provides theme) {
        MaterialTheme(colorScheme = scheme, typography = PlainType) {
            // MaterialTheme sets its ripple as the press feedback; every press here gets the
            // design's own wash instead (see Press.kt).
            CompositionLocalProvider(LocalIndication provides PressOverlay, content = content)
        }
    }
}
