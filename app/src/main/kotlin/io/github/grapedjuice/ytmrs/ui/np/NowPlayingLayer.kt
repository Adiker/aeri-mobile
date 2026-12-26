package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.foundation.layout.Box
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.player.QueueView
import io.github.grapedjuice.ytmrs.ui.CoverSwipe
import io.github.grapedjuice.ytmrs.ui.LyricsScreen
import io.github.grapedjuice.ytmrs.ui.PreviewShown
import io.github.grapedjuice.ytmrs.ui.PreviewWhole
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.blockPointers
import io.github.grapedjuice.ytmrs.ui.coverSwipe
import io.github.grapedjuice.ytmrs.ui.glass.GlassOver
import io.github.grapedjuice.ytmrs.ui.glass.glassSource
import io.github.grapedjuice.ytmrs.ui.glass.rememberGlassLayer
import io.github.grapedjuice.ytmrs.ui.rememberSongLyrics
import kotlin.math.roundToInt

/**
 * Now Playing: the backdrop tinted from the cover, the top bar, a slot for the cover (the
 * cover itself is drawn by [CoverStage], so it can fly in from the mini player), the title,
 * the seek bar, the transport and the row of Lyrics, Up next and Play on.
 *
 * It is laid out once, as big as the screen, and is a part of the [PlayerSheet], which cuts it to its
 * shape: on the way it only goes down with that shape's top edge and fades. While it is closed
 * ([awake] false) it may be kept ready, and then nothing in it goes on. [swipe] is the cover's.
 */
@Composable
internal fun NowPlayingLayer(ui: Ui, state: PlayerState, queue: QueueView, geo: PlayerGeometry, swipe: CoverSwipe, awake: Boolean) {
    val p = ui.np
    val theme = Ytm.theme
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val player = ui.player
    val empty = state.mediaId == null

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = ui.npFade.value }
            .then(if (awake) Modifier else Modifier.clearAndSetSemantics {}),
    ) {
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        val shown by lifecycle.currentStateAsState()
        // What the glass over the player shows, in the look that has any: the background alone, and only while this is up.
        val under = if (awake) rememberGlassLayer() else null
        // What moves in it does only while a song plays: paused, nothing redraws.
        NowPlayingBackdrop(
            theme, moving = awake && state.isPlaying && shown.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED),
            modifier = Modifier.graphicsLayer {
                translationY = geo.top
                alpha = backdropAlpha(p.value)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }.glassSource(under),
        )
        val song = rememberSongLyrics(ui, queue, up = awake)
        val lyr = ui.lyr
        GlassOver(under) { Column(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    translationY = geo.top
                    alpha = partsAlpha(p.value) * (1f - lyr.value).coerceIn(0f, 1f)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                // Inside what moves, so the cover's slot is measured where it is when open.
                .onPlaced { root = it },
        ) {
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(16.dp)
            TopBar(state, ui, queue)
            // The cover's place, centered in the room above the controls and never cut off, and the controls,
            // which are lifted off the bottom by a part of the room the cover leaves.
            Layout(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                content = {
                    Box(
                        Modifier
                            .onGloballyPositioned { slot -> root?.let { r -> if (r.isAttached) geo.bigCover = r.localBoundingBoxOf(slot, clipBounds = false) } }
                            .coverSwipe(ui, queue, geo, swipe),
                    )
                    Column(Modifier.padding(horizontal = 24.dp)) {
                        // A computer that is gone for the moment: its player goes gray until it is back.
                        Column(Modifier.fillMaxWidth().graphicsLayer { alpha = if (state.computer?.connected == false) 0.45f else 1f }) {
                            Meta(state, queue, ui, empty, song)
                            Spacer(
                                Modifier.height(16.dp).onGloballyPositioned { gap ->
                                    root?.let { r -> if (r.isAttached) ui.npToastRoom = r.size.height - r.localPositionOf(gap, Offset.Zero).y }
                                },
                            )
                            val jump = rememberSongJump(player, state)
                            SeekBar(state, ui, visible = awake, jump = jump)
                            Spacer(Modifier.height(10.dp))
                            Transport(state, ui, empty, jump)
                        }
                        Spacer(Modifier.height(16.dp))
                        Actions(ui, queue, empty, away = state.computer != null)
                        Spacer(Modifier.height(navInset + 14.dp))
                    }
                },
            ) { (slot, controls), constraints ->
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                val below = controls.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = height))
                val room = height - below.height
                fun coverSide(room: Int) = minOf(width - 48.dp.roundToPx(), room - COVER_AIR.roundToPx()).coerceAtLeast(0)
                // The lift goes by the room with the lyrics line there, so that nothing moves more for a song without one.
                val whole = below[PreviewWhole]
                val steady = if (whole == AlignmentLine.Unspecified) room else room - (whole - below[PreviewShown])
                val lift = controlsLift((steady - coverSide(steady)).toDp()).roundToPx()
                val side = coverSide(room)
                val cover = slot.measure(Constraints.fixed(side, side))
                layout(width, height) {
                    cover.place((width - side) / 2, ((room - lift - side) / 2f).roundToInt() + 4.dp.roundToPx())
                    below.place(0, room - lift)
                }
            }
        } }
        // The Lyrics screen crossfades over the player; the cover flies to its corner (CoverStage).
        val lyricsShown by remember { derivedStateOf { lyr.value > 0.01f } }
        if (lyricsShown) {
            val up by remember { derivedStateOf { p.value > 0.97f } }
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        translationY = geo.top
                        alpha = partsAlpha(p.value) * lyr.value.coerceIn(0f, 1f)
                    }
                    .then(if (ui.lyricsOpen) Modifier.blockPointers() else Modifier),
            ) {
                GlassOver(under) { LyricsScreen(ui, state, queue, song, shown = ui.lyricsOpen && up) }
            }
        }
    }
}

/** The room the cover always has around it, over and under together. */
private val COVER_AIR = 40.dp

/**
 * How far the controls are lifted off the bottom, for the [spare] room between the top bar and them that the
 * cover's side doesn't take: three quarters of what is more than [COVER_AIR], 96 at most.
 */
internal fun controlsLift(spare: Dp): Dp = ((spare - COVER_AIR) * 0.75f).coerceIn(0.dp, 96.dp)
