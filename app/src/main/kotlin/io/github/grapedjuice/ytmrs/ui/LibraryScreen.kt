package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.player.PlaySource
import io.github.grapedjuice.ytmrs.player.SourceKind

/** The Library's chips. Albums, Artists and Uploads come from the account, so only show signed in. */
enum class LibChip(val label: Int, val needsAccount: Boolean) {
    Playlists(R.string.lib_playlists, false),
    Songs(R.string.lib_songs, false),
    Downloaded(R.string.lib_downloaded, false),
    Albums(R.string.lib_albums, true),
    Artists(R.string.lib_artists, true),
    Uploads(R.string.lib_uploads, true),
}

/** How the Library is ordered: as added (newest first), or by name. */
enum class LibSort(val label: Int) {
    Recent(R.string.sort_recent), Name(R.string.sort_name), MostPlayed(R.string.sort_most_played), Played(R.string.sort_recently_played),
}

/**
 * What has played on this phone, for Most played and Recently played: each song's plays
 * and how recently it played (0 is the last song), summed or taken over an album's, an
 * artist's or a playlist's songs. Things never played keep their order, after the rest.
 */
class Plays(history: List<Track>, private val counts: Map<String, Int>) {
    private val rank = HashMap<String, Int>()
    private val groupPlays = HashMap<String, Int>()
    private val groupRank = HashMap<String, Int>()

    init {
        history.forEachIndexed { i, t ->
            rank.putIfAbsent(t.id, i)
            val n = counts[t.id] ?: 1
            for (g in listOfNotNull(t.album?.id) + t.artists.mapNotNull { it.id }) {
                groupPlays.merge(g, n, Int::plus)
                groupRank.putIfAbsent(g, i)
            }
        }
    }

    fun plays(ids: List<String>): Int = ids.sumOf { counts[it] ?: 0 }

    fun last(ids: List<String>): Int = ids.minOfOrNull { rank[it] ?: Int.MAX_VALUE } ?: Int.MAX_VALUE

    fun plays(c: Card): Int = when (val t = c.target) {
        is io.github.grapedjuice.ytmrs.innertube.Target.Song -> counts[t.track.id] ?: 0
        is io.github.grapedjuice.ytmrs.innertube.Target.Album -> groupPlays[t.id] ?: 0
        is io.github.grapedjuice.ytmrs.innertube.Target.Artist -> groupPlays[t.id] ?: 0
        is io.github.grapedjuice.ytmrs.innertube.Target.Playlist -> 0
    }

    fun last(c: Card): Int = when (val t = c.target) {
        is io.github.grapedjuice.ytmrs.innertube.Target.Song -> rank[t.track.id] ?: Int.MAX_VALUE
        is io.github.grapedjuice.ytmrs.innertube.Target.Album -> groupRank[t.id] ?: Int.MAX_VALUE
        is io.github.grapedjuice.ytmrs.innertube.Target.Artist -> groupRank[t.id] ?: Int.MAX_VALUE
        is io.github.grapedjuice.ytmrs.innertube.Target.Playlist -> Int.MAX_VALUE
    }

    /** [l] in [sort]'s order; [name], [plays] and [last] read one item. Recently added keeps [l]'s own order. */
    fun <T> order(l: List<T>, sort: LibSort, name: (T) -> String, plays: (T) -> Int, last: (T) -> Int): List<T> = when (sort) {
        LibSort.Recent -> l
        LibSort.Name -> l.sortedBy { name(it).lowercase() }
        LibSort.MostPlayed -> l.sortedByDescending(plays)
        LibSort.Played -> l.sortedBy(last)
    }
}

/** One playlist-like row of the Library: Liked songs, history, a playlist (the phone's or the account's), an album, an artist. */
private class LibItem(
    val key: String,
    val title: String,
    val sub: String,
    val thumbs: List<Thumb>,
    val round: Boolean = false,
    /** Drawn instead of a cover. */
    val art: (@Composable (Modifier) -> Unit)? = null,
    val pinned: Boolean = false,
    val onLong: (() -> Unit)? = null,
    /** Opens it; the [Origin] is where its cover was, for the flight into the page. */
    val open: (Origin?) -> Unit,
)

/**
 * The Library: its title, chips (Playlists, Songs, and Albums and Artists while signed in),
 * a sort button and a grid/list switch, "Find in library", then the list. Liked songs is
 * always first, pinned.
 */
