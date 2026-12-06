package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import io.github.grapedjuice.ytmrs.innertube.coverUrl
import kotlinx.coroutines.delay
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.player.PlaySource
import io.github.grapedjuice.ytmrs.player.SourceKind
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.Chip
import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.innertube.ItemKind
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.PlayerController
import io.github.grapedjuice.ytmrs.player.PlayerState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.setValue
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.unit.em
import io.github.grapedjuice.ytmrs.player.toTrack
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.boundsInRoot

/** Home's parts, picked from the feed: the "Listen again" grid, the speed dial, and the other shelves. */
private class HomeLayout(page: HomePage) {
    /** The first song shelf (Quick picks): the speed dial. */
    val dialShelf: Shelf? = page.shelves.firstOrNull { it.kind is ShelfKind.Songs }
    val dial: List<Track> = (dialShelf?.kind as? ShelfKind.Songs)?.tracks?.take(8).orEmpty()

    /** The first shelf of playable square cards ("Listen again"): the compact grid, up to 6 columns of 4. */
    val listenShelf: Shelf? = page.shelves.firstOrNull { s ->
        val k = s.kind
        k is ShelfKind.Cards && k.cards.count { !it.round } >= 3
    }
    val listen: List<Card> = (listenShelf?.kind as? ShelfKind.Cards)?.cards?.take(24).orEmpty()

    val rest: List<Shelf> = page.shelves.filter { it !== dialShelf && it !== listenShelf }
}

@Composable
fun HomeScreen(model: AppModel, player: PlayerController, state: PlayerState, list: LazyListState) {
    val home by model.home.collectAsState()
    val page = (home as? Load.Ready)?.value
    // Worked out once per page, not on every recomposition.
    val hideExplicit = LocalHideExplicit.current
    val layout = remember(page, hideExplicit) { page?.let { HomeLayout(Explicit.home(it, hideExplicit)) } }
    val ui = LocalUi.current
    val menu: (Track) -> Unit = { ui.openMenu(it) }
    // A song's menu, or an album's, playlist's or artist's.
    val cardMenu: (Card) -> Unit = { c -> ui.openCardMenu(c) }
    // The blocks (chips, listen again, speed dial, shelves) cascade in when a feed arrives.
    // Which feed shows (Home or a mood chip's) and how it starts: more shelves arriving under it, or
    // the same feed sent again, appear in place; another feed cascades in, once.
    val feedKey = remember(page) { page?.let { p -> listOf(p.chips.firstOrNull { it.selected }?.params, p.shelves.firstOrNull()?.title) } }
    val cascade = rememberCascade(feedKey)
    // The chips stay put while a mood loads, the tapped one lit; only the feed under them swaps.
    var chips by remember { mutableStateOf(page?.chips.orEmpty()) }
    if (page != null && page.chips.isNotEmpty() && page.chips != chips) chips = page.chips
    // They cascade in with the first feed only.
    var firstFeed by remember { mutableStateOf<Any?>(null) }
    var chipsSettled by remember { mutableStateOf(false) }
    if (feedKey != null) {
        if (firstFeed == null) firstFeed = feedKey else if (feedKey != firstFeed) chipsSettled = true
    }
    val pick: (String?) -> Unit = { params ->
        chips = chips.map { it.copy(selected = it.params == params && !it.selected) }
        model.loadHome(params)
    }
    val online by model.services.online.collectAsState()
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = dockPadding()) {
        // Counted afresh each time the list is built.
        var block = 0
        fun Modifier.next(): Modifier = cascade(cascade, block++)
        item { Header(model) }
        item(key = "offline") {
            // Downloaded songs are in the Library, which opens on them while offline.
            if (!online) OfflineNotice { ui.nav.select(Tab.Library) }
        }
        // Not cascading again once shown: a mood swaps the feed under them.
        if (chips.isNotEmpty()) {
            val m = if (home is Load.Ready && !chipsSettled) Modifier.next() else Modifier
            item(key = "chips") { Box(m) { Chips(chips, onPick = pick) } }
        }
        when (val h = home) {
            is Load.Loading -> item { ListenSkeleton() }
            // Offline, the notice above says why: one message, and Try again under it.
            is Load.Failed -> item { Failed(if (online) h.message else null, onRetry = { model.loadHome() }) }
            is Load.Ready -> if (page != null && layout != null) {
                if (layout.listen.isNotEmpty()) {
                    val m = Modifier.next()
                    item { SectionTitle(layout.listenShelf!!.title, m.padding(top = 12.dp, bottom = 10.dp), size = 22.sp) }
                    item { Box(m) { ListenAgain(layout.listen, state, ui, cardMenu, onPlay = ui::playCard) { c, o -> openCard(c, ui, o) } } }
                }
                if (layout.dial.isNotEmpty()) {
                    val m = Modifier.next()
                    item { SectionTitle(stringResource(R.string.speed_dial), m.padding(top = if (layout.listen.isEmpty()) 12.dp else 24.dp, bottom = 10.dp), size = 22.sp) }
                    item {
                        val source = PlaySource(SourceKind.Songs, stringResource(R.string.speed_dial))
                        Box(m) {
                            SpeedDial(
                                layout.dial, state.mediaId, onPlay = player::play, onLongPress = menu,
                                onShuffle = { player.play(layout.dial.shuffled(), 0, source) },
                            )
                        }
                    }
                }
                for (shelf in layout.rest) {
                    val m = Modifier.next()
                    item { SectionTitle(shelf.title, m.padding(top = 24.dp, bottom = 10.dp)) }
                    item { Box(m) { ShelfRow(shelf, model, player, cardMenu) } }
                }
            }
        }
    }
}

