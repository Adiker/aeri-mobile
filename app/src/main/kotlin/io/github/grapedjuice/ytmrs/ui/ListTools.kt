package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.PlaySource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val SelectIcon = icon("select", "M11 6h10", "M11 12h10", "M11 18h10", "M3 6l1.5 1.5L7.5 4.5", "M3 12l1.5 1.5 3-3", "M3 18l1.5 1.5 3-3")

/** A row while songs are being picked: whether it is picked, and what a tap does. */
class Pick(val on: Boolean, val toggle: () -> Unit)

/** A text field to find songs in a list: 42 high, round, on the surface. [hint] shows while it is empty. */
@Composable
internal fun FindBox(state: TextFieldState, hint: Int, modifier: Modifier) {
    Row(
        modifier.heightIn(min = 42.dp).clip(Ytm.corners.button(21)).background(Ytm.surface).padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Search, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        val placeholder = stringResource(hint)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty()) Text(placeholder, color = Ytm.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(fontFamily = uiFont, color = Ytm.text, fontSize = 14.sp),
                cursorBrush = SolidColor(Ytm.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // The placeholder is drawn, not part of the field: TalkBack hears it this way.
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (state.text.isNotEmpty()) IconButton(Icons.Close, stringResource(R.string.clear_search), { state.clearText() }, size = 36.dp, iconSize = 18.dp)
    }
}

/** Over a page's songs: a box to find one, their order, and picking several. */
@Composable
internal fun ListTools(find: TextFieldState, sort: SongSort, onSort: (SongSort) -> Unit, onSelect: () -> Unit) {
    val ui = LocalUi.current
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FindBox(find, R.string.find_in_list, Modifier.weight(1f))
        val label = stringResource(R.string.sorted_by, stringResource(sort.label))
        Box(contentAlignment = Alignment.Center) {
            // Sorted: marked, so an order that isn't the list's own is seen.
            if (sort != SongSort.Default) Box(Modifier.size(36.dp).clip(CircleShape).background(Ytm.accentSoft))
            IconButton(Icons.Sort, label, {
                ui.openChoice(
                    ChoiceMenu(ui.string(R.string.sort_songs), SongSort.entries.map { Choice(ui.string(it.label), on = it == sort) }) { onSort(SongSort.entries[it]) },
                )
            }, iconSize = 20.dp)
        }
        SelectButton(onSelect)
    }
}

/** Starts picking several songs. */
@Composable
internal fun SelectButton(onClick: () -> Unit) = IconButton(SelectIcon, stringResource(R.string.select_songs), onClick, iconSize = 20.dp)

/** The "Select songs" row of a list's menu. */
internal fun selectAction(ui: Ui, enabled: Boolean, run: () -> Unit) = Action(SelectIcon, ui.string(R.string.select_songs), enabled, run)

/** A list longer than this is sorted and searched off the main thread from the start. */
private const val LONG_LIST = 500

/**
 * [tracks] in [sort]'s order and what [query] finds of them. A change is worked out off the main
 * thread, and until it is ready the last one stands. The first time a list has its rows at once
 * (all of them, for a long one), so that its scroll position holds.
 */
@Composable
internal fun rememberListShown(tracks: List<Track>, sort: SongSort, query: String): ListShown {
    if (sort == SongSort.Default && query.isBlank()) return remember(tracks) { SongList.shown(tracks, SongSort.Default, "") }
    var shown by remember { mutableStateOf(if (tracks.size <= LONG_LIST) SongList.shown(tracks, sort, query) else SongList.shown(tracks, SongSort.Default, "")) }
    LaunchedEffect(tracks, sort, query) { shown = withContext(Dispatchers.Default) { SongList.shown(tracks, sort, query) } }
    return shown
}