@Composable
fun LibraryScreen(model: AppModel, state: PlayerState, list: LazyListState) {
    val ui = LocalUi.current
    val lib = model.library
    val account by model.account.state.collectAsState()
    val signedIn = account is AccountState.SignedIn
    val localLiked by lib.local.likedTracks.collectAsState()
    val localPlaylists by lib.playlists.all.collectAsState()
    val history by lib.history.collectAsState()
    val remote by lib.remote.collectAsState()
    var chip by rememberSaveable { mutableStateOf(LibChip.Playlists) }
    if (chip.needsAccount && !signedIn) chip = LibChip.Playlists
    var sort by rememberSaveable { mutableStateOf(LibSort.Recent) }
    var grid by rememberSaveable { mutableStateOf(false) }
    val find = rememberTextFieldState()
    val q = find.text.toString().trim()
    val hideExplicit = LocalHideExplicit.current
    val online by model.services.online.collectAsState()
    val downloaded by ui.offline.index.entries.collectAsState()
    val uploads by lib.uploads.collectAsState()
    // With no connection, the Library opens on what plays without one.
    LaunchedEffect(online) { if (!online && chip == LibChip.Playlists) chip = LibChip.Downloaded }
    LaunchedEffect(chip, signedIn) { if (chip == LibChip.Uploads) lib.loadUploads() }

    val likedLoad: Load<List<Track>> = if (signedIn) remote.liked else Load.Ready(localLiked)
    val likedCount = (likedLoad as? Load.Ready)?.value?.size
    val historyLoad: Load<List<Track>> = if (signedIn) remote.history else Load.Ready(history)
    val counts by model.services.history.counts.collectAsState()
    // Plays are this phone's own, signed in or not.
    val plays = remember(history, counts) { Plays(history, counts) }

    fun matches(vararg s: String?) = q.isEmpty() || s.any { it?.contains(q, ignoreCase = true) == true }

    // Picking a chip cascades its rows in.
    val cascade = rememberCascade(chip)
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = dockPadding()) {
        item(key = "top") {
            Column(Modifier.statusBarsPadding().padding(top = 20.dp)) {
                PageTitle(stringResource(R.string.nav_library))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 2.dp, bottom = 16.dp),
                ) {
                    items(LibChip.entries.filter { signedIn || !it.needsAccount }) { c ->
                        FilterChip(stringResource(c.label), c == chip) { chip = c }
                    }
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Drawn 34 tall, taps land in 48; the press shows on the drawn pill.
                    val sortPress = remember { MutableInteractionSource() }
                    Box(
                        Modifier.minTouchTarget().clickable(interactionSource = sortPress, indication = null) { sort = LibSort.entries[(sort.ordinal + 1) % LibSort.entries.size] },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(17.dp)).background(Ytm.surface)
                                .indication(sortPress, LocalIndication.current)
                                .padding(start = 10.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Sort, contentDescription = null, tint = Ytm.text, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(sort.label), color = Ytm.text, style = tight(13.sp, FontWeight.Bold))
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (chip != LibChip.Songs && chip != LibChip.Downloaded && chip != LibChip.Uploads) {
                        IconButton(if (grid) Icons.ListIcon else Icons.Grid, stringResource(R.string.grid_or_list), { grid = !grid }, iconSize = 20.dp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (!online) OfflineNotice()
                FindField(find)
            }
        }
        when (chip) {
            LibChip.Playlists -> {
                val items = buildList {
                    // In the grid, New playlist is the first tile.
                    if (grid && q.isEmpty()) {
                        add(
                            LibItem(
                                "new", ui.string(R.string.new_playlist), "", emptyList(),
                                art = { m ->
                                    Box(m.background(Ytm.accentSoft), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Plus, contentDescription = null, tint = Ytm.accent, modifier = Modifier.size(36.dp))
                                    }
                                },
                            ) { ui.newPlaylist(null) },
                        )
                    }
                    if (matches(ui.string(R.string.liked_songs))) {
                        add(
                            LibItem(
                                "liked", ui.string(R.string.liked_songs),
                                likedCount?.let { ui.string(R.string.auto_playlist_count, ui.plural(R.plurals.songs_count, it, it)) } ?: ui.string(R.string.auto_playlist),
                                emptyList(), art = { m -> LikedArt(m) }, pinned = true,
                                onLong = {
                                    val songs = (likedLoad as? Load.Ready)?.value.orEmpty()
                                    val name = ui.string(R.string.liked_songs)
                                    ui.openActions(songsMenu(ui, name, songs, PlaySource(SourceKind.Playlist, name, if (signedIn) "LM" else null)))
                                },
                            ) { ui.go(Route.Liked) },
                        )
                    }
                    if (matches(ui.string(R.string.recently_played))) {
                        val n = (historyLoad as? Load.Ready)?.value?.size
                        add(
                            LibItem(
                                "history", ui.string(R.string.recently_played),
                                n?.let { ui.string(R.string.auto_playlist_count, ui.plural(R.plurals.songs_count, it, it)) } ?: ui.string(R.string.auto_playlist),
                                emptyList(), art = { m -> HistoryArt(m) },
                                onLong = {
                                    val songs = (historyLoad as? Load.Ready)?.value.orEmpty()
                                    val name = ui.string(R.string.recently_played)
                                    ui.openActions(songsMenu(ui, name, songs, PlaySource(SourceKind.Songs, name)))
                                },
                            ) { ui.go(Route.History) },
                        )
                    }
                    if (signedIn) {
                        val cards = (remote.playlists as? Load.Ready)?.value.orEmpty().filter { matches(it.title, it.detail) }
                        // "Liked Music" is the card above.
                        addAll(sorted(cards.filter { (it.target as? io.github.grapedjuice.ytmrs.innertube.Target.Playlist)?.id != "LM" }, sort, plays).map { cardItem(it, ui) })
                    } else {
                        val ps = localPlaylists.filter { p -> matches(p.name) || p.tracks.any { matches(it.title, it.artistLine) } }
                        val ordered = plays.order(ps.sortedByDescending { it.created }, sort, { it.name }, { p -> plays.plays(p.tracks.map { it.id }) }, { p -> plays.last(p.tracks.map { it.id }) })
                        addAll(
                            ordered.map { p ->
                                LibItem(
                                    p.id, p.name,
                                    ui.string(R.string.playlist_count, ui.plural(R.plurals.songs_count, p.tracks.size, p.tracks.size)),
                                    emptyList(), art = { m -> CollageArt(p.tracks, m) },
                                    onLong = { ui.openActions(localPlaylistMenu(ui, lib, p)) },
                                ) { ui.go(Route.LocalPlaylist(p.id)) }
                            },
                        )
                    }
                }
                // Liked songs first, as pinned; New playlist after the lists.
                libItems(items, grid, cascade)
                if (signedIn) loadState(remote.playlists) { lib.loadRemote() }
                if (!grid) item(key = "new") { NewPlaylistRow { ui.newPlaylist(null) } }
            }
            LibChip.Songs -> {
                val tracks = (likedLoad as? Load.Ready)?.value.orEmpty()
                    .filter { matches(it.title, it.artistLine, it.album?.name) && !(hideExplicit && it.explicit) }
                    .let { l -> plays.order(l, sort, { it.title }, { plays.plays(listOf(it.id)) }, { plays.last(listOf(it.id)) }) }
                val source = PlaySource(SourceKind.Playlist, ui.string(R.string.liked_songs))
                items(tracks.size, key = { "s-" + tracks[it].id }) { i ->
                    val t = tracks[i]
                    Box(Modifier.cascade(cascade, i)) { SongRow(t, t.id == state.mediaId, onClick = { ui.player.play(tracks, i, source) }) }
                }
                if (tracks.isEmpty() && likedLoad is Load.Ready) item(key = "none") { Empty(if (q.isEmpty()) R.string.no_liked_songs else R.string.nothing_found) }
                loadState(likedLoad) { lib.loadRemote() }
            }
            LibChip.Downloaded -> {
                val tracks = downloaded.map { it.track }
                    .filter { matches(it.title, it.artistLine, it.album?.name) && !(hideExplicit && it.explicit) }
                    .let { l -> plays.order(l, sort, { it.title }, { plays.plays(listOf(it.id)) }, { plays.last(listOf(it.id)) }) }
                val source = PlaySource(SourceKind.Songs, ui.string(R.string.lib_downloaded))
                if (downloaded.isNotEmpty()) {
                    item(key = "dl-head") {
                        DownloadedHead(downloaded.size, tracks.size, onPlay = { if (tracks.isNotEmpty()) ui.player.playAll(tracks, source) }, onShuffle = { if (tracks.isNotEmpty()) ui.player.playAll(tracks.shuffled(), source) })
                    }
                }
                items(tracks.size, key = { "d-" + tracks[it].id }) { i ->
                    val t = tracks[i]
                    Box(Modifier.cascade(cascade, i)) { SongRow(t, t.id == state.mediaId, onClick = { ui.player.play(tracks, i, source) }, onRemove = { ui.removeDownload(t) }) }
                }
                if (tracks.isEmpty()) item(key = "none") { Empty(if (q.isEmpty() || downloaded.isEmpty()) R.string.no_downloads else R.string.nothing_found) }
            }
            LibChip.Uploads -> {
                val load = uploads ?: Load.Loading
                val tracks = (load as? Load.Ready)?.value.orEmpty()
                    .filter { matches(it.title, it.artistLine, it.album?.name) && !(hideExplicit && it.explicit) }
                    .let { l -> plays.order(l, sort, { it.title }, { plays.plays(listOf(it.id)) }, { plays.last(listOf(it.id)) }) }
                val source = PlaySource(SourceKind.Songs, ui.string(R.string.lib_uploads))
                items(tracks.size, key = { "u-" + tracks[it].id }) { i ->
                    val t = tracks[i]
                    Box(Modifier.cascade(cascade, i)) { SongRow(t, t.id == state.mediaId, onClick = { ui.player.play(tracks, i, source) }) }
                }
                if (tracks.isEmpty() && load is Load.Ready) item(key = "none") { Empty(if (q.isEmpty()) R.string.no_uploads else R.string.nothing_found) }
                loadState(load) { lib.loadUploads(again = true) }
            }
            LibChip.Albums -> {
                val cards = sorted((remote.albums as? Load.Ready)?.value.orEmpty().filter { matches(it.title, it.detail) }, sort, plays)
                libItems(cards.map { cardItem(it, ui) }, grid, cascade)
                if (cards.isEmpty() && remote.albums is Load.Ready) item(key = "none") { Empty(if (q.isEmpty()) R.string.no_albums else R.string.nothing_found) }
                loadState(remote.albums) { lib.loadRemote() }
            }
            LibChip.Artists -> {
                val cards = sorted((remote.artists as? Load.Ready)?.value.orEmpty().filter { matches(it.title) }, sort, plays)
                libItems(cards.map { cardItem(it, ui) }, grid, cascade)
                if (cards.isEmpty() && remote.artists is Load.Ready) item(key = "none") { Empty(if (q.isEmpty()) R.string.no_artists else R.string.nothing_found) }
                loadState(remote.artists) { lib.loadRemote() }
            }
        }
    }
}

