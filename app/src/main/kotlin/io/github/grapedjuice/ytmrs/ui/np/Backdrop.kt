package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import io.github.grapedjuice.ytmrs.ui.LocalMotion
import io.github.grapedjuice.ytmrs.ui.Theme

/**
 * Now Playing's backdrop: a vertical gradient from a dark version of the cover's color,
 * four soft lights in the cover's colors, then a scrim that darkens the edges and the
 * bottom so white text reads (on a light page, one that pales it so dark text does). All from the eased tokens, drawn without recomposing.
 *
 * The lights drift as the design's do (23 / 29 / 26 / 31 s, there and back), each drawn once
 * into its own layer that only moves, at 15 steps a second. They hold still while [moving] is
 * off (paused, the player hidden or the app in the background), in Lite and with Reduce motion.
 */
@Composable
fun NowPlayingBackdrop(theme: Theme, moving: Boolean, modifier: Modifier = Modifier) {
    // A look with one flat color here has no lights to move.
    val clock = rememberDriftClock(moving && theme.to.npLight1.alpha > 0f)
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().drawBehind {
        drawRect(Brush.verticalGradient(0f to theme.color { it.npTop }, 0.5f to theme.color { it.npMid }, 1f to theme.color { it.npLow }))
    }) {
        val k = maxWidth.value / 390f
        // Where the design puts its four lights (in a 390-wide frame, centers and radii), scaled to this screen.
        val w = maxWidth.value / k
        val h = maxHeight.value / k
        NpLight(20f, 100f, 280f, k, NpDrift.D1, clock) { theme.color { it.npLight1 } }
        NpLight(w - 20f, 400f, 280f, k, NpDrift.D2, clock) { theme.color { it.npLight2 } }
        NpLight(100f, h - 40f, 280f, k, NpDrift.D3, clock) { theme.color { it.npLight3 } }
        NpLight(230f, 510f, 210f, k, NpDrift.D4, clock) { theme.color { it.npLight1 } }
        Box(Modifier.fillMaxSize().drawBehind {
            val ww = size.width
            val hh = size.height
            // Scrim: a vignette around 50% / 38%, and a top-to-bottom darkening.
            val c = Offset(ww / 2f, hh * 0.38f)
            scale(1.3f * ww / (0.9f * hh), 1f, pivot = c) {
                drawCircle(
                    Brush.radialGradient(0.4f to theme.color { it.npEdge }.copy(alpha = 0f), 1f to theme.color { it.npEdge }, center = c, radius = 0.9f * hh),
                    radius = 2f * hh, center = c,
                )
            }
            drawRect(Brush.verticalGradient(0f to theme.color { it.npShade1 }, 0.4f to theme.color { it.npShade2 }, 1f to theme.color { it.npShade3 }))
        })
    }
}

/** The design's d1-d4 keyframes: offsets (design px), scale and turn at each, over [periodS] seconds. */
private enum class NpDrift(val periodS: Float, val dx: FloatArray, val dy: FloatArray, val s: FloatArray, val rot: FloatArray) {
    D1(23f, floatArrayOf(0f, 120f, 40f), floatArrayOf(0f, 90f, 220f), floatArrayOf(1f, 1.25f, 0.9f), floatArrayOf(0f, 0f, 0f)),
    D2(29f, floatArrayOf(0f, -140f, -60f), floatArrayOf(0f, 120f, -80f), floatArrayOf(1.1f, 0.85f, 1.2f), floatArrayOf(0f, 0f, 0f)),
    D3(26f, floatArrayOf(0f, 160f, 220f), floatArrayOf(0f, -120f, -20f), floatArrayOf(0.9f, 1.2f, 1f), floatArrayOf(0f, 0f, 0f)),
    D4(31f, floatArrayOf(0f, -60f), floatArrayOf(0f, -200f), floatArrayOf(1f, 1.3f), floatArrayOf(0f, 90f)),
}

private val NpEase = androidx.compose.animation.core.CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** Seconds of drift so far, counted only while [moving] (and the motion allows it), in 66 ms steps. */
@Composable
private fun rememberDriftClock(moving: Boolean): () -> Float {
    val motion = LocalMotion.current
    val on = moving && !motion.lite && !motion.still
    val clock = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(on, motion.dm) {
        if (!on) return@LaunchedEffect
        var last = System.nanoTime()
        while (true) {
            kotlinx.coroutines.delay(66)
            val now = System.nanoTime()
            clock.floatValue += (now - last) / 1e9f / motion.dm
            last = now
        }
    }
    return { clock.floatValue }
}

/** One light: centered at [cx], [cy] with radius [r] (design px, times [k]), drifting by [d]. */
@Composable
private fun BoxScope.NpLight(cx: Float, cy: Float, r: Float, k: Float, d: NpDrift, clock: () -> Float, color: () -> Color) {
    Box(
        Modifier.align(Alignment.TopStart).offset((cx - r).times(k).dp, (cy - r).times(k).dp).requiredSize((2 * r * k).dp)
            .graphicsLayer {
                // There and back: 0 to 1 over one period, then 1 to 0 over the next, eased between keyframes.
                val cycle = (clock() / d.periodS) % 2f
                val u = if (cycle > 1f) 2f - cycle else cycle
                val n = d.dx.size - 1
                val seg = (u * n).coerceAtMost(n - 0.0001f)
                val a = seg.toInt()
                val e = NpEase.transform(seg - a)
                fun lerp(v: FloatArray) = v[a] + (v[a + 1] - v[a]) * e
                translationX = lerp(d.dx) * k * density
                translationY = lerp(d.dy) * k * density
                val sc = lerp(d.s)
                scaleX = sc
                scaleY = sc
                rotationZ = lerp(d.rot)
            }
            .drawBehind {
                val c = color()
                val rr = size.minDimension / 2
                drawCircle(Brush.radialGradient(0f to c, 1f to c.copy(alpha = 0f), center = center, radius = rr), radius = rr)
            },
    )
}
