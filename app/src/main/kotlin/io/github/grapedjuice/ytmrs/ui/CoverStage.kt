package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.util.lerp
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.player.QueueItem
import io.github.grapedjuice.ytmrs.player.QueueView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * The big cover, drawn above Now Playing so it can fly between the mini player's cover
 * ([mini]) and its place in Now Playing ([big]) as [Ui.np] goes from 0 to 1.
 *
 * Open, it is the track-change stage: swiping it sideways carries it along a shallow arc
 * (it dips 28·t², tilts 7°·t and shrinks by 6%·|t|, t in screen widths) while the next or
 * previous cover comes in from the edge on the same arc. Past 21% of the width or a
 * 450 dp/s flick it lands on a 240 / 0.66 spring and the song changes; otherwise it springs
 * home on 380 / 0.6. Any other song change melts the cover in place ([MeltCover]) 90 ms in.
 */
@Composable
fun CoverStage(ui: Ui, state: PlayerState, queue: QueueView, mini: Rect, big: Rect, screenWidth: Float, travel: () -> Float) {
    val p = ui.np
    val motion = LocalMotion.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    if (big.width <= 0f) return

    // What the cover shows. It follows the song 90 ms after it changes (the ladder's first step).
    var displayUrl by remember { mutableStateOf(state.artworkUri) }
    var animateChange by remember { mutableStateOf(false) }
    LaunchedEffect(state.artworkUri) {
        val url = state.artworkUri
        if (url == displayUrl) return@LaunchedEffect
        val open = p.value > 0.97f
        if (open) delay(motion.fade(90).toLong())
        animateChange = open
        displayUrl = url
    }

    // The swipe.
    val sx = remember { Animatable(0f) }
    var dir by remember { mutableIntStateOf(0) }
    var peek by remember { mutableStateOf<QueueItem?>(null) }
    var busy by remember { mutableStateOf(false) }
    // The card in the middle keeps its key; on a landed swipe the incoming card takes the
    // middle's key, so it stays as it is (already loaded) and nothing flashes.
    var mainKey by remember { mutableIntStateOf(0) }
    val w = screenWidth
    // Read by the swipe without restarting it when the queue changes mid-drag.
    val queueNow by rememberUpdatedState(queue)
    val haptics = LocalHaptics.current
    // On the Lyrics screen the cover sits as a 44 thumbnail at the top left.
    val lyr = ui.lyr
    val statusTopPx = with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
    val thumb = with(density) { Rect(Offset(52.dp.toPx(), statusTopPx + 8.dp.toPx()), Size(44.dp.toPx(), 44.dp.toPx())) }

    // The previous and next covers, loaded at this size into the memory cache as the song
    // changes, so the card a swipe brings in has its art from its first frame.
    val context = LocalContext.current
    val stagePx = big.width.roundToInt()
    val around = listOfNotNull(queue.previous?.artwork, queue.next?.artwork)
    val hidden = LocalHideCovers.current
    LaunchedEffect(around, stagePx, hidden) {
        if (hidden) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        for (url in around) {
            loader.enqueue(ImageRequest.Builder(context).data(url).size(stagePx).allowHardware(false).build())
        }
    }

    Box(
        Modifier
            .offset { IntOffset(big.left.roundToInt(), big.top.roundToInt()) }
            .size(with(density) { big.width.toDp() })
            .graphicsLayer {
                val v = p.value.coerceIn(0f, 1f)
                alpha = if (p.value < 0.003f) 0f else ui.npFade.value
                transformOrigin = TransformOrigin(0f, 0f)
                val l = lyr.value.coerceIn(0f, 1f)
                val x = lerp(mini.left + (big.left - mini.left) * v, thumb.left, l)
                val y = lerp(mini.top + (big.top - mini.top) * v, thumb.top, l)
                val s = lerp(mini.width + (big.width - mini.width) * v, thumb.width, l).coerceAtLeast(10f)
                translationX = x - big.left
                translationY = y - big.top
                scaleX = s / big.width
                scaleY = s / big.width
            }
            .pointerInput(Unit) {
                axisDrags(
                    accept = { p.value > 0.97f && !busy && lyr.value < 0.05f },
                    onDrag = { axis, d ->
                        if (axis == Axis.Y) {
                            ui.dragNowPlaying((1f - d.y.coerceAtLeast(0f) / travel()).coerceIn(0f, 1f))
                        } else {
                            val raw = d.x
                            val sg = sign(raw).toInt()
                            if (sg != 0 && sg != dir) {
                                dir = sg
                                peek = if (sg < 0) queueNow.next else queueNow.previous
                            }
                            val a = abs(raw)
                            val shown = when {
                                peek == null -> raw * 0.3f
                                a <= w / 2 -> raw
                                else -> sg * (w / 2 + (a - w / 2) * 0.55f)
                            }
                            scope.launch { sx.animateTo(shown, motion.spring(1800f, 0.85f, 0.5f)) }
                        }
                    },
                    onEnd = { axis, v ->
                        if (axis == Axis.Y) {
                            val pv = -v.y / travel()
                            if (p.value < 0.72f || v.y > 450.dp.toPx()) ui.closeNowPlaying(pv) else ui.openNowPlaying(pv)
                            return@axisDrags
                        }
                        val x = sx.targetValue
                        val sg = sign(x)
                        val target = peek
                        val flick = abs(v.x) > 450.dp.toPx() && sign(v.x) == sg
                        val far = sg != 0f && (abs(x) > 0.209f * w || flick)
                        // Past the last song (or before the first) there is nothing to skip to.
                        if (far) haptics.play(if (target == null) Cue.Refused else if (sg < 0) Cue.Next else Cue.Previous)
                        if (target != null && far) {
                            busy = true
                            scope.launch {
                                sx.animateTo(sg * w, motion.spring(240f, 0.66f, 0.5f), v.x)
                                // The incoming card is in the middle now: make it the main one.
                                mainKey += 1
                                animateChange = false
                                displayUrl = target.artwork
                                sx.snapTo(0f)
                                peek = null
                                dir = 0
                                busy = false
                                if (sg < 0) ui.player.next() else ui.player.previousSong()
                            }
                        } else {
                            scope.launch {
                                sx.animateTo(0f, motion.spring(380f, 0.6f, 0.5f), v.x)
                                if (!busy) {
                                    peek = null
                                    dir = 0
                                }
                            }
                        }
                    },
                )
            },
    ) {
        val coverPx = big.width.roundToInt()
        val dpPx = density.density
        // The neighbor, one screen width away on the same arc (only while swiping), then the
        // card in the middle. Both come from one loop, so a key moves with its card: on a landed
        // swipe the neighbor's composition (and its loaded image) becomes the middle card's.
        val n = peek
        val cards = buildList {
            if (n != null) add(Triple(mainKey + 1, n.artwork, true))
            add(Triple(mainKey, displayUrl, false))
        }
        for ((k, url, neighbor) in cards) {
            key(k) {
                ArcCard(offset = if (neighbor) ({ sx.value - sign(sx.value) * w }) else ({ sx.value }), w = w, dpPx = dpPx, ui = ui, mini = mini, big = big) {
                    MeltCover(url, animate = !neighbor && animateChange, sizePx = coverPx, modifier = Modifier.fillMaxSize())
                }
            }
        }
    }
}