private fun sorted(l: List<Card>, sort: LibSort, plays: Plays): List<Card> = plays.order(l, sort, { it.title }, plays::plays, plays::last)

private fun cardItem(c: Card, ui: Ui): LibItem = LibItem(
    key = "c-" + c.target.hashCode() + c.title,
    title = c.title,
    sub = c.detail,
    thumbs = c.thumbs,
    round = c.round,
    // A long press (or its ⋮) opens the card's menu, as everywhere else.
    onLong = { ui.openCardMenu(c) },
) { o -> openCard(c, ui, o) }

/** A spinner while a part loads, or why it did not. */
private fun LazyListScope.loadState(l: Load<*>, retry: () -> Unit) {
    when (l) {
        is Load.Loading -> item(key = "loading") { Loading() }
        is Load.Failed -> item(key = "failed") { Failed(l.message, onRetry = retry) }
        is Load.Ready -> {}
    }
}

private fun LazyListScope.libItems(items: List<LibItem>, grid: Boolean, cascade: Cascade) {
    if (!grid) {
        items(items.size, key = { "r-" + items[it].key }) { i -> Box(Modifier.cascade(cascade, i)) { LibRow(items[i]) } }
        return
    }
    val rows = (items.size + 1) / 2
    items(rows, key = { "g-" + items[it * 2].key }) { r ->
        Row(Modifier.cascade(cascade, r).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (c in 0 until 2) {
                val it = items.getOrNull(r * 2 + c)
                if (it == null) Spacer(Modifier.weight(1f)) else LibTile(it, Modifier.weight(1f))
            }
        }
    }
}

