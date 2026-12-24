package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

/**
 * The design's background in plain numbers: the base color, with a little of the playing cover's color
 * coming straight down from the top. It belongs to the screen and not to a page, so it is as tall and
 * as strong on every one of them.
 */
internal object PageFade {
    /** How far down the color reaches, in dp. */
    const val HEIGHT = 420f

    /** The gradient follows the curve in this many straight pieces: enough that none of them shows. */
    private const val PIECES = 14

    /** How much of the color there is [y] dp down the screen: all of it at the top and none from [HEIGHT] on, leaving and arriving so slowly that neither end is a line. */
    fun at(y: Float): Float {
        val left = 1f - (y / HEIGHT).coerceIn(0f, 1f)
        return left * left * (3f - 2f * left)
    }

    /** The background [y] dp down the screen, for one that fades from [top] to [bg]. */
    fun color(top: Color, bg: Color, y: Float): Color = if (top == bg) bg else Palette.mix(bg, top, at(y))

    /** All of the fade: 0 is the top of the screen, 1 is [HEIGHT] down. */
    fun stops(top: Color, bg: Color): List<Pair<Float, Color>> = List(PIECES + 1) { i ->
        val share = i / PIECES.toFloat()
        share to color(top, bg, share * HEIGHT)
    }

    /**
     * A part of the background once more, over what is on it: [tall] dp of it from [y] dp down the screen,
     * as strong as [alphas] says at each share of the way (0 to 1). Where it is solid, what is under it is
     * gone and the background looks untouched.
     */
    fun veil(top: Color, bg: Color, y: Float, tall: Float, alphas: List<Pair<Float, Float>>): List<Pair<Float, Color>> = buildList {
        fun stop(share: Float, alpha: Float) = add(share to color(top, bg, y + share * tall).copy(alpha = alpha))
        for (i in 0 until alphas.lastIndex) {
            val (from, a) = alphas[i]
            val (to, b) = alphas[i + 1]
            // As fine as the fade under it.
            val pieces = if (top == bg) 1 else ceil((to - from) * tall * PIECES / HEIGHT).toInt().coerceAtLeast(1)
            for (k in 0 until pieces) stop(from + (to - from) * k / pieces, a + (b - a) * k / pieces)
        }
        stop(alphas.last().first, alphas.last().second)
    }
}

/**
 * What is behind every page, whichever it is: the design's fade or one flat color, and in another look
 * the drifting lights or the blurred cover. It is drawn here and nowhere else. The pages have no
 * background of their own, so nothing about it changes when they scroll, slide or switch; only a
 * new cover changes it, eased. The fade costs no frames; the rest moves only while [moving].
 */
@Composable
internal fun PagesBackdrop(theme: Theme, moving: Boolean) {
    // A layer of its own, so what is drawn over it doesn't draw it again.
    Box(Modifier.fillMaxSize().graphicsLayer().drawBehind { drawPageFade(theme.color { it.bgTop }, theme.color { it.bg }) })
    AmbientTint(theme, moving)
    CoverBackdrop(LocalCoverArt.current.pages, moving, over = if (theme.to.light) null else PageShade)
}

/** The fade from [top] to [bg] over all of the node, whose top is the screen's. [height] is how far down it reaches, in px. */
internal fun DrawScope.drawPageFade(top: Color, bg: Color, height: Float = PageFade.HEIGHT.dp.toPx()) {
    if (top == bg) {
        drawRect(bg)
    } else {
        drawRect(Brush.verticalGradient(*PageFade.stops(top, bg).toTypedArray(), startY = 0f, endY = height))
    }
}

/**
 * Hides what scrolls by under the node in the page's own background: that is drawn once more, as strong as
 * [alphas] says from [from] px down the node (0) to [height] px further (1). [y] is how far down the
 * screen that begins, in px.
 */
internal fun DrawScope.drawPageVeil(theme: Theme, vararg alphas: Pair<Float, Float>, y: Float = 0f, from: Float = 0f, height: Float = size.height, alpha: Float = 1f) {
    val stops = PageFade.veil(theme.color { it.bgTop }, theme.color { it.bg }, y / density, height / density, alphas.asList())
    drawRect(
        Brush.verticalGradient(*stops.toTypedArray(), startY = from, endY = from + height),
        topLeft = Offset(0f, from), size = Size(size.width, height), alpha = alpha,
    )
}