/** The circle at a row's end while songs are being picked: the accent with a check once it is. */
@Composable
internal fun PickMark(on: Boolean) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).then(if (on) Modifier.background(Ytm.accent) else Modifier.border(2.dp, Ytm.faint, CircleShape)),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Icon(Icons.Check, contentDescription = null, tint = Ytm.onAccent, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * What to do with the picked songs, in a bar over the dock: add them to playlists or to the
 * queue, and the rest under ⋮ ([extra] is the list's own: Remove). [tracks] are the ones picked,
 * [shown] the keys of every row, for Select all. [here] is false while another page covers this
 * one. Back stops picking.
 */
@Composable
internal fun PickBar(picks: SongPicks, here: Boolean, tracks: List<Track>, shown: List<String>, source: PlaySource?, extra: (List<Track>) -> List<Action>) {
    val ui = LocalUi.current
    val on = picks.on && here
    DisposableEffect(on) {
        val stop: () -> Unit = { picks.stop() }
        if (on) ui.pageBack = stop
        onDispose { if (ui.pageBack === stop) ui.pageBack = null }
    }
    if (!on) return
    // Toasts sit above the bar, as they do above a page's floating Play.
    LaunchedEffect(Unit) { ui.floatingPlay = true }
    DisposableEffect(Unit) { onDispose { ui.floatingPlay = false } }
    val any = tracks.isNotEmpty()
    val still = LocalMotion.current.still
    val shape = Ytm.corners.panel(20)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = dockHeight() + 8.dp).widthIn(max = 480.dp).fillMaxWidth()
                // It rides down with the mini player when the nav hides.
                .graphicsLayer { if (!still) translationY = ui.dockHide.value * DOCK_DROP.toPx() }
                .dropShadow(shape, Shadow(radius = 26.dp, color = Ytm.shadow(0.4f), offset = DpOffset(0.dp, 10.dp)))
                .clip(shape).background(Ytm.menu).border(0.5.dp, Ytm.line2, shape).blockPointers()
                .heightIn(min = 54.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(Icons.Close, stringResource(R.string.stop_selecting), picks::stop, iconSize = 20.dp)
            Text(
                pluralString(R.plurals.n_selected, tracks.size, tracks.size), color = Ytm.text, style = tight(14.5.sp, FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            IconButton(Icons.PlaylistAdd, stringResource(R.string.add_to_playlist), { ui.addToPlaylist(tracks, picks::stop) }, iconSize = 22.dp, enabled = any)
            IconButton(Icons.ListPlus, stringResource(R.string.add_to_queue), {
                ui.queueTracks(tracks, source, ui.plural(R.plurals.songs_count, tracks.size, tracks.size), next = false)
                picks.stop()
            }, iconSize = 22.dp, enabled = any)
            IconButton(Icons.MoreV, stringResource(R.string.more_options), { ui.openActions(pickedMenu(ui, picks, tracks, shown, source, extra)) }, iconSize = 22.dp)
        }
    }
}

private fun pickedMenu(ui: Ui, picks: SongPicks, tracks: List<Track>, shown: List<String>, source: PlaySource?, extra: (List<Track>) -> List<Action>): ActionMenu {
    val any = tracks.isNotEmpty()
    val name = ui.plural(R.plurals.songs_count, tracks.size, tracks.size)
    val every = shown.isNotEmpty() && picks.keys.containsAll(shown)
    fun then(run: () -> Unit): () -> Unit = {
        run()
        picks.stop()
    }
    return ActionMenu(
        title = ui.plural(R.plurals.n_selected, tracks.size, tracks.size),
        subtitle = source?.name.orEmpty(),
        thumbs = tracks.firstOrNull()?.thumbs.orEmpty(),
        round = false,
        actions = listOf(
            Action(SelectIcon, ui.string(if (every) R.string.select_none else R.string.select_all), enabled = shown.isNotEmpty()) { picks.all(shown) },
            Action(Icons.Play, ui.string(R.string.play), enabled = any, run = then { ui.player.playAll(tracks, source) }),
            Action(Icons.ListStart, ui.string(R.string.play_next), enabled = any, run = then { ui.queueTracks(tracks, source, name, next = true) }),
            Action(Icons.Heart, ui.string(R.string.like), enabled = any, run = then { ui.likeAll(tracks) }),
            Action(Icons.Download, ui.string(R.string.download), enabled = any, run = then { ui.download(tracks) }),
        ) + extra(tracks).map { a -> Action(a.icon, a.label, a.enabled && any, then(a.run)) },
    )
}