/**
 * Where [it]'s cover was ([at]), for its flight into the page, with the URL it was shown from
 * ([px] pixels); none for drawn art or round photos.
 */
private fun origin(it: LibItem, at: androidx.compose.ui.geometry.Rect, radiusDp: Float, px: Int): Origin? =
    if (it.art != null || it.round || it.thumbs.isEmpty() || at.width <= 0f) null else Origin(at, io.github.grapedjuice.ytmrs.innertube.coverUrl(it.thumbs, px), radiusDp)

/** A grid tile's width: two to a row, 16 at the sides and 12 between. */
@Composable
private fun libTileWidth(): androidx.compose.ui.unit.Dp = (windowWidth() - 44.dp) / 2

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibRow(it: LibItem) {
    val placed = remember { arrayOf(androidx.compose.ui.geometry.Rect.Zero) }
    val px = coverPx(56.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).combinedClickable(onLongClick = it.onLong, onClick = { it.open(origin(it, placed[0], 14f, px)) }).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shape = if (it.round) CircleShape else RoundedCornerShape(14.dp)
        val art = it.art
        if (art != null) art(Modifier.size(56.dp).clip(shape)) else Cover(it.thumbs, 56.dp, Modifier.size(56.dp).onPlaced { lc -> placed[0] = lc.boundsInRoot() }, shape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(it.title, color = Ytm.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tight(15.sp, FontWeight.SemiBold, (-0.005).em))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (it.pinned) {
                    Icon(Icons.Pin, contentDescription = stringResource(R.string.pinned), tint = Ytm.accent, modifier = Modifier.size(13.dp).graphicsLayer { rotationZ = 30f })
                    Spacer(Modifier.width(5.dp))
                }
                if (it.sub.isNotEmpty()) Text(it.sub, color = Ytm.dim, maxLines = 1, overflow = TextOverflow.Ellipsis, style = tight(13.sp, FontWeight.Normal))
            }
        }
        val more = it.onLong
        if (more != null) RowMore(more) else Spacer(Modifier.width(12.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibTile(it: LibItem, modifier: Modifier) {
    val placed = remember { arrayOf(androidx.compose.ui.geometry.Rect.Zero) }
    val px = coverPx(libTileWidth())
    Column(modifier.clip(RoundedCornerShape(20.dp, 20.dp, 4.dp, 4.dp)).combinedClickable(onLongClick = it.onLong, onClick = { it.open(origin(it, placed[0], 20f, px)) }), horizontalAlignment = if (it.round) Alignment.CenterHorizontally else Alignment.Start) {
        val shape = if (it.round) CircleShape else RoundedCornerShape(20.dp)
        val m = Modifier.fillMaxWidth().aspectRatio(1f).clip(shape)
        val art = it.art
        if (art != null) art(m) else Cover(it.thumbs, libTileWidth(), m.onPlaced { lc -> placed[0] = lc.boundsInRoot() }, shape)
        Spacer(Modifier.height(9.dp))
        Text(it.title, color = Ytm.text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = if (it.round) TextAlign.Center else TextAlign.Start)
        if ((it.sub.isNotEmpty() || it.pinned) && !it.round) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (it.pinned) {
                    Icon(Icons.Pin, contentDescription = stringResource(R.string.pinned), tint = Ytm.accent, modifier = Modifier.size(13.dp).graphicsLayer { rotationZ = 30f })
                    Spacer(Modifier.width(5.dp))
                }
                if (it.sub.isNotEmpty()) Text(it.sub, color = Ytm.dim, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun NewPlaylistRow(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Ytm.accentSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Plus, contentDescription = null, tint = Ytm.accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(stringResource(R.string.new_playlist), color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold))
    }
}

/** Downloaded's head: how many songs and how much room they take (or how far downloading is, with Cancel), Play and Shuffle. */
@Composable
private fun DownloadedHead(count: Int, shown: Int, onPlay: () -> Unit, onShuffle: () -> Unit) {
    val ui = LocalUi.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val entries by ui.offline.index.entries.collectAsState()
    var bytes by remember { mutableStateOf<Long?>(null) }
    // Again once removed files are gone from the disk (that lands after the list changes).
    val removed by ui.offline.removed.collectAsState()
    LaunchedEffect(entries, removed) { bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ui.offline.bytes() } }
    val songs = pluralString(R.plurals.songs_count, count, count)
    val states by ui.offline.states.collectAsState()
    val pending = entries.filter { states[it.id]?.status.let { s -> s == io.github.grapedjuice.ytmrs.player.DownloadStatus.Queued || s == io.github.grapedjuice.ytmrs.player.DownloadStatus.Downloading } }.map { it.id }
    val notMet by ui.offline.notMet.collectAsState()
    val waiting = io.github.grapedjuice.ytmrs.player.Offline.waitingText(notMet)
    val summary = if (pending.isNotEmpty() && waiting != null) {
        stringResource(waiting)
    } else if (pending.isNotEmpty()) {
        pluralString(R.plurals.toast_downloading, pending.size, pending.size)
    } else if (shown != count) {
        // Found in library (or explicit ones hidden): the songs listed, not the whole set's size.
        pluralString(R.plurals.songs_count, shown, shown)
    } else {
        bytes?.let { stringResource(R.string.downloads_summary, songs, android.text.format.Formatter.formatShortFileSize(context, it)) } ?: songs
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PlayPill(enabled = shown > 0, onClick = onPlay)
        Spacer(Modifier.width(8.dp))
        Text(summary, color = Ytm.dim, style = tight(13.sp, FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (pending.isNotEmpty()) IconButton(Icons.Close, stringResource(R.string.cancel_download), { ui.cancelDownloads(pending) }, iconSize = 20.dp)
        IconButton(Icons.Shuffle, stringResource(R.string.shuffle), onShuffle, iconSize = 22.dp, enabled = shown > 0)
    }
}

/** No connection: a line saying downloaded songs still play; [onClick] (Home's) opens them. */
@Composable
fun OfflineNotice(onClick: (() -> Unit)? = null) {
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Ytm.surface).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.WifiOff, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(R.string.offline_notice), color = Ytm.text, style = tight(13.sp, FontWeight.Medium))
    }
}

@Composable
private fun Empty(text: Int) {
    Text(
        stringResource(text), color = Ytm.dim, fontSize = 14.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp),
    )
}

