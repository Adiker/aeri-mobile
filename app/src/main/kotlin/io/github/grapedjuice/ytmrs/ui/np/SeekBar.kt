package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.PlayerState
import kotlinx.coroutines.delay
import java.util.Locale
import io.github.grapedjuice.ytmrs.ui.ColorEase
import io.github.grapedjuice.ytmrs.ui.Cue
import io.github.grapedjuice.ytmrs.ui.LocalHaptics
import io.github.grapedjuice.ytmrs.ui.LocalMotion
import io.github.grapedjuice.ytmrs.ui.LocalSpec
import io.github.grapedjuice.ytmrs.ui.ScrubTicks
import io.github.grapedjuice.ytmrs.ui.SeekLook
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.minTouchTarget
import io.github.grapedjuice.ytmrs.ui.uiFont

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/**
 * The seek bar: the played part is a flat bar, then a 6 x 28 knob, a 5 gap and the unplayed
 * track. Dragging anywhere on it seeks, with a time bubble over the knob. Elapsed and
 * remaining time under it. While playing and shown it redraws only when the knob has moved a
 * pixel; paused, it draws once.
 *
 * It is drawn 32 tall but takes touches (and is announced as a slider) over 48. On a song
 * change it keeps the old song's place and times until the title's step of the ladder
 * (200 ms in, [SongSwap]), so the new song's time never shows under the old title; the times
 * then fade over to the new song's. A theme can have it thinner, in its own color or without
 * the knob ([SeekLook]).
 */
@Composable
internal fun SeekBar(state: PlayerState, ui: Ui, visible: Boolean, compact: Boolean = false) {
    val motion = LocalMotion.current
    val haptics = LocalHaptics.current
    val player = ui.player
    val liveDuration = state.durationMs
    // The knob moves while play is wanted (play or pause as the person asked, not a moment of buffering).
    val playing = state.playWhenReady && visible
    var touching by remember { mutableStateOf(false) }
    var seekFrac by remember { mutableFloatStateOf(0f) }
    var frame by remember { mutableLongStateOf(0L) }

    // Which song the bar and times show, and that song's last place and length.
    val swap = remember { SongSwap(state.mediaId) }
    val held = swap.held(state.mediaId)
    val duration = if (held) swap.heldDurationMs else liveDuration.also { swap.heldDurationMs = it }
    fun position(): Long = if (held) swap.heldPositionMs else player.positionMs().also { swap.heldPositionMs = it }
    val timesAlpha = remember { Animatable(1f) }
    LaunchedEffect(state.mediaId) {
        if (!swap.held(state.mediaId)) {
            timesAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        // The title's step: it starts to change 200 ms in (see [FadeSwapText]).
        delay(motion.fade(SongSwap.STEP_MS).toLong())
        timesAlpha.animateTo(0f, motion.fadeTween(180))
        swap.shownId = state.mediaId
        timesAlpha.animateTo(1f, motion.fadeTween(320))
    }

    var barPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing, visible, state.mediaId, state.jumps, held, duration, barPx) {
        frame = player.positionMs()
        // A redraw only when the knob has moved a pixel (the times tick on their own). Nothing when paused.
        val step = if (duration > 0 && barPx > 0) (duration / barPx).coerceIn(16L, 1000L) else 1000L
        while (playing) {
            kotlinx.coroutines.delay(step)
            frame = player.positionMs()
        }
    }
    // The elapsed time, once a second (on the Lyrics screen only while it is up).
    val ticking = !compact || visible
    var pos by remember { mutableLongStateOf(position()) }
    LaunchedEffect(state.isPlaying, state.mediaId, state.jumps, held, touching, ticking) {
        pos = position()
        while (ticking && state.isPlaying && !touching) {
            delay(1000 - pos % 1000)
            pos = position()
        }
    }
    val touchScale by animateFloatAsState(if (touching) 1.4f else 1f, motion.moveTween(180), label = "seekTouch")
    val look = LocalSpec.current.nowPlaying.seek
    val accent = look.color ?: Ytm.accent

    fun fraction(): Float = when {
        touching -> seekFrac
        duration > 0 -> (position().toFloat() / duration).coerceIn(0f, 1f)
        else -> 0f
    }

    val label = stringResource(R.string.seek_bar)
    val shownPos = if (touching) (seekFrac * liveDuration).toLong() else pos
    val stateText = stringResource(R.string.seek_state, formatTime(shownPos), formatTime(duration))
    val canSeek = liveDuration > 0 && state.mediaId != null
    Column {
        Box(
            Modifier.fillMaxWidth().height(32.dp)
                // Touches and the slider's box: 48 tall, centered on the drawn 32.
                .minTouchTarget()
                .onSizeChanged { barPx = it.width }
                .semantics {
                    contentDescription = label
                    stateDescription = stateText
                    progressBarRangeInfo = ProgressBarRangeInfo(if (duration > 0) (shownPos.toFloat() / duration).coerceIn(0f, 1f) else 0f, 0f..1f)
                    if (canSeek) {
                        setProgress { f ->
                            player.seekTo((f.coerceIn(0f, 1f) * liveDuration).toLong())
                            frame = -1
                            true
                        }
                    } else {
                        disabled()
                    }
                }
                .pointerInput(liveDuration) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (liveDuration <= 0) return@awaitEachGesture
                        down.consume()
                        touching = true
                        seekFrac = (down.position.x / size.width).coerceIn(0f, 1f)
                        val ticks = ScrubTicks(seekFrac)
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            seekFrac = (c.position.x / size.width).coerceIn(0f, 1f)
                            if (ticks.passed(seekFrac)) haptics.play(Cue.ScrubTick)
                        }
                        haptics.play(Cue.Release)
                        player.seekTo((seekFrac * liveDuration).toLong())
                        frame = -1
                        touching = false
                    }
                }
                .drawWithSeek(
                    fraction = ::fraction,
                    frame = { frame },
                    touch = { touchScale },
                    accent = accent,
                    knob = PText,
                    track = look.track?.let { Ytm.npText.copy(alpha = it) } ?: Ytm.npTrack,
                    look = look,
                ),
        ) {
            if (touching) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val x = (seekFrac * maxWidth.value - 22f).coerceIn(-6f, maxWidth.value - 40f)
                    // 34 over the drawn bar's top, which is 8 below this (48 tall) box's.
                    Text(
                        formatTime((seekFrac * liveDuration).toLong()),
                        color = Ytm.onNpText, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.offset(x = x.dp, y = (-26).dp).clip(Ytm.corners.thumb(9)).background(PText).padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (ticking) {
            // Waiting for the network: a short line between the times, in the dim color (Now Playing only).
            val waiting by ui.player.waitingForNetwork.collectAsState()
            SeekTimes(shownPos, duration, waiting = !compact && waiting && state.mediaId != null && state.computer == null, Modifier.graphicsLayer { alpha = timesAlpha.value })
        }
    }
}