/**
 * One cover on the arc, [offset] px from the middle. Its corners go from the mini player's
 * 12 to 24 as it opens; its shadow grows in with it.
 */
@Composable
private fun ArcCard(
    offset: () -> Float,
    w: Float,
    dpPx: Float,
    ui: Ui,
    mini: Rect,
    big: Rect,
    content: @Composable () -> Unit,
) {
    val p = ui.np
    val corners = Ytm.corners
    val small = 12f * corners.thumb
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val ox = offset()
            val t = arcT(ox, w)
            translationX = ox
            translationY = dip(ox, w, dpPx)
            rotationZ = 7f * t
            val s = 1f - 0.06f * abs(t)
            scaleX = s
            scaleY = s
            val v = p.value.coerceIn(0f, 1f)
            val l = ui.lyr.value.coerceIn(0f, 1f)
            // The small cover on the Lyrics screen goes and comes with the controls it sits among.
            alpha = 1f - l * (1f - ui.lyricsBars.value)
            val scale = lerp(mini.width + (big.width - mini.width) * v, 44f * dpPx, l) / big.width
            val radius = lerp(small + (24f * corners.cover - small) * v, 10f * corners.thumb, l) * dpPx / scale.coerceAtLeast(0.05f)
            shape = RoundedCornerShape(radius)
            clip = true
            shadowElevation = 28f * dpPx * v
            ambientShadowColor = Color.Black
            spotShadowColor = Color.Black
        },
    ) {
        content()
    }
}

/** Where a card [x] from the center sits on the swipe arc: -1.4 .. 1.4 screen widths. */
internal fun arcT(x: Float, w: Float): Float = (x / w).coerceIn(-1.4f, 1.4f)

internal fun dip(x: Float, w: Float, dpPx: Float): Float { val t = arcT(x, w); return 28f * dpPx * t * t }
