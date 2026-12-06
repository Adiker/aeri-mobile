package io.github.grapedjuice.ytmrs.ui

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How dark the page under a sliding one is when the top page covers it. */
private const val DIM = 0.25f

/** How far the page under a sliding one sits to the left when covered, in widths. */
private const val UNDER_SHIFT = 0.3f

/** A back gesture let go past this much of the width goes back. */
private const val COMMIT = 0.35f

/** A back gesture let go moving at least this fast (dp/s) toward the inside goes back, however far it went. */
private const val FLING_DP = 400f

/**
 * The page slide's curve: it slows all the way, but evenly enough that the move reads (about
 * half the way at 30% of the time), not one that is nearly done in the first frames.
 */
private val PageEase = CubicBezierEasing(0.25f, 0.46f, 0.35f, 1f)

/** No new place for this long (ns) while moving: the finger has lifted. */
private const val RELEASED_NS = 24_000_000L

/** No new place for this long (ns) when the gesture ends: the finger was held still. */
private const val HELD_NS = 150_000_000L

/** How wide the shadow at a sliding page's left edge is. */
private val SHADOW = 14.dp

/**
 * The shown tab's pages, with the moves between them, as one slide:
 *
 * - The back gesture (from either edge) moves the page right with the finger, one to one,
 *   with a soft shadow at its left edge. The page under it sits 30% to the left and dimmed,
 *   and comes in as the top page goes. Let go past 35% of the width, or flung right, the page
 *   goes on off the screen from where it is, keeping its speed; otherwise it springs back.
 * - Back (the key, the header's Back, phones without the gesture) slides the page off to
 *   the right over 350 ms; opening a page slides it in from the right over 350 ms.
 * - A tab switch fades and rises.
 * - With Reduce motion every one of them is a 200 ms crossfade, and the gesture only fades
 *   the page a little.
 *
 * The page under the top one stays composed (hidden) so the gesture's first frames do not
 * wait for it. Every move is drawn by layers, so a frame of it recomposes nothing. Each page
 * keeps its saved state (scroll and the like) while it is on a stack.
 */
