package io.github.grapedjuice.ytmrs.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.innertube.Thumb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.roundToInt

/** How far down an album's or playlist's page its title starts: the cover has the room over it. */
internal val COVER_ROOM = 304.dp

/** How tall the cover is there, and the blurred copy behind it. */
private val COVER_HEIGHT = 360.dp
private val MIST_HEIGHT = 420.dp

/** How the cover at the top of its page fades, as plain numbers. */
internal object CoverFade {
    /** How far the cover has gone once the page is [scrolled] this many dp, 0 to 1. */
    fun travel(scrolled: Float): Float = (scrolled / 300f).coerceIn(0f, 1f)

    /** How much of the cover shows by then: all of it at first, and nothing before it is under the page's title. */
    fun left(scrolled: Float): Float = 1f - ((travel(scrolled) - 0.2f) / 0.65f).coerceIn(0f, 1f)

    /** How much of the blurred copy shows [down] this far (0 at its top, 1 at its end). */
    fun mist(down: Float): Float = 0.8f * (1f - ((down - 0.6f) / 0.4f).coerceIn(0f, 1f))

    /** How strong the page's color is over the cover under the status bar: enough for the clock and the battery to read on any cover, a white one on a dark page and a black one on a light page too. */
    private const val SHADE = 0.66f

    /** How far below the status bar the last of it is, in dp, and in how many straight pieces it goes. */
    const val SHADE_BELOW = 64f
    private const val SHADE_PIECES = 8

    /**
     * That shade from the top of the screen (0) to its end (1), under a status bar [bar] dp tall: whole
     * behind the bar, then gone so slowly that it has no edge.
     */
    fun shade(bar: Float): Array<Pair<Float, Float>> = Array(SHADE_PIECES + 2) { i ->
        val t = (i - 1).coerceAtLeast(0) / SHADE_PIECES.toFloat()
        val from = if (i == 0) 0f else bar / (bar + SHADE_BELOW)
        Pair(from + (1f - from) * t, SHADE * (1f - t * t * (3f - 2f * t)))
    }
}

/**
 * A cover's blurred copy, made once: [soft] is stretched over its place and fades out toward its
 * end by itself, so drawing it costs no layer. [bright] is how bright the cover is, 0 to 1.
 */
internal class CoverMist(val soft: ImageBitmap, val bright: Float)

/** The blurred copy keeps the cover's own light, as far as the title over it allows. */
private val MistLook = CoverLook(warp = 0f, saturation = 1.2f, level = 1f)

/** The most light (relative luminance) the copy has on a dark page. */
private const val MIST_MOST = 0.2f

/** [bitmap]'s middle square as the blurred copy, for a [light] page or a dark one; with [dimBright] a bright cover's is darker. */
internal fun coverMist(bitmap: Bitmap, light: Boolean, dimBright: Boolean): CoverMist? {
    val side = CoverBlur.SIDE
    val px = middlePixels(bitmap)
    val colors = Palette.fromPixels(px) ?: return null
    val look = if (dimBright && !light) MistLook.copy(level = 1f - Palette.dimFor(colors.brightness)) else MistLook
    val out = CoverBlur.grade(CoverBlur.soften(px, colors.accent), look, colors.brightness, if (light) CoverBlur.LIGHT_LEAST else MIST_MOST, light)
    for (i in out.indices) {
        val alpha = (CoverFade.mist((i / side + 0.5f) / side) * 255f).roundToInt()
        out[i] = (out[i] and 0xFFFFFF) or (alpha shl 24)
    }
    return CoverMist(Bitmap.createBitmap(out, side, side, Bitmap.Config.ARGB_8888).asImageBitmap(), colors.brightness)
}

/** The blurred copy of the cover at [url]: null until it is made, and with covers hidden. */
@Composable
private fun rememberMist(url: String?): CoverMist? {
    val context = LocalContext.current
    val hidden = LocalHideCovers.current
    val from = url.takeUnless { hidden }
    val light = Ytm.light
    val dimBright = LocalSpec.current.dimBright
    var mist by remember(from, light, dimBright) { mutableStateOf<CoverMist?>(null) }
    LaunchedEffect(from, light, dimBright) {
        if (from == null) return@LaunchedEffect
        val bitmap = smallCover(context, from) ?: return@LaunchedEffect
        mist = withContext(Dispatchers.Default) { coverMist(bitmap, light, dimBright) }
    }
    return mist
}

/**
 * The cover at the top of an album's or playlist's page: edge to edge from the top of the screen,
 * melting into a blurred copy of itself ([blurFrom]) and with it into the page. It is left behind
 * a little, grows and fades out as [list] scrolls. [art] is drawn in the place of [thumbs], when
 * there is any.
 */
@Composable
internal fun CoverHead(thumbs: List<Thumb>, art: (@Composable (Modifier) -> Unit)?, blurFrom: String?, list: LazyListState, modifier: Modifier = Modifier) {
    val theme = Ytm.theme
    val motion = LocalMotion.current
    val mist = rememberMist(blurFrom)
    val shown by animateFloatAsState(if (mist != null) 1f else 0f, motion.fadeTween(300, ColorEase), label = "mist")
    val dim = if (LocalSpec.current.dimBright && !Ytm.light) Palette.dimFor(mist?.bright ?: 0f) else 0f
    val dimmed by animateFloatAsState(dim, motion.fadeTween(300, ColorEase), label = "coverDim")
    val bar = statusTop()
    val shade = remember(bar) { CoverFade.shade(bar.value) }
    Box(modifier.clipToBounds()) {
        Box(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(MIST_HEIGHT).drawBehind {
                if (mist != null) drawImage(mist.soft, dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()), alpha = shown)
            },
        )
        Box(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(COVER_HEIGHT)
                .graphicsLayer {
                    val y = list.headerScroll().coerceAtMost(3000f)
                    if (!motion.still) {
                        val s = 1f + 0.22f * CoverFade.travel(y / density)
                        translationY = y * 0.2f
                        scaleX = s
                        scaleY = s
                        transformOrigin = TransformOrigin(0.5f, 0f)
                    }
                    alpha = CoverFade.left(y / density)
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    if (dimmed > 0f) drawRect(Color.Black, alpha = dimmed)
                    drawRect(Brush.verticalGradient(0.42f to Color.Black, 0.84f to Color.Transparent), blendMode = BlendMode.DstIn)
                },
        ) {
            if (art != null) {
                art(Modifier.fillMaxSize())
            } else {
                // The row's and the card's small covers under the large one (already loaded), so it
                // never shows empty: the upper layers stay clear until their own image is decoded.
                CoverPx(thumbs, 256, Modifier.fillMaxSize(), RectangleShape)
                CoverPx(thumbs, 544, Modifier.fillMaxSize(), RectangleShape, overlay = true)
                CoverPx(thumbs, 1200, Modifier.fillMaxSize(), RectangleShape, overlay = true)
            }
        }
        // The page's color over both: under the clock and the round buttons, and under the title.
        Box(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).height(MIST_HEIGHT).drawBehind {
                val y = -list.headerScroll().coerceAtMost(3000f)
                drawPageVeil(theme, *shade, y = y, height = (bar + CoverFade.SHADE_BELOW.dp).toPx())
                drawPageVeil(theme, 0.5f to 0f, 0.78f to 0.7f, 1f to 0f, y = y)
            },
        )
    }
}