/** A filter chip: 36 high, the selected one in the chip colors. */
@Composable
private fun FilterChip(label: String, on: Boolean, onClick: () -> Unit) {
    // Drawn 36 tall (taller with large text), taps land in 48; the press shows on the drawn chip.
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.minTouchTarget().clickable(interactionSource = press, indication = null, role = Role.Tab, onClick = onClick).semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.heightIn(min = 36.dp).clip(CircleShape).background(if (on) Ytm.chipSelBg else Ytm.surface)
                .indication(press, LocalIndication.current).padding(horizontal = 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, color = if (on) Ytm.chipSelFg else Ytm.text, style = tight(13.5.sp, FontWeight.Bold), maxLines = 1)
        }
    }
}

/** "Find in library": 42 high, round, on the surface. */
@Composable
private fun FindField(state: TextFieldState) {
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(21.dp))
            .background(Ytm.surface).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Search, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        val placeholder = stringResource(R.string.find_in_library)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty()) Text(stringResource(R.string.find_in_library), color = Ytm.dim, fontSize = 14.sp, maxLines = 1)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(color = Ytm.text, fontSize = 14.sp),
                cursorBrush = SolidColor(Ytm.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // The placeholder is drawn, not part of the field: TalkBack hears it this way.
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (state.text.isNotEmpty()) IconButton(Icons.Close, stringResource(R.string.clear_search), { state.clearText() }, size = 36.dp, iconSize = 18.dp)
    }
}