/**
 * Which song the seek bar and its times show: [shownId] follows the playing song one ladder
 * step late, holding the old song's last place and length until then.
 */
internal class SongSwap(initialId: String?) {
    var shownId by mutableStateOf(initialId)
    /** The last place and length read for [shownId]; shown while the next song is held back. */
    var heldPositionMs = 0L
    var heldDurationMs = 0L

    /** Whether [currentId] is not shown yet (the old song's place and times still are). */
    fun held(currentId: String?): Boolean = currentId != shownId

    companion object {
        /** The title's step of the track-change ladder, in ms. */
        const val STEP_MS = 200
    }
}

/** The seek bar on the Lyrics screen: the same bar and times. */
@Composable
fun CompactSeek(state: PlayerState, ui: Ui) {
    SeekBar(state, ui, visible = ui.lyricsOpen, compact = true)
}

/**
 * Elapsed on the left, the song's length on the right (16 tall, more with large text). While
 * the player [waiting]s for the network, a short line says so between them; it fades in and
 * out over 200 ms, and nothing around it moves.
 */
@Composable
private fun SeekTimes(elapsedMs: Long, durationMs: Long, waiting: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val style = TextStyle(fontFamily = uiFont, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    val notice by animateFloatAsState(if (waiting) 1f else 0f, motion.fadeTween(200, ColorEase), label = "waitingNetwork")
    Row(modifier.fillMaxWidth().heightIn(min = 16.dp)) {
        Text(formatTime(elapsedMs), color = PDim, style = style)
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.TopCenter) {
            if (notice > 0f) {
                Text(
                    stringResource(R.string.waiting_for_network), color = PDim, style = style.copy(fontFeatureSettings = null),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = notice }.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        Text(if (durationMs > 0) formatTime(durationMs) else "", color = PDim, style = style, textAlign = TextAlign.End)
    }
}

private fun Modifier.drawWithSeek(
    fraction: () -> Float,
    /** Read so the bar is drawn again when it changes: the position it was last drawn for. */
    frame: () -> Long,
    touch: () -> Float,
    accent: Color,
    knob: Color,
    track: Color,
    look: SeekLook,
): Modifier = drawBehind {
        frame()
        val f = fraction()
        val dp = density
        // The bar's centerline: the middle of the box (16 into the drawn 32).
        val cy = size.height / 2f
        val w = size.width
        val s = touch()
        // How far the knob is in: a look without one has it only under a finger.
        val shown = if (look.knob) 1f else ((s - 1f) / 0.4f).coerceIn(0f, 1f)
        val gap = 5f * dp * shown
        val x = f * w
        val e = (x - gap).coerceAtLeast(0f)
        val barH = look.height * dp * s
        val barTop = cy - barH / 2
        val round = CornerRadius(look.radius * dp)
        // Unplayed track, from the knob (plus the gap) to the end.
        val from = (x + gap).coerceAtMost(w)
        if (from < w) drawRoundRect(track, Offset(from, barTop), Size(w - from, barH), round)
        // Played part: a flat bar up to the gap before the knob.
        if (e > 0f) {
            clipRect(0f, 0f, e, size.height) {
                drawRoundRect(accent, Offset(0f, barTop), Size(w, barH), round)
            }
        }
        if (shown == 0f) return@drawBehind
        // The knob, 16 taller than the bar.
        val full = (look.height + 16f) * dp
        val kh = (if (s > 1f) full + (s - 1f) / 0.4f * 8f * dp else full) * shown
        // Its shadow (0 2 8 at .35) keeps its edge on a pale bar.
        drawIntoCanvas { canvas ->
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = knob.toArgb()
                setShadowLayer(8f * dp / 2f, 0f, 2f * dp, android.graphics.Color.argb(89, 0, 0, 0))
            }
            canvas.nativeCanvas.drawRoundRect(x - 3f * dp, cy - kh / 2, x + 3f * dp, cy + kh / 2, 3f * dp, 3f * dp, paint)
        }
        drawRoundRect(knob, Offset(x - 3f * dp, cy - kh / 2), Size(6f * dp, kh), CornerRadius(3f * dp))
}
