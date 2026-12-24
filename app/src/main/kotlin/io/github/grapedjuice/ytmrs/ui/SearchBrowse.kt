package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import io.github.grapedjuice.ytmrs.innertube.coverUrl
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.Charts
import io.github.grapedjuice.ytmrs.innertube.MoodGroup
import io.github.grapedjuice.ytmrs.innertube.Track
import kotlin.math.cos
import kotlin.math.sin

/** What Search shows before anything is typed: Moods & genres, Charts and New releases. */
class Browse(val moods: State<Load<List<MoodGroup>>>, val charts: State<Load<Charts>>, val releases: State<Load<List<Card>>>, val retryMoods: () -> Unit)

@Composable
fun rememberBrowse(model: AppModel): Browse {
    val moods = remember { model.pages.moods() }
    val charts = remember { model.pages.charts() }
    val releases = remember { model.pages.newReleases() }
    return Browse(moods.state.collectAsState(), charts.state.collectAsState(), releases.state.collectAsState()) { moods.load() }
}

/** The chips over the results: All, then one kind each. */
@Composable
fun FilterChips(selected: SearchFilter, podcasts: Boolean, onPick: (SearchFilter) -> Unit) {
    val theme = Ytm.theme
    LazyRow(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(if (podcasts) CHIPS + PODCAST_CHIPS else CHIPS) { f ->
            val on = f == selected
            // Drawn 36 tall, tapped in 48 ([minTouchTarget]); the press shows on the drawn chip only.
            val press = remember { MutableInteractionSource() }
            Box(
                Modifier.height(36.dp).minTouchTarget().clickable(interactionSource = press, indication = null) { onPick(f) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.height(36.dp).clip(CircleShape)
                        .tokenBackground(theme) { if (on) it.chipSelBg else it.chipBg }
                        .indication(press, LocalIndication.current)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(f.label()), color = if (on) Ytm.chipSelFg else Ytm.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        // Videos on its own, after a rule: a toggle with a check, off back to everything.
        item {
            Box(Modifier.width(1.dp).height(20.dp).background(Ytm.line2))
        }
        item {
            val on = selected == SearchFilter.Videos
            // Drawn 36 tall, tapped in 48 ([minTouchTarget]); the press shows on the drawn chip only.
            val press = remember { MutableInteractionSource() }
            Box(
                Modifier.height(36.dp).minTouchTarget()
                    .toggleable(on, interactionSource = press, indication = null, role = Role.Switch) { onPick(if (it) SearchFilter.Videos else SearchFilter.All) },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier.height(36.dp).clip(CircleShape)
                        .tokenBackground(theme) { if (on) it.chipSelBg else it.chipBg }
                        .indication(press, LocalIndication.current)
                        .padding(start = if (on) 12.dp else 16.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (on) {
                        Icon(Icons.Check, contentDescription = null, tint = Ytm.chipSelFg, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(stringResource(R.string.videos), color = if (on) Ytm.chipSelFg else Ytm.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** The kinds as chips, in the design's order; Videos is a separate toggle after them. */
private val CHIPS = listOf(SearchFilter.All, SearchFilter.Songs, SearchFilter.Albums, SearchFilter.Artists, SearchFilter.Playlists)
private val PODCAST_CHIPS = SearchFilter.entries.filter { it.podcasts }

private fun SearchFilter.label(): Int = when (this) {
    SearchFilter.All -> R.string.filter_all
    SearchFilter.Songs -> R.string.songs
    SearchFilter.Videos -> R.string.videos
    SearchFilter.Albums -> R.string.albums
    SearchFilter.Artists -> R.string.artists
    SearchFilter.Playlists -> R.string.playlists
    SearchFilter.Podcasts -> R.string.podcasts
    SearchFilter.Episodes -> R.string.episodes
}

/** One kind of result, as a list that loads more as it is scrolled. Its first rows come in with [arrival]. */
internal fun LazyListScope.filteredItems(load: Load<Paged<Unit, *>>?, playing: String?, ui: Ui, arrival: Cascade, onRetry: () -> Unit, onAll: () -> Unit) {
    when (load) {
        null, is Load.Loading -> item(key = "f-loading") { Loading() }
        is Load.Failed -> item(key = "f-failed") { Failed(load.message, onRetry = onRetry) }
        is Load.Ready -> {
            val p = load.value
            if (p.items.isEmpty()) {
                // Another kind may have it: back to everything.
                item(key = "f-none") { EmptyPage(Icons.Search, stringResource(R.string.no_results), action = stringResource(R.string.search_everything), onAction = onAll) }
                return
            }
            items(p.items.size, key = { "f$it" }) { i ->
                Box(Modifier.arrive(arrival, i)) {
                    when (val x = p.items[i]) {
                        is Track -> SongRow(x, x.id == playing, onClick = { ui.player.play(x) })
                        is Card -> CardListRow(x) { o -> openCard(x, ui, o) }
                    }
                }
            }
            if (p.busy) item(key = "f-busy") { Loading(rows = 2) }
        }
    }
}

/** A card as a 64 row: its cover (round for an artist), its title and its line. A long press opens its menu. */
@Composable
fun CardListRow(c: Card, onClick: (Origin?) -> Unit) {
    val ui = LocalUi.current
    // Where the cover is, so an album or playlist can fly from it into its page.
    val placed = remember { arrayOf(androidx.compose.ui.geometry.Rect.Zero) }
    val rowPx = coverPx(48.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).combinedClickable(onLongClick = { ui.openCardMenu(c) }) {
            onClick(if (c.round || placed[0].width <= 0f) null else Origin(placed[0], coverUrl(c.thumbs, rowPx), 12f))
        }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(c.thumbs, 48.dp, Modifier.size(48.dp).onPlaced { placed[0] = it.boundsInRoot() }, if (c.round) CircleShape else Ytm.corners.thumb(12))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            val line = cardLine(c, withKind = true)
            if (line.isNotEmpty()) ExactLinks { Text(linkedText(line, c.links), color = Ytm.dim, style = tight(13.sp, FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        if (c.target is io.github.grapedjuice.ytmrs.innertube.Target.Song) {
            RowMore { (c.target as io.github.grapedjuice.ytmrs.innertube.Target.Song).let { ui.openMenu(it.track) } }
        }
    }
}

private const val MOODS_SHOWN = 8

/** Moods & genres as color tiles, two by two; the charts; new releases. */
fun LazyListScope.browseItems(b: Browse, ui: Ui) {
    when (val m = b.moods.value) {
        is Load.Ready -> if (m.value.isNotEmpty()) {
            item(key = "moods-title") { SectionTitle(stringResource(R.string.moods_genres), Modifier.padding(top = 16.dp, bottom = 10.dp)) }
            for (g in m.value) moodGroup(g, ui)
        }
        is Load.Failed -> item(key = "moods-failed") { Failed(m.message, onRetry = b.retryMoods) }
        Load.Loading -> item(key = "moods-loading") { Loading() }
    }
    (b.charts.value as? Load.Ready)?.value?.let { c ->
        if (c.playlists.isNotEmpty()) {
            item(key = "charts-title") {
                SectionTitle(stringResource(R.string.charts), Modifier.padding(top = 10.dp, bottom = 10.dp)) { MorePill { ui.go(Route.Charts) } }
            }
            item(key = "charts") { ChartRow(c.playlists, ui) }
        }
    }
    (b.releases.value as? Load.Ready)?.value?.let { cards ->
        if (cards.isNotEmpty()) {
            item(key = "new-title") {
                val title = stringResource(R.string.new_releases)
                SectionTitle(title, Modifier.padding(top = 24.dp, bottom = 10.dp)) { MorePill { ui.go(Route.Cards(title, cards)) } }
            }
            item(key = "new") { CardRow(cards) { c, o -> openCard(c, ui, o) } }
        }
    }
}

private fun LazyListScope.moodGroup(g: MoodGroup, ui: Ui) {
    item(key = "mg-${g.title}") {
        Text(
            g.title, color = Ytm.dim, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.02.em,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        )
    }
    item(key = "mgt-${g.title}") {
        val open = remember { mutableStateMapOf<String, Boolean>() }
        val all = open[g.title] == true
        val shown = if (all) g.moods else g.moods.take(MOODS_SHOWN)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (row in shown.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (mood in row) MoodTile(mood.title, Color(mood.color), Modifier.weight(1f)) { ui.go(Route.Mood(mood.params, mood.title, mood.color)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (g.moods.size > MOODS_SHOWN) {
                Row(
                    Modifier.minTouchTarget().clip(Ytm.corners.thumb(12)).clickable { open[g.title] = !all }.padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(if (all) R.string.show_less else R.string.see_all), color = Ytm.dim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(2.dp))
                    Icon(if (all) Icons.ChevronDown else Icons.ChevronRight, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

/** A mood: a 52 tile with the mood's color washed across it from the left and a 5 stripe at its edge. */
@Composable
fun MoodTile(title: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    val theme = Ytm.theme
    Box(
        modifier.heightIn(min = 52.dp).clip(Ytm.corners.thumb(12))
            .tokenBackground(theme) { it.surface }
            .drawBehind {
                // The mockup's 100deg gradient: from the left, a little downward.
                val a = Math.toRadians(100.0 - 90.0)
                val dx = cos(a).toFloat() * size.width
                val dy = sin(a).toFloat() * size.width
                drawRect(Brush.linearGradient(0f to color.copy(alpha = 0.34f), 0.7f to color.copy(alpha = 0.12f), start = Offset.Zero, end = Offset(dx, dy)))
                drawRect(color, size = size.copy(width = 5.dp.toPx()))
            }
            .clickable(onClick = onClick)
            .padding(start = 17.dp, end = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(title, color = Ytm.text, style = tight(14.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val chartColors = listOf(Color(0xFFFF2E78), Color(0xFF3B5BDB), Color(0xFFD9573A))

@Composable
private fun ChartRow(cards: List<Card>, ui: Ui) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(cards.size) { i -> ChartCard(cards[i], chartColors[i % chartColors.size], onLongClick = { ui.openCardMenu(cards[i]) }) { openCard(cards[i], ui, null) } }
    }
}

/** A chart: a 150 square in its color, the playlist's art faint under it, its name at the bottom. */
@Composable
fun ChartCard(c: Card, color: Color, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val shape = Ytm.corners.card(20)
    Box(modifier.size(150.dp).clip(shape).background(color).combinedClickable(onLongClick = onLongClick, onClick = onClick)) {
        Cover(c.thumbs, 150.dp, Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }, shape)
        Box(
            Modifier.fillMaxSize().drawBehind {
                // 160deg: from the top, leaning right.
                drawRect(Brush.linearGradient(0.1f to color, 0.9f to color.copy(alpha = 0f), start = Offset(size.width * 0.33f, 0f), end = Offset(size.width * 0.67f, size.height)))
            },
        )
        Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 12.dp, bottom = 12.dp)) {
            Text(c.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.03).em, lineHeight = 1.05.em, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (c.detail.isNotEmpty()) {
                Text(c.detail, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}