/** Liked songs' art: a white heart on a pink-to-violet gradient. */
@Composable
fun LikedArt(modifier: Modifier) {
    Box(modifier.background(Brush.linearGradient(listOf(Color(0xFFFF5C8A), Color(0xFF9B6BFF)))), contentAlignment = Alignment.Center) {
        Icon(Icons.HeartFilled, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize(0.42f))
    }
}

/** Recently played's art: the clock on the accent's soft color. */
@Composable
fun HistoryArt(modifier: Modifier) {
    Box(modifier.background(Ytm.accentSoft), contentAlignment = Alignment.Center) {
        Icon(Icons.History, contentDescription = null, tint = Ytm.accent, modifier = Modifier.fillMaxSize(0.42f))
    }
}

/** A playlist's art: its first four covers in a square, or the first one, or a music note. */
@Composable
fun CollageArt(tracks: List<Track>, modifier: Modifier) {
    val covers = tracks.map { it.thumbs }.filter { it.isNotEmpty() }.distinctBy { it.firstOrNull()?.url }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
    val full = maxWidth
    when {
        covers.size >= 4 -> Column(Modifier.fillMaxSize()) {
            for (r in 0 until 2) {
                Row(Modifier.weight(1f)) {
                    for (c in 0 until 2) Cover(covers[r * 2 + c], full / 2, Modifier.weight(1f).fillMaxSize(), RoundedCornerShape(0.dp))
                }
            }
        }
        covers.isNotEmpty() -> Cover(covers[0], maxWidth, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
        else -> Box(Modifier.fillMaxSize().background(Ytm.surface2), contentAlignment = Alignment.Center) {
            Icon(Icons.ListMusic, contentDescription = null, tint = Ytm.dim, modifier = Modifier.fillMaxSize(0.42f))
        }
    }
    }
}

