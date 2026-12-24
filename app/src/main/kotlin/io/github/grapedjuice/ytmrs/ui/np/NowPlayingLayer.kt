package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.player.QueueView
import io.github.grapedjuice.ytmrs.ui.Axis
import io.github.grapedjuice.ytmrs.ui.LocalSpec
import io.github.grapedjuice.ytmrs.ui.LyricsScreen
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.axisDrags
import io.github.grapedjuice.ytmrs.ui.blockPointers
import io.github.grapedjuice.ytmrs.ui.rememberSongLyrics

/**
 * Now Playing: the backdrop tinted from the cover, the top bar, a slot for the cover (the
 * cover itself is drawn by [CoverStage], so it can fly in from the mini player), the title,
 * the seek bar, the transport and the row of Lyrics, Up next, Sleep and Output. It slides
 * up with [Ui.np] and fades its parts in over the first half of the way.
 * [travel] is how far it sits below the screen when closed.
 */
@Composable
fun NowPlayingLayer(
    ui: Ui,
    state: PlayerState,
    queue: QueueView,
    travel: () -> Float,
    onCoverSlot: (Rect) -> Unit,
) {
    val p = ui.np
    val visible by remember { derivedStateOf { p.value > 0.002f } }
    val theme = Ytm.theme
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val player = ui.player
    val empty = state.mediaId == null
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val v = p.value.coerceIn(0f, 1f)
                translationY = (1f - v) * travel()
                alpha = if (p.value > 0.002f) ui.npFade.value else 0f
            }
            // Inside the slide, so the cover's slot is measured where it is when open.
            .onPlaced { root = it }
            .then(if (visible) Modifier.blockPointers() else Modifier),
    ) {
        if (!visible) return@Box
        // The backdrop fades in fast; the controls once it is a fifth of the way up.
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        val shown by lifecycle.currentStateAsState()
        // The lights drift only while a song plays, as the pages' tint does: paused, nothing redraws.
        NowPlayingBackdrop(theme, moving = state.isPlaying && shown.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED), modifier = Modifier.graphicsLayer { alpha = (p.value * 2.2f).coerceIn(0f, 1f) })
        val song = rememberSongLyrics(ui, queue)
        val lyr = ui.lyr
        Column(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = ((p.value - 0.2f) / 0.5f).coerceIn(0f, 1f) * (1f - lyr.value).coerceIn(0f, 1f) }
                // Dragging anywhere down closes it, following the finger.
                .pointerInput(Unit) {
                    axisDrags(
                        accept = { it == Axis.Y && p.value > 0.97f },
                        onDrag = { _, d -> ui.dragNowPlaying((1f - d.y.coerceAtLeast(0f) / travel()).coerceIn(0f, 1f)) },
                        onEnd = { _, v ->
                            val vy = v.y
                            val pv = -vy / travel()
                            if (p.value < 0.72f || vy > with(density) { 450.dp.toPx() }) ui.closeNowPlaying(pv) else ui.openNowPlaying(pv)
                        },
                    )
                },
        ) {
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(16.dp)
            TopBar(state, ui, queue)
            // The cover's place: centered in the room above the controls, never cut off.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp)) {
                val side = minOf(maxWidth, maxHeight - 40.dp).coerceAtLeast(0.dp) * LocalSpec.current.nowPlaying.size
                Box(
                    Modifier.align(Alignment.Center).offset(y = 4.dp).size(side)
                        .onPlaced { slot -> root?.let { r -> if (slot.isAttached && r.isAttached) onCoverSlot(r.localBoundingBoxOf(slot, clipBounds = false)) } },
                )
            }
            Column(Modifier.padding(horizontal = 24.dp)) {
                // A computer that is gone for the moment: its player goes gray until it is back.
                Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if (state.computer?.connected == false) 0.45f else 1f }) {
                    Meta(state, queue, ui, empty, song)
                    Spacer(Modifier.height(16.dp))
                    val jump = rememberSongJump(player, state)
                    SeekBar(state, ui, visible, jump = jump)
                    Spacer(Modifier.height(10.dp))
                    Transport(state, ui, empty, jump)
                }
                Spacer(Modifier.height(16.dp))
                Actions(ui, queue, empty, away = state.computer != null)
                Spacer(Modifier.height(navInset + 14.dp))
            }
        }
        // The Lyrics screen crossfades over the player; the cover flies to its corner (CoverStage).
        val lyricsShown by remember { derivedStateOf { lyr.value > 0.01f } }
        if (lyricsShown) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = lyr.value.coerceIn(0f, 1f) }
                    .then(if (ui.lyricsOpen) Modifier.blockPointers() else Modifier),
            ) {
                LyricsScreen(ui, state, queue, song, shown = ui.lyricsOpen && p.value > 0.97f)
            }
        }
    }
}