@Composable
fun PageHost(nav: Nav, ui: Ui, content: @Composable (Entry) -> Unit) {
    val holder = rememberSaveableStateHolder()
    val motion = LocalMotion.current
    val focus = LocalFocusManager.current
    val top = nav.top
    var shown by remember { mutableStateOf(top) }
    var leaving by remember { mutableStateOf<Entry?>(null) }
    var mode by remember { mutableStateOf(NavChange.None) }
    // A page change is running.
    var busy by remember { mutableStateOf(false) }
    // How far the top page has slid right, in widths: the finger's travel, or a slide's place.
    val x = remember { Animatable(0f).apply { updateBounds(0f, 1f) } }
    // The crossfades: [enter] for the page coming in, [exit] for the one going.
    val enter = remember { Animatable(1f) }
    val exit = remember { Animatable(1f) }
    // A back gesture is on, or springing back after one was called off.
    var gesturing by remember { mutableStateOf(false) }
    // The speed (widths a second) a gesture was let go at, for the slide that finishes it.
    var flung by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()
    // Every page drawn so far, so the state of those taken off every stack is let go.
    val seen = remember { mutableSetOf<Long>() }

    LaunchedEffect(top.key) {
        if (top.key == shown.key) return@LaunchedEffect
        val old = shown
        val change = nav.change
        val still = motion.still
        mode = change
        leaving = old
        shown = top
        busy = true
        // A page opened from a search field: the field lets go of the keyboard.
        if (change == NavChange.Push) focus.clearFocus()
        try {
            when {
                change == NavChange.Tab -> {
                    exit.snapTo(0f)
                    enter.snapTo(0f)
                    withFrameNanos { }
                    launch { exit.animateTo(1f, motion.fadeTween(120, LinearEasing)) }
                    enter.animateTo(1f, motion.fadeTween(300, ColorEase, delay = 60))
                }
                still && change == NavChange.Push -> {
                    enter.snapTo(0f)
                    withFrameNanos { }
                    enter.animateTo(1f, motion.fadeTween(200, ColorEase))
                }
                still -> {
                    exit.snapTo(0f)
                    exit.animateTo(1f, motion.fadeTween(200, ColorEase))
                }
                change == NavChange.Push -> {
                    // The new page starts off the screen. The frame that first composes and lays it
                    // out is the slow one: let it draw first, so the slide's clock starts after it.
                    x.snapTo(1f)
                    withFrameNanos { }
                    x.animateTo(0f, motion.moveTween(350, PageEase))
                }
                change == NavChange.Gesture -> {
                    // From where the finger let go, at the speed it was moving: no jump.
                    x.animateTo(1f, finishSpec(motion, x.value, flung))
                }
                else -> {
                    x.snapTo(0f)
                    x.animateTo(1f, motion.moveTween(350, PageEase))
                }
            }
        } finally {
            withContext(NonCancellable) {
                // In one go, so no frame shows the page that came back slid off.
                x.snapTo(0f)
                enter.snapTo(1f)
                exit.snapTo(1f)
            }
            leaving = null
            busy = false
            gesturing = false
            val gone = seen.filter { it != shown.key && !nav.alive(it) }
            for (k in gone) {
                holder.removeState(k)
                seen -= k
            }
        }
    }

    val density = LocalDensity.current
    val canGesture = nav.canPop && leaving == null && !ui.nowPlayingOpen && ui.sheet == Sheet.None
    PredictiveBackHandler(enabled = canGesture) { progress ->
        var moved = false
        var start = 0f
        var right = false
        var lastX = Float.NaN
        var lastChange = 0L
        // Let go fast enough to go back: the page already on its way off (see below).
        var coast: Job? = null
        val fling = FLING_DP * density.density / width
        // The finger's last places (time in ns, travel in px), for its speed when let go.
        val samples = ArrayDeque<Pair<Long, Float>>()
        fun fingerSpeed(): Float = speed(samples) / width
        try {
            progress.collect { e ->
                val now = System.nanoTime()
                if (!moved) {
                    moved = true
                    start = e.touchX
                    right = e.swipeEdge == BackEventCompat.EDGE_RIGHT
                    gesturing = true
                }
                if (e.touchX != lastX) {
                    lastX = e.touchX
                    lastChange = now
                    // Still down after all: back under the finger.
                    coast?.cancel()
                    coast = null
                    // Toward the inside of the screen, from where the gesture began.
                    val travel = (if (right) start - e.touchX else e.touchX - start).coerceAtLeast(0f)
                    samples.addLast(now to travel)
                    while (samples.size > 2 && now - samples.first().first > 100_000_000L) samples.removeFirst()
                    x.snapTo(travel / width)
                } else if (coast == null && !motion.still && now - lastChange > RELEASED_NS) {
                    // The system goes on sending events for a while (about 80 ms) after the finger
                    // lifts, before it says the gesture went through; a finger held still sends
                    // none. So the same place sent again means it has lifted: a page flung fast,
                    // or let go past COMMIT and not moving back, goes on at its speed now rather
                    // than standing still until the word comes.
                    val v = fingerSpeed()
                    if (v > fling || (x.value > COMMIT && v > -fling)) {
                        coast = scope.launch { x.animateTo(1f, finishSpec(motion, x.value, v)) }
                    }
                }
            }
            if (!moved) {
                // No gesture (a key, or a phone without predictive back): the plain slide.
                nav.pop()
                return@PredictiveBackHandler
            }
            if (coast != null) {
                // Going off already: the page change goes on from its place and speed.
                flung = x.velocity
                nav.pop(gesture = true)
                return@PredictiveBackHandler
            }
            // Held still before letting go: no speed.
            val v = if (System.nanoTime() - lastChange > HELD_NS) 0f else fingerSpeed()
            if (v > fling || (x.value > COMMIT && v > -fling)) {
                flung = v
                nav.pop(gesture = true)
            } else {
                scope.launch { settle(x, motion, v) { gesturing = false } }
            }
        } catch (e: CancellationException) {
            if (moved) {
                coast?.cancel()
                scope.launch { settle(x, motion, 0f) { gesturing = false } }
            }
            throw e
        }
    }

    val still = motion.still
    val theme = Ytm.theme
    // Pages are moving: one that shows the tint behind it (Settings) gets a backdrop of its own,
    // so the page under it does not show through.
    val moving = gesturing || leaving != null
    // Right after a pop, before the change starts, the page under the old one is already the top.
    // Right after a push or a tab switch there is none until the change starts.
    val under = when {
        shown.key == top.key -> nav.under
        nav.change == NavChange.Pop || nav.change == NavChange.Gesture -> top
        else -> null
    }

    // The top page: it slides with [x], its shadow at its left edge.
    val topLayer = { alpha: (() -> Float)? ->
        Modifier.graphicsLayer {
            if (!still) translationX = x.value * size.width
            if (alpha != null) this.alpha = alpha()
        }.drawBehind {
            if (!still) {
                val w = SHADOW.toPx()
                drawRect(
                    Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.28f), startX = -w, endX = 0f),
                    topLeft = Offset(-w, 0f),
                    size = Size(w, size.height),
                )
            }
        }
    }
    // The page under it: 30% to the left and dimmed while covered, in place as the top one goes.
    // Not drawn at all while the top page covers it.
    val underLayer = Modifier.graphicsLayer {
        val v = x.value
        alpha = if (busy || v > 0f) 1f else 0f
        if (!still) translationX = -(1f - v) * UNDER_SHIFT * size.width
    }
    val underDim: (() -> Float)? = if (still) null else ({ DIM * (1f - x.value) })

    class Layer(val e: Entry, val mod: Modifier, val dim: (() -> Float)?, val onTop: Boolean)

    // Every page drawn, bottom first.
    val layers = buildList {
        val l = leaving
        when {
            l != null && mode == NavChange.Tab -> {
                add(Layer(l, Modifier.graphicsLayer { alpha = 1f - exit.value }, null, false))
                add(
                    Layer(
                        shown,
                        Modifier.graphicsLayer {
                            val v = enter.value
                            alpha = v
                            if (!still) translationY = (1f - v) * 12.dp.toPx()
                        },
                        null,
                        true,
                    ),
                )
            }
            l != null && mode == NavChange.Push -> {
                add(Layer(l, underLayer, underDim, false))
                add(Layer(shown, topLayer(if (still) ({ enter.value }) else null), null, true))
            }
            l != null -> {
                add(Layer(shown, underLayer, underDim, false))
                val fade: (() -> Float)? = when {
                    !still -> null
                    mode == NavChange.Gesture -> ({ (1f - 0.25f * x.value) * (1f - exit.value) })
                    else -> ({ 1f - exit.value })
                }
                add(Layer(l, topLayer(fade), null, true))
            }
            else -> {
                if (under != null) add(Layer(under, underLayer, underDim, false))
                // With Reduce motion the gesture only fades the page a little.
                add(Layer(shown, topLayer(if (still) ({ 1f - 0.25f * x.value }) else null), null, true))
            }
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
        // They are all composed from this one loop, each under its own key, so a page that
        // changes place (top, then under) keeps its state and scroll.
        for (layer in layers) key(layer.e.key) {
            val e = layer.e
            seen += e.key
            val solid = moving && layer.onTop && !e.route.ownBackdrop && e.route !is Route.Root
            Box(
                Modifier.fillMaxSize().then(layer.mod)
                    // The top page takes every touch on it, so none reaches the page under it.
                    .then(if (layer.onTop) Modifier.blockPointers() else Modifier.clearAndSetSemantics { })
                    .then(if (solid) Modifier.backdrop(theme) else Modifier),
            ) {
                holder.SaveableStateProvider(e.key) { content(e) }
                // The page under a sliding one darkens; a layer of its own, so only its alpha changes.
                val dim = layer.dim
                if (dim != null) Box(Modifier.matchParentSize().graphicsLayer { alpha = dim() }.background(Color.Black))
            }
        }
    }
}