/** An automatic list's menu (Liked songs, Recently played): Play, Shuffle, Play next, Add to queue. */
private fun songsMenu(ui: Ui, name: String, songs: List<Track>, source: PlaySource): ActionMenu {
    val any = songs.isNotEmpty()
    return ActionMenu(
        name, ui.plural(R.plurals.songs_count, songs.size, songs.size), emptyList(), false,
        listOf(
            Action(Icons.Play, ui.string(R.string.play), enabled = any) { ui.player.playAll(songs, source) },
            Action(Icons.Shuffle, ui.string(R.string.shuffle), enabled = any) { ui.player.playAll(songs.shuffled(), source) },
            Action(Icons.ListStart, ui.string(R.string.play_next), enabled = any) { ui.queueTracks(songs, source, name, next = true) },
            Action(Icons.ListPlus, ui.string(R.string.add_to_queue), enabled = any) { ui.queueTracks(songs, source, name, next = false) },
        ),
    )
}

/** A phone playlist's menu: Play, Shuffle, Play next, Add to queue, Download, then Rename and Delete. */
private fun localPlaylistMenu(ui: Ui, lib: LibraryModel, p: LocalPlaylist): ActionMenu {
    val any = p.tracks.isNotEmpty()
    val source = PlaySource(SourceKind.Playlist, p.name)
    return ActionMenu(
        title = p.name,
        subtitle = ui.plural(R.plurals.songs_count, p.tracks.size, p.tracks.size),
        thumbs = p.tracks.firstOrNull()?.thumbs.orEmpty(),
        round = false,
        actions = listOf(
            Action(Icons.Play, ui.string(R.string.play), enabled = any) { ui.player.playAll(p.tracks, source) },
            Action(Icons.Shuffle, ui.string(R.string.shuffle), enabled = any) { ui.player.playAll(p.tracks.shuffled(), source) },
            Action(Icons.ListStart, ui.string(R.string.play_next), enabled = any) { ui.queueTracks(p.tracks, source, p.name, next = true) },
            Action(Icons.ListPlus, ui.string(R.string.add_to_queue), enabled = any) { ui.queueTracks(p.tracks, source, p.name, next = false) },
            Action(Icons.Download, ui.string(R.string.download), enabled = any) { ui.download(p.tracks) },
        ) + editActions(ui, lib, p),
    )
}

/** Rename and Delete (Delete has Undo). */
private fun editActions(ui: Ui, lib: LibraryModel, p: LocalPlaylist): List<Action> = listOf(
    Action(Icons.Pencil, ui.string(R.string.rename)) {
        ui.askName(NameAsk(ui.string(R.string.rename_playlist), p.name, ui.string(R.string.save)) { lib.playlists.rename(p.id, it) })
    },
    Action(Icons.Trash, ui.string(R.string.delete_playlist)) {
        if (ui.nav.top.route == Route.LocalPlaylist(p.id)) ui.nav.pop()
        lib.playlists.delete(p.id)
        ui.toast(ui.string(R.string.toast_playlist_deleted, p.name), { lib.playlists.restore(p) })
    },
)