@Composable
private fun Header(model: AppModel) {
    val ui = LocalUi.current
    Row(
        Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo()
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.app_name), color = Ytm.text, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.03).em, modifier = Modifier.weight(1f))
        AvatarButton(model) { ui.go(Route.Settings()) }
    }
}

/** A red disc with a play triangle in a ring. */
@Composable
private fun Logo() {
    Canvas(Modifier.size(28.dp)) {
        drawCircle(Ytm.logo)
        drawCircle(Color.White, radius = size.minDimension * 0.30f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = size.minDimension * 0.07f))
        val s = size.minDimension
        val tri = Path().apply {
            moveTo(s * 0.43f, s * 0.38f)
            lineTo(s * 0.64f, s * 0.5f)
            lineTo(s * 0.43f, s * 0.62f)
            close()
        }
        drawPath(tri, Color.White)
    }
}

@Composable
private fun Chips(chips: List<Chip>, onPick: (String?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chips) { chip ->
            val theme = Ytm.theme
            Box(
                Modifier.heightIn(min = 36.dp).clip(CircleShape)
                    .tokenBackground(theme) { if (chip.selected) it.chipSelBg else it.chipBg }
                    .clickable { onPick(chip.params) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(chip.title, color = if (chip.selected) Ytm.theme.to.chipSelFg else Ytm.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            }
        }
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
    val cards = remember(feed, playing, state.title, state.artworkUri) {
        val now = if (playing != null) {
            listOf(Card(state.title.orEmpty(), state.artist.orEmpty(), listOfNotNull(state.artworkUri?.let { Thumb(it, 1200, 1200) }), Target.Song(Track(playing, state.title.orEmpty())), round = false, kind = ItemKind.Song, detail = state.artist.orEmpty()))
        } else {
            emptyList()
        }
        now + feed.filter { playing == null || (it.target as? Target.Song)?.track?.id != playing }
    }
    val columns = remember(cards) { cards.chunked(LISTEN_ROWS) }
    // A new feed (a mood chip, a refresh) starts at its first column; the same feed keeps its place.
    val pager = key(feed) { rememberPagerState { columns.size } }
    // The time left in the song on the "Continue" tag, read once a second while it plays.
    var posMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(playing, state.playWhenReady, state.durationMs) {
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
    val shape = if (card.round) CircleShape else RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = LISTEN_COVER).clip(RoundedCornerShape(8.dp))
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
        Box(
            Modifier.size(48.dp)
                .clickable(press, indication = null, onClickLabel = playLabel, role = Role.Button, onClick = onPlay)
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
private fun ListenSkeleton(modifier: Modifier = Modifier) {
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
                                Box(Modifier.size(LISTEN_COVER).clip(RoundedCornerShape(8.dp)).background(fill))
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

/** A 3 x 3 grid of the feed's first songs; the last tile shuffles them. */
@Composable
private fun SpeedDial(tracks: List<Track>, playing: String?, onPlay: (Track) -> Unit, onLongPress: (Track) -> Unit, onShuffle: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in 0 until 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (col in 0 until 3) {
                    val i = row * 3 + col
                    val tile = Modifier.weight(1f).aspectRatio(1f)
                    when {
                        i < tracks.size && i < 8 -> DialTile(tracks[i], tracks[i].id == playing, tile, { onLongPress(tracks[i]) }) { onPlay(tracks[i]) }
                        i == 8 -> ShuffleTile(tile, onShuffle)
                        else -> Spacer(tile)
                    }
                }
            }
        }
    }
}

/**
 * The shade under a speed dial title: clear down to 45% of the tile, then easing in to 75%
 * black at the bottom. The ease (smoothstep, in 12 steps) starts flat, so no edge shows where
 * the shade begins, even on a white cover.
 */
private val DialScrim: Brush = run {
    val start = 0.45f
    val steps = 12
    val stops = Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val eased = t * t * (3f - 2f * t)
        (start + (1f - start) * t) to Color.Black.copy(alpha = 0.75f * eased)
    }
    Brush.verticalGradient(0f to Color.Transparent, *stops)
}

@Composable
private fun DialTile(t: Track, playing: Boolean, modifier: Modifier, onLongPress: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(modifier.clip(shape).combinedClickable(onLongClick = onLongPress, onClick = onClick)) {
        Cover(t.thumbs, (windowWidth() - 48.dp) / 3, Modifier.fillMaxSize(), shape)
        Box(Modifier.fillMaxSize().background(DialScrim))
        Text(
            t.title,
            color = if (playing) Ytm.accent else Color.White,
            fontSize = 12.5.sp,
            lineHeight = 1.15.em,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 8.dp, bottom = 9.dp),
        )
    }
}

@Composable
private fun ShuffleTile(modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier.clip(shape).background(Ytm.accentSoft).border(1.dp, Ytm.line, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Shuffle, contentDescription = null, tint = Ytm.accent, modifier = Modifier.padding(bottom = 14.dp).size(30.dp))
        Text(
            stringResource(R.string.shuffle_all), color = Ytm.text.copy(alpha = 0.9f), fontSize = 12.5.sp, lineHeight = 1.15.em,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp),
        )
    }
}

@Composable
private fun ShelfRow(shelf: Shelf, model: AppModel, player: PlayerController, onLongPress: (Card) -> Unit) {
    val ui = LocalUi.current
    when (val k = shelf.kind) {
        is ShelfKind.Cards -> CardRow(k.cards, onLongPress = onLongPress) { c, o -> openCard(c, ui, o) }
        is ShelfKind.Songs -> {
            val cards = remember(k) { k.tracks.map { t -> Card(t.title, t.artistLine, t.thumbs, Target.Song(t), round = false, kind = ItemKind.Song, detail = t.artistLine) } }
            CardRow(cards, onLongPress = onLongPress) { c, o -> openCard(c, ui, o) }
        }
    }
}
