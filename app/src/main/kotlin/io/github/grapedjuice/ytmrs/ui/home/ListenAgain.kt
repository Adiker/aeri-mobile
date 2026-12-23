package io.github.grapedjuice.ytmrs.ui.home

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import io.github.grapedjuice.ytmrs.innertube.coverUrl
import kotlinx.coroutines.delay
import io.github.grapedjuice.ytmrs.innertube.Thumb
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.ItemKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.PlayerState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.setValue
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.em
import io.github.grapedjuice.ytmrs.player.toTrack
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInRoot
import io.github.grapedjuice.ytmrs.ui.np.formatTime
import io.github.grapedjuice.ytmrs.ui.BusyRing
import io.github.grapedjuice.ytmrs.ui.CoverPx
import io.github.grapedjuice.ytmrs.ui.Cue
import io.github.grapedjuice.ytmrs.ui.LocalHaptics
import io.github.grapedjuice.ytmrs.ui.Origin
import io.github.grapedjuice.ytmrs.ui.PlayPauseGlyph
import io.github.grapedjuice.ytmrs.ui.PressScale
import io.github.grapedjuice.ytmrs.ui.SectionTitle
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.coverPx
import io.github.grapedjuice.ytmrs.ui.kindWord
import io.github.grapedjuice.ytmrs.ui.openCard
import io.github.grapedjuice.ytmrs.ui.playCard

/** The feed's "Listen again" shelf, as the compact grid. */
internal val listenAgainSection = HomeSection { feed ->
    val layout = feed.layout ?: return@HomeSection
    val state = feed.state
    val ui = feed.ui
    val cardMenu = feed.cardMenu
    if (layout.listen.isNotEmpty()) {
        val m = feed.next()
        item { SectionTitle(layout.listenShelf!!.title, m.padding(top = 12.dp, bottom = 10.dp), size = 22.sp) }
        item { Box(m) { ListenAgain(layout.listen, state, ui, cardMenu, onPlay = ui::playCard) { c, o -> openCard(c, ui, o) } } }
    }
}

/**
 * "Listen again" as a compact grid: columns of 4 rows that snap one at a time, the next column
 * peeking in from the right. While a song is loaded the first row is it, tagged "Continue";
 * tapping it opens Now Playing.
 */
@Composable
private fun ListenAgain(feed: List<Card>, state: PlayerState, ui: Ui, onLongPress: (Card) -> Unit, onPlay: (Card) -> Unit, onOpen: (Card, Origin?) -> Unit) {
    val playing = state.mediaId
    val cards = remember(feed, playing, state.listedId, state.title, state.artworkUri) {
        val now = if (playing != null) {
            listOf(Card(state.title.orEmpty(), state.artist.orEmpty(), listOfNotNull(state.artworkUri?.let { Thumb(it, 1200, 1200) }), Target.Song(Track(playing, state.title.orEmpty())), round = false, kind = ItemKind.Song, detail = state.artist.orEmpty()))
        } else {
            emptyList()
        }
        now + feed.filter { c ->
            val id = (c.target as? Target.Song)?.track?.id
            playing == null || id == null || (id != playing && id != state.listedId)
        }
    }
    val columns = remember(cards) { cards.chunked(LISTEN_ROWS) }
    // A new feed (a mood chip, a refresh) starts at its first column; the same feed keeps its place.
    val pager = key(feed) { rememberPagerState { columns.size } }
    // The time left in the song on the "Continue" tag, read once a second while it plays.
    var posMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(playing, state.playWhenReady, state.durationMs, state.jumps) {
        while (true) {
            posMs = ui.player.positionMs()
            if (!state.playWhenReady) break
            delay(1000L - posMs % 1000L + 20L)
        }
    }
    val left = if (playing != null && state.durationMs > 0) formatTime((state.durationMs - posMs).coerceAtLeast(0L)) else null
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columnWidth = listenColumnWidth(maxWidth)
        HorizontalPager(
            state = pager,
            pageSize = PageSize.Fixed(columnWidth),
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top,
        ) { p ->
            Column(Modifier.width(columnWidth), verticalArrangement = Arrangement.spacedBy(LISTEN_GAP)) {
                columns[p].forEachIndexed { r, card ->
                    val live = playing != null && p == 0 && r == 0
                    ListenRow(
                        card, live, if (live) left else null, state.isPlaying, busy = !live && ui.cardBusy == card.target,
                        onLongPress = { if (!live) onLongPress(card) else ui.player.queue.value.current?.let { ui.openMenu(it.item.toTrack()) } },
                        onPlay = if (live) ui.player::togglePlayPause else ({ onPlay(card) }),
                    ) { o -> if (live) ui.openNowPlaying() else onOpen(card, o) }
                }
            }
        }
    }
}

