package io.github.grapedjuice.ytmrs.ui.home

import io.github.grapedjuice.ytmrs.innertube.coverUrl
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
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
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.player.PlayerState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.em
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInRoot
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
        val top = feed.headingTop()
        val shelf = layout.listenShelf!!
        item(key = "title/listen", contentType = "title") { SectionTitle(shelf.title, m.padding(top = top, bottom = 10.dp), trailing = moreOf(shelf, ui)) }
        item(key = "listen") { Box(m) { ListenAgain(layout.listen, state, ui, cardMenu, onPlay = ui::playCard) { c, o -> openCard(c, ui, o) } } }
    }
}

/**
 * "Listen again" as a compact grid: columns of 4 rows that snap one at a time, the next column
 * peeking in from the right. The song that is loaded is lit where it is in it, and its button
 * pauses it.
 */
@Composable
private fun ListenAgain(feed: List<Card>, state: PlayerState, ui: Ui, onLongPress: (Card) -> Unit, onPlay: (Card) -> Unit, onOpen: (Card, Origin?) -> Unit) {
    val columns = remember(feed) { feed.chunked(LISTEN_ROWS) }
    // A new feed (a mood chip, a refresh) starts at its first column; the same feed keeps its place.
    val pager = key(feed) { rememberPagerState { columns.size } }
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
                for (card in columns[p]) {
                    val id = (card.target as? Target.Song)?.track?.id
                    val live = id != null && (id == state.mediaId || id == state.listedId)
                    ListenRow(
                        card, live, state.playWhenReady, busy = !live && ui.cardBusy == card.target,
                        onLongPress = { onLongPress(card) },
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
private fun ListenRow(card: Card, live: Boolean, playing: Boolean, busy: Boolean, onLongPress: () -> Unit, onPlay: () -> Unit, onClick: (Origin?) -> Unit) {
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
            val line = if (card.detail.isNotEmpty()) card.detail else kindWord(card.kind).orEmpty()
            if (line.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(line, color = Ytm.dim, fontSize = 12.sp, lineHeight = 1.2.em, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
        val pause = live && playing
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