/** Liked songs: the phone's (swipe one away to unlike it), or the account's while signed in. */
@Composable
fun LikedPage(entry: Entry, model: AppModel) {
    val ui = LocalUi.current
    val lib = model.library
    val account by model.account.state.collectAsState()
    val signedIn = account is AccountState.SignedIn
    val local by lib.local.likedTracks.collectAsState()
    val remote by lib.remote.collectAsState()
    val load: Load<List<Track>> = if (signedIn) remote.liked else Load.Ready(local)
    val tracks = (load as? Load.Ready)?.value
    val title = stringResource(R.string.liked_songs)
    val meta = tracks?.let { listOf(stringResource(R.string.auto_playlist), pluralString(R.plurals.songs_count, it.size, it.size)).joinToString(" · ") }.orEmpty()
    val c = tracks?.let { l ->
        Collection(
            title = title, thumbs = emptyList(), by = emptyList(), meta = meta, description = null,
            tracks = l, numbered = false, more = emptyList(),
            source = PlaySource(SourceKind.Playlist, title, if (signedIn) "LM" else null),
            radio = null,
            shareUrl = null,
            art = { m -> LikedArt(m) },
            editing = Editing(remove = { _, t -> ui.toggleLike(t) }, move = null),
            empty = stringResource(R.string.no_liked_songs),
            download = Downloadable(if (signedIn) "LM" else null) { l },
        )
    }
    CollectionScreen(entry, title, emptyList(), c, load, hasMore = false, failedMore = false, busy = false, onMore = {}, onRetry = { lib.loadRemote() })
}

/** Recently played: what this phone played (newest first), or the account's history while signed in. */
@Composable
fun HistoryPage(entry: Entry, model: AppModel) {
    val ui = LocalUi.current
    val lib = model.library
    val account by model.account.state.collectAsState()
    val signedIn = account is AccountState.SignedIn
    val local by lib.history.collectAsState()
    val remote by lib.remote.collectAsState()
    val load: Load<List<Track>> = if (signedIn) remote.history else Load.Ready(local)
    val tracks = (load as? Load.Ready)?.value
    val title = stringResource(R.string.recently_played)
    val meta = tracks?.let { listOf(stringResource(R.string.auto_playlist), pluralString(R.plurals.songs_count, it.size, it.size)).joinToString(" · ") }.orEmpty()
    val c = tracks?.let { l ->
        Collection(
            title = title, thumbs = emptyList(), by = emptyList(), meta = meta, description = null,
            tracks = l, numbered = false, more = emptyList(),
            source = PlaySource(SourceKind.Songs, title),
            radio = null,
            shareUrl = null,
            art = { m -> HistoryArt(m) },
            extra = if (signedIn || l.isEmpty()) emptyList() else listOf(
                Action(Icons.Trash, ui.string(R.string.clear_history)) {
                    model.services.listening.clear()
                    ui.toast(ui.string(R.string.toast_history_cleared))
                },
            ),
            empty = stringResource(R.string.no_history),
        )
    }
    CollectionScreen(entry, title, emptyList(), c, load, hasMore = false, failedMore = false, busy = false, onMore = {}, onRetry = { lib.loadRemote() })
}

/** A playlist on the phone: swipe a song away (with Undo), drag its grip to move it, rename or delete it from the menu. */
@Composable
fun LocalPlaylistPage(entry: Entry, route: Route.LocalPlaylist, model: AppModel) {
    val ui = LocalUi.current
    val lib = model.library
    val all by lib.playlists.all.collectAsState()
    val p = all.firstOrNull { it.id == route.id }
    val c = p?.let { pl ->
        Collection(
            title = pl.name, thumbs = emptyList(), by = emptyList(),
            meta = listOf(stringResource(R.string.kind_playlist), pluralString(R.plurals.songs_count, pl.tracks.size, pl.tracks.size)).joinToString(" · "),
            description = null, tracks = pl.tracks, numbered = false, more = emptyList(),
            source = PlaySource(SourceKind.Playlist, pl.name),
            radio = null, shareUrl = null,
            art = { m -> CollageArt(pl.tracks, m) },
            editing = Editing(
                remove = { _, t ->
                    // By the song, which a playlist holds once: the row swiped is the song removed,
                    // and Undo puts that song back where it was.
                    val at = lib.playlists.removeSong(pl.id, t.id) ?: return@Editing
                    ui.toast(ui.string(R.string.toast_removed_from_playlist, pl.name), { lib.playlists.insert(pl.id, at, t) })
                },
                move = { from, to -> lib.playlists.move(pl.id, from, to) },
            ),
            extra = editActions(ui, lib, pl),
            empty = stringResource(R.string.playlist_empty),
            download = Downloadable(null) { pl.tracks },
            tintFromSongs = true,
        )
    }
    // Deleted (or not read yet): nothing to show but the header.
    val load: Load<Unit> = if (p != null) Load.Ready(Unit) else Load.Loading
    CollectionScreen(entry, p?.name.orEmpty(), emptyList(), c, load, hasMore = false, failedMore = false, busy = false, onMore = {}, onRetry = {})
}