/** How fast the finger was moving (px/s, toward the inside) over its last 100 ms. */
private fun speed(samples: ArrayDeque<Pair<Long, Float>>): Float {
    if (samples.size < 2) return 0f
    val (t0, p0) = samples.first()
    val (t1, p1) = samples.last()
    val dt = (t1 - t0) / 1e9f
    return if (dt <= 0f) 0f else (p1 - p0) / dt
}

/**
 * The slide that finishes a back gesture: from [from] (widths) off the screen, starting at
 * [speed] (widths a second), so the page goes on from the finger without a jump in its speed
 * (a slow release picks up speed first), and slowing to a stop at the edge. At most 280 ms,
 * sooner when flung fast.
 */
private fun finishSpec(motion: Motion, from: Float, speed: Float): FiniteAnimationSpec<Float> {
    val left = (1f - from).coerceAtLeast(0.001f)
    var ms = motion.move(280).toFloat()
    // The curve's starting slope that matches the finger's speed: distance per duration.
    var slope = speed.coerceAtLeast(0f) * (ms / 1000f) / left
    if (slope > 3f) {
        ms = (3f * left / speed * 1000f).coerceAtLeast(motion.move(120).toFloat())
        slope = speed * (ms / 1000f) / left
    }
    slope = slope.coerceIn(0.3f, 3f)
    val a = minOf(0.3f, 1f / slope)
    return tween(ms.toInt(), easing = CubicBezierEasing(a, a * slope, 0.4f, 1f))
}

/** A called-off gesture: the page springs back into place from [speed], without overshooting. */
private suspend fun settle(x: Animatable<Float, AnimationVector1D>, motion: Motion, speed: Float, done: () -> Unit) {
    val spec: FiniteAnimationSpec<Float> = if (motion.still) motion.fadeTween(150, ColorEase) else motion.spring(600f, 1f, 0.0005f)
    x.animateTo(0f, spec, initialVelocity = if (motion.still) 0f else speed)
    done()
}