private const val LISTEN_ROWS = 4
private val LISTEN_GAP = 10.dp
private val LISTEN_COVER = 48.dp

/** A column about 250 wide, narrower on a small screen so the next one still peeks in. */
private fun listenColumnWidth(maxWidth: androidx.compose.ui.unit.Dp) = minOf(250.dp, maxWidth - 72.dp)

/** One "Listen again" row: a 48 cover, the title over its line, and a small play button. */
@Composable
private fun ListenRow(card: Card, live: Boolean, left: String?, isPlaying: Boolean, busy: Boolean, onLongPress: () -> Unit, onPlay: () -> Unit, onClick: (Origin?) -> Unit) {
    // Where the cover is, so an album or playlist can fly from it into its page.
    val placed = remember { arrayOf(Rect.Zero) }
    val px = coverPx(LISTEN_COVER)
    val shape = if (card.round) CircleShape else Ytm.corners.thumb(8)
    Row(
        Modifier.fillMaxWidth().heightIn(min = LISTEN_COVER).clip(Ytm.corners.thumb(8))
            .combinedClickable(onLongClickLabel = stringResource(R.string.more_options), onLongClick = onLongPress, onClick = {
                onClick(if (card.round) null else Origin(placed[0], coverUrl(card.thumbs, px), 8f))
            }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverPx(card.thumbs, px, Modifier.size(LISTEN_COVER).onPlaced { placed[0] = it.boundsInRoot() }, shape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                card.title, color = if (live) Ytm.accent else Ytm.text, fontSize = 14.sp, lineHeight = 1.2.em,
                fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            )
            val line = when {
                live -> if (left != null) stringResource(R.string.continue_left, left) else stringResource(R.string.continue_listening)
                card.detail.isNotEmpty() -> card.detail
                else -> kindWord(card.kind).orEmpty()
            }
            if (line.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(line, color = Ytm.dim, fontSize = 12.sp, lineHeight = 1.2.em, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        val pause = live && isPlaying
        // Named, so a screen reader says what plays: "Play Yugure", not one "Play" after another.
        val playLabel = stringResource(if (pause) R.string.pause_name else R.string.play_name, card.title)
        // The button is drawn 30 at the row's end, as before; its touch area is 48 square and
        // takes in the 10 gap before it. It shrinks a little while held, as the design's play buttons do.
        val press = remember { MutableInteractionSource() }
        val haptics = LocalHaptics.current
        Box(
            Modifier.size(48.dp)
                .clickable(press, indication = null, onClickLabel = playLabel, role = Role.Button) { haptics.play(if (pause) Cue.Pause else Cue.Play); onPlay() }
                .semantics { contentDescription = playLabel },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(
                Modifier.size(30.dp).indication(press, PressScale).clip(CircleShape).background(Ytm.surface2),
                contentAlignment = Alignment.Center,
            ) {
                // While an album's, playlist's or artist's songs load, a small spinner in its place.
                if (busy) {
                    BusyRing(Ytm.text, 16.dp, 2.dp)
                } else {
                    PlayPauseGlyph(pause, Ytm.text, 16.dp, solid = true)
                }
            }
        }
    }
}

/** The grid's shape while Home loads: the heading and rows of the same size, still. */
@Composable
internal fun ListenSkeleton(modifier: Modifier = Modifier) {
    val fill = Ytm.placeholder
    Column(modifier) {
        // As tall as the heading it stands for: 12 above, 32 for the title, 10 under.
        Box(Modifier.padding(start = 16.dp, top = 18.dp, bottom = 16.dp).size(width = 140.dp, height = 20.dp).clip(RoundedCornerShape(6.dp)).background(fill))
        BoxWithConstraints(Modifier.fillMaxWidth().clipToBounds()) {
            val columnWidth = listenColumnWidth(maxWidth)
            // Two columns, the second peeking in past the edge as the grid's does.
            Row(
                Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(2) {
                    Column(Modifier.width(columnWidth), verticalArrangement = Arrangement.spacedBy(LISTEN_GAP)) {
                        repeat(LISTEN_ROWS) { r ->
                            Row(Modifier.fillMaxWidth().height(LISTEN_COVER), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(LISTEN_COVER).clip(Ytm.corners.thumb(8)).background(fill))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Box(Modifier.fillMaxWidth(if (r % 2 == 0) 0.72f else 0.56f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(fill))
                                    Spacer(Modifier.height(7.dp))
                                    Box(Modifier.fillMaxWidth(0.4f).height(10.dp).clip(RoundedCornerShape(4.dp)).background(fill))
                                }
                                Spacer(Modifier.width(10.dp))
                                Box(Modifier.size(30.dp).clip(CircleShape).background(fill))
                            }
                        }
                    }
                }
            }
        }
    }
}
