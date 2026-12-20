package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.DownloadStatus
import io.github.grapedjuice.ytmrs.player.Origin
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.player.QueueItem
import io.github.grapedjuice.ytmrs.player.QueueView
import io.github.grapedjuice.ytmrs.player.Sleep
import io.github.grapedjuice.ytmrs.player.toTrack
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Every sheet the app shows, over everything else. */
@Composable
fun Sheets(ui: Ui, state: PlayerState, queue: QueueView) {
    BottomSheet(open = ui.sheet == Sheet.Queue, onDismiss = ui::closeAll, tall = true) { drag ->
        UpNext(ui, state, queue, drag)
    }
    // A song's menu opens over Up next when that is up, which stays open under it.
    BottomSheet(open = ui.sheet == Sheet.Menu || ui.over == Sheet.Menu, onDismiss = ui::closeSheet) { _ ->
        ui.menuTrack?.let { SongMenu(ui, it, ui.menuQueued) }
    }
    BottomSheet(open = ui.sheet == Sheet.Actions, onDismiss = ui::closeSheet) { _ ->
        ui.actions?.let { ActionsMenu(ui, it) }
    }
    BottomSheet(open = ui.sheet == Sheet.Sleep, onDismiss = ui::closeSheet) { _ ->
        SleepOptions(ui)
    }
    BottomSheet(open = ui.sheet == Sheet.Speed, onDismiss = ui::closeSheet) { _ ->
        SpeedSheet(ui)
    }
    BottomSheet(open = ui.sheet == Sheet.LyricsOptions, onDismiss = ui::closeSheet) { _ ->
        LyricsOptionsSheet(ui, state)
    }
    BottomSheet(open = ui.sheet == Sheet.AddTo || ui.over == Sheet.AddTo, onDismiss = ui::closeSheet) { _ ->
        ui.addTrack?.let { AddToPlaylistSheet(ui, it) }
    }
    BottomSheet(open = ui.sheet == Sheet.Name || ui.over == Sheet.Name, onDismiss = ui::closeSheet) { _ ->
        ui.nameAsk?.let { NameSheet(ui, it) }
    }
    BottomSheet(open = ui.sheet == Sheet.Choice, onDismiss = ui::closeSheet) { _ ->
        ui.choice?.let { ChoiceSheet(ui, it) }
    }
    BottomSheet(open = ui.sheet == Sheet.Confirm || ui.over == Sheet.Confirm, onDismiss = ui::closeSheet) { _ ->
        ui.confirm?.let { ConfirmSheet(ui, it) }
    }
    BottomSheet(open = ui.sheet == Sheet.Jam, onDismiss = ui::closeSheet) { _ ->
        JamSheet(ui)
    }
    BottomSheet(open = ui.sheet == Sheet.SongInfo || ui.over == Sheet.SongInfo, onDismiss = ui::closeSheet) { _ ->
        ui.infoTrack?.let { SongInfoSheet(ui, it) }
    }
    BottomSheet(open = ui.sheet == Sheet.Related || ui.over == Sheet.Related, onDismiss = ui::closeSheet, tall = true) { drag ->
        ui.infoTrack?.let { RelatedSheet(ui, it, state, drag) }
    }
    BottomSheet(open = ui.sheet == Sheet.EditPlaylist, onDismiss = ui::closeSheet) { _ ->
        ui.editAsk?.let { EditPlaylistSheet(ui, it) }
    }
}

private val RowHeight = 64.dp

/**
 * Up next: what plays now, "Added by you" (always plays first; drag the grip to reorder),
 * then the rest of the list and its autoplay, with the autoplay switch. Swipe a row right to
 * play it next or left to remove it (both with Undo), tap it to play it, long-press it for its menu.
 */
@Composable
private fun ColumnScope.UpNext(ui: Ui, state: PlayerState, queue: QueueView, modifier: Modifier) {
    val player = ui.player
    val autoplay by player.autoplay.collectAsState()
    val source by player.source.collectAsState()
    val jam by player.jam.state.collectAsState()
    val density = LocalDensity.current
    // A row is 64, or taller with large text: measured from the rows themselves.
    var measuredRow by remember { mutableFloatStateOf(0f) }
    val rowPx = if (measuredRow > 0f) measuredRow else with(density) { RowHeight.toPx() }
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()

    // Reordering: which added song is lifted, and how far it has moved.
    var lifted by remember { mutableIntStateOf(-1) }
    var liftDy by remember { mutableFloatStateOf(0f) }
    val settle = remember { Animatable(0f) }
    LaunchedEffect(queue) {
        lifted = -1
        liftDy = 0f
    }
    val userCount by rememberUpdatedState(queue.user.size)
    // Where the lifted song would land; read when needed, so the gesture's callbacks see it now.
    fun targetSlot(): Int = if (lifted >= 0) (lifted + (liftDy / rowPx).roundToInt()).coerceIn(0, userCount - 1) else -1

    Column(modifier.padding(start = 20.dp, end = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.up_next), color = Ytm.text, style = tight(24.sp, FontWeight.ExtraBold, letterSpacing = (-0.03).em))
                source?.let {
                    Spacer(Modifier.height(1.dp))
                    Text(stringResource(R.string.playing_from_name, it.name), color = Ytm.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(Icons.Close, stringResource(R.string.close_queue), onClick = ui::closeSheet)
        }
        if (jam.active) {
            // In a jam: the room's queue. The host keeps it in order here; a guest sees it.
            Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                QueueButton(Icons.Users, stringResource(R.string.jam_in_a_jam), on = true) { ui.openJam() }
                if (jam.host) OrderChips(ui, jam)
            }
        } else Row(Modifier.padding(top = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QueueButton(Icons.ShuffleL, stringResource(R.string.shuffle), on = state.shuffle) { player.toggleShuffle() }
            queue.current?.let { cur -> QueueButton(Icons.Disc, stringResource(R.string.related), on = false) { ui.openRelated(cur.item.toTrack()) } }
            if (queue.user.isNotEmpty()) {
                QueueButton(Icons.ListX, stringResource(R.string.clear), on = false) {
                    val removed = player.clearAdded()
                    if (removed.isNotEmpty()) ui.toast(ui.string(R.string.toast_cleared), { player.restoreAll(removed) })
                }
            }
        }
    }
    // Rows keep their key while the list changes around them (a song's id and which copy of
    // it this is), so they slide to their new places and fade in and out (320 ms).
    val userKeys = remember(queue.user) { stableKeys("u", queue.user) }
    val restKeys = remember(queue.rest) { stableKeys("r", queue.rest) }
    // The rows there when the sheet opened; any row after that is new and slides in from the left.
    val known = remember { (userKeys + restKeys).toMutableSet() }
    val reordering = lifted >= 0
    val place = if (reordering) null else motion.moveTween<IntOffset>(320, Settle)
    LazyColumn(
        Modifier.fillMaxWidth().weight(1f),
        contentPadding = PaddingValues(bottom = sheetBottom() + 20.dp),
    ) {
        item { QueueSection(stringResource(R.string.now_playing_section)) }
        queue.current?.let { cur -> item(key = "now") { NowRow(cur, state.isPlaying) } }
        if (!jam.active) item {
            QueueSection(
                stringResource(R.string.added_by_you),
                pluralStringResource(R.plurals.added_count, queue.user.size, queue.user.size),
            )
        }
        if (queue.user.isEmpty() && !jam.active) {
            item { Text(stringResource(R.string.added_empty), color = Ytm.dim, fontSize = 13.5.sp, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp)) }
        }
        itemsIndexed(queue.user, key = { i, _ -> userKeys[i] }) { i, item ->
            // The others make room for the lifted one as it passes them.
            val target = targetSlot()
            val shift = when {
                lifted < 0 || i == lifted -> 0f
                target > lifted && i in (lifted + 1)..target -> -rowPx
                target < lifted && i in target until lifted -> rowPx
                else -> 0f
            }
            val shiftAnim by animateFloatAsState(shift, motion.moveTween(220), label = "qshift")
            val isLifted = i == lifted
            Box(
                Modifier.animateItem(fadeInSpec = motion.fadeTween<Float>(320), placementSpec = place, fadeOutSpec = motion.fadeTween<Float>(200))
                    .slideInIfNew(known, userKeys[i])
                    .onSizeChanged { if (it.height > 0) measuredRow = it.height.toFloat() }
                    .zIndex(if (isLifted) 5f else 0f).graphicsLayer {
                    translationY = if (isLifted) liftDy + settle.value else shiftAnim
                    val s = if (isLifted) 1.02f else 1f
                    scaleX = s
                    scaleY = s
                },
            ) {
                QueueRow(
                    ui, item, dimmed = false,
                    lifted = isLifted,
                    grip = if (jam.active) null else Modifier.pointerInput(item.index) {
                        detectDragGestures(
                            onDragStart = { lifted = i; liftDy = 0f },
                            onDrag = { c, d -> c.consume(); liftDy += d.y },
                            onDragEnd = {
                                val from = lifted
                                val to = targetSlot()
                                scope.launch {
                                    // Settle into the new slot, then move it in the queue (which redraws the list in its new order).
                                    settle.snapTo(0f)
                                    settle.animateTo((to - from) * rowPx - liftDy, motion.moveTween(220))
                                    liftDy = (to - from) * rowPx
                                    settle.snapTo(0f)
                                    if (from >= 0 && to != from) player.moveAdded(from, to) else { lifted = -1; liftDy = 0f }
                                }
                            },
                            onDragCancel = { lifted = -1; liftDy = 0f },
                        )
                    },
                )
            }
        }
        if (!jam.guest) item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.autoplay), color = Ytm.text, style = tight(14.sp, FontWeight.Bold))
                    Text(stringResource(R.string.autoplay_note), color = Ytm.dim, style = tight(12.sp, FontWeight.Medium))
                }
                Switch(autoplay, stringResource(R.string.autoplay)) { player.setAutoplay(it) }
            }
        }
        itemsIndexed(queue.rest, key = { i, _ -> restKeys[i] }) { i, item ->
            Box(Modifier.animateItem(fadeInSpec = motion.fadeTween<Float>(320), placementSpec = place, fadeOutSpec = motion.fadeTween<Float>(200)).slideInIfNew(known, restKeys[i])) {
                QueueRow(ui, item, dimmed = !autoplay && item.origin == Origin.Auto, lifted = false, grip = null)
            }
        }
    }
}

/** Keys that stay with a song as the list changes: its id, and which copy of it in the list this is. */
private fun stableKeys(prefix: String, items: List<QueueItem>): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val n = seen.getOrDefault(item.id, 0)
        seen[item.id] = n + 1
        "$prefix-${item.id}-$n"
    }
}

/** A section heading in the queue: bold 14, with an optional dim line under it. */
@Composable
private fun QueueSection(title: String, note: String? = null) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 6.dp)) {
        Text(title, color = Ytm.text, style = tight(14.sp, FontWeight.Bold))
        if (note != null) Text(note, color = Ytm.dim, style = tight(12.sp, FontWeight.Medium))
    }
}

/**
 * The pill buttons under the queue's title: Shuffle, Clear. The pill is drawn 38 tall; the
 * touch area around it is 48, and the press shows on the pill.
 */
@Composable
private fun QueueButton(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.heightIn(min = 48.dp).clickable(press, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(19.dp)).background(if (on) Ytm.chipSelBg else Ytm.surface2)
                .indication(press, LocalIndication.current).padding(start = 11.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val fg = if (on) Ytm.chipSelFg else Ytm.text
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** The on/off switch: 51 x 31, the accent when on, with a white thumb. Its shadow keeps the thumb apart from a light accent. */
@Composable
fun Switch(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val motion = LocalMotion.current
    val knob by animateFloatAsState(if (on) 1f else 0f, motion.moveTween(220), label = "switch")
    Box(
        Modifier.size(width = 60.dp, height = 48.dp)
            .clickable(role = Role.Switch, onClickLabel = label) { onChange(!on) }
            .semantics {
                contentDescription = label
                toggleableState = ToggleableState(on)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 51.dp, height = 31.dp).background(if (on) Ytm.accent else Ytm.ov2, RoundedCornerShape(16.dp))) {
            Box(
                Modifier.padding(start = 2.dp, top = 2.dp).size(27.dp)
                    .graphicsLayer { translationX = knob * 20.dp.toPx() }
                    .dropShadow(CircleShape, Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.25f), offset = DpOffset(0.dp, 2.dp)))
                    .background(Color.White, CircleShape),
            )
        }
    }
}

@Composable
private fun NowRow(item: QueueItem, playing: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp)) {
            Cover(thumbsOf(item), 56.dp, Modifier.size(56.dp), RoundedCornerShape(12.dp))
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                EqBars(playing, Color.White)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = Ytm.accent, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.artist, color = Ytm.dim, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Three bars that bounce while playing (still when paused or with Reduce motion). */
@Composable
fun EqBars(playing: Boolean, color: Color) {
    val motion = LocalMotion.current
    Row(Modifier.size(14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        if (playing && !motion.still) {
            val t = rememberInfiniteTransition(label = "eq")
            listOf(900, 700, 1100).forEach { ms ->
                val h by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(motion.move(ms)), RepeatMode.Reverse), label = "eqBar")
                Box(Modifier.weight(1f).fillMaxHeight(h).background(color, RoundedCornerShape(1.dp)))
            }
        } else {
            listOf(0.5f, 0.9f, 0.35f).forEach { h -> Box(Modifier.weight(1f).fillMaxHeight(h).background(color, RoundedCornerShape(1.dp))) }
        }
    }
}

private fun thumbsOf(item: QueueItem): List<Thumb> = listOfNotNull(item.artwork?.let { Thumb(it, 1200, 1200) })

/** [grip] is the drag handle's gesture, for the songs that can be reordered. */
@Suppress("ModifierParameter")
@Composable
private fun QueueRow(ui: Ui, item: QueueItem, dimmed: Boolean, lifted: Boolean, grip: Modifier?) {
    val player = ui.player
    SwipeRow(
        onClick = { player.skipTo(item.index) },
        onLongClick = { ui.openMenu(item.item.toTrack(), queued = item.index) },
        // Right: this song plays next (into "Added by you"), with Undo.
        onSwipeRight = {
            val moved = player.moveToNext(item.index)
            if (moved != null) ui.toast(ui.string(R.string.toast_playing_next, item.title), { player.undoMoveToNext(moved) })
        },
        rightLabel = stringResource(R.string.play_next),
        onSwipeLeft = {
            val removed = player.remove(item.index)
            if (removed != null) ui.toast(ui.string(R.string.toast_removed), { player.restore(removed) })
        },
        leftLabel = stringResource(R.string.remove),
        modifier = Modifier.graphicsLayer { alpha = if (dimmed) 0.45f else 1f }
            .then(
                if (lifted) {
                    Modifier.dropShadow(RoundedCornerShape(16.dp), Shadow(radius = 26.dp, color = Color.Black.copy(alpha = 0.4f), offset = DpOffset(0.dp, 10.dp)))
                        .clip(RoundedCornerShape(16.dp)).background(Ytm.surface2.compositeOn(Ytm.menu))
                } else {
                    Modifier
                },
            ),
    ) {
        // The grip's touch area is 48 and reaches the edge; the icon stays where it was.
        Row(Modifier.fillMaxSize().padding(start = 16.dp, end = if (grip != null) 2.dp else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(thumbsOf(item), 48.dp, Modifier.size(48.dp), RoundedCornerShape(12.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, color = Ytm.text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (item.explicit) {
                        Spacer(Modifier.width(6.dp))
                        ExplicitBadge()
                    }
                }
                Text(item.artist, color = Ytm.dim, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // In a jam: who put it there.
                item.addedBy?.let { Text(stringResource(R.string.added_by, it), color = Ytm.accent, style = tight(11.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            if (grip != null) {
                val label = stringResource(R.string.drag_to_reorder)
                Box(grip.size(48.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Grip, contentDescription = null, tint = Ytm.faint, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

private fun Color.compositeOn(under: Color): Color = Color(
    red * alpha + under.red * (1 - alpha),
    green * alpha + under.green * (1 - alpha),
    blue * alpha + under.blue * (1 - alpha),
)

/**
 * A song's menu: Play next, Add to queue, Add to playlist, Like and Dislike, Go to album and artist (on the
 * way), Start radio, Don't recommend this artist, Download (or its progress, or Remove
 * download), Share. An upload has Delete upload instead of Download and Share.
 *
 * Opened on a row of Up next ([queued], its list index), the song is in the queue already:
 * Play next moves that row up instead of adding the song again, and Remove from queue stands
 * where Add to queue would.
 */
@Composable
private fun SongMenu(ui: Ui, track: Track, queued: Int? = null) {
    val liked by ui.library.liked.collectAsState()
    val disliked by ui.library.disliked.collectAsState()
    val isLiked = track.id in liked
    val isDisliked = track.id in disliked
    val downloads by ui.offline.states.collectAsState()
    val dl = downloads[track.id]
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = sheetBottom())) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(track.thumbs, 56.dp, Modifier.size(56.dp), RoundedCornerShape(12.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Ytm.text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(track.artistLine.takeIf { it.isNotEmpty() }, track.album?.name).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = Ytm.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ytm.line))
        Spacer(Modifier.height(6.dp))
        if (queued != null) {
            MenuItem(Icons.ListStart, stringResource(R.string.play_next)) { ui.closeSheet(); ui.queuedPlayNext(queued, track) }
            MenuItem(Icons.ListX, stringResource(R.string.remove_from_queue)) { ui.closeSheet(); ui.queuedRemove(queued, track) }
        } else {
            MenuItem(Icons.ListStart, stringResource(R.string.play_next)) { ui.closeSheet(); ui.playNext(track) }
            MenuItem(Icons.ListPlus, stringResource(R.string.add_to_queue)) { ui.closeSheet(); ui.addToQueue(track) }
        }
        MenuItem(Icons.PlaylistAdd, stringResource(R.string.add_to_playlist)) { ui.closeSheet(); ui.addToPlaylist(track) }
        Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Ytm.line))
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MenuToggle(if (isLiked) Icons.HeartFilled else Icons.Heart, stringResource(if (isLiked) R.string.liked else R.string.like), isLiked, Modifier.weight(1f)) { ui.toggleLike(track) }
            MenuToggle(if (isDisliked) Icons.ThumbsDownFilled else Icons.ThumbsDown, stringResource(R.string.dislike), isDisliked, Modifier.weight(1f)) { ui.toggleDislike(track) }
        }
        val album = track.album?.takeIf { it.id != null }
        val artist = track.artists.firstOrNull { it.id != null }
        MenuItem(Icons.Disc, stringResource(R.string.go_to_album), enabled = album != null) { ui.closeAll(); ui.goToAlbum(track) }
        MenuItem(Icons.User, stringResource(R.string.go_to_artist), enabled = artist != null) { ui.closeAll(); ui.goToArtist(track) }
        MenuItem(Icons.Radio, stringResource(R.string.start_radio)) {
            ui.closeSheet()
            ui.player.play(track)
            ui.toast(ui.string(R.string.toast_radio, track.title))
        }
        if (track.artists.isNotEmpty()) {
            MenuItem(Icons.Ban, stringResource(R.string.dont_recommend_artist)) { ui.closeSheet(); ui.banArtist(track) }
        }
        when {
            dl == null -> MenuItem(Icons.Download, stringResource(R.string.download)) { ui.closeSheet(); ui.download(listOf(track)) }
            dl.status == DownloadStatus.Done -> MenuItem(Icons.CircleCheck, stringResource(R.string.remove_download)) { ui.closeSheet(); ui.removeDownload(track) }
            else -> {
                val label = when (dl.status) {
                    DownloadStatus.Downloading -> stringResource(R.string.downloading_percent, (dl.fraction * 100).roundToInt())
                    DownloadStatus.Failed -> stringResource(R.string.download_failed_retry)
                    else -> stringResource(R.string.download_queued)
                }
                if (dl.status == DownloadStatus.Failed) {
                    MenuItem(Icons.Download, label) { ui.closeSheet(); ui.download(listOf(track)) }
                } else {
                    MenuItem(Icons.Download, label, trailing = { DownloadMark(dl, Modifier.size(22.dp)) }) { ui.closeSheet(); ui.removeDownload(track) }
                }
            }
        }
        if (track.uploadEntity != null && ui.library.signedIn) {
            MenuItem(Icons.Trash, stringResource(R.string.delete_upload)) { ui.closeSheet(); ui.deleteUpload(track) }
        }
        SpeedMenuItem(ui, track)
        MenuItem(Icons.Info, stringResource(R.string.song_info)) { ui.openSongInfo(track) }
        if (!track.uploaded) MenuItem(Icons.Share, stringResource(R.string.share)) { ui.closeSheet(); ui.share(track) }
    }
}

@Composable
internal fun MenuItem(icon: ImageVector, label: String, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, color = Ytm.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Like and Dislike: two equal buttons; the chosen one turns light. */
@Composable
private fun MenuToggle(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).background(if (on) Ytm.chipSelBg else Ytm.surface2).clickable(onClick = onClick)
            .semantics { stateDescription = if (on) label else "" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (on) Ytm.chipSelFg else Ytm.text
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The sleep timer: Off, 5, 15 or 30 minutes, an hour, or the end of the song. */
@Composable
private fun SleepOptions(ui: Ui) {
    val sleep by ui.player.sleep.collectAsState()
    val player = ui.player
    Column(Modifier.padding(bottom = sheetBottom())) {
        SheetTitle(stringResource(R.string.sleep_timer))
        fun pick(label: String, act: () -> Unit) {
            act()
            ui.closeSheet()
            ui.toast(label)
        }
        SleepRow(stringResource(R.string.off), sleep == Sleep.Off) { pick(ui.string(R.string.toast_sleep_off)) { player.sleepOff() } }
        listOf(5, 15, 30, 60).forEach { m ->
            val on = (sleep as? Sleep.After)?.minutes == m
            SleepRow(if (m == 60) stringResource(R.string.sleep_one_hour) else pluralStringResource(R.plurals.sleep_minutes, m, m), on) { pick(ui.plural(R.plurals.toast_sleep_minutes, m, m)) { player.sleepAfter(m) } }
        }
        SleepRow(stringResource(R.string.sleep_end_of_song), sleep == Sleep.EndOfSong) { pick(ui.string(R.string.toast_sleep_end)) { player.sleepAtEndOfSong() } }
    }
}

@Composable
private fun SleepRow(label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = onClick).padding(horizontal = 20.dp)
            .semantics { stateDescription = if (on) label else "" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Moon, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = Ytm.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (on) Icon(Icons.Check, contentDescription = null, tint = Ytm.accent, modifier = Modifier.size(22.dp))
    }
}

/** The menu of an album, a playlist or an artist: its header, then its actions. */
@Composable
private fun ActionsMenu(ui: Ui, menu: ActionMenu) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = sheetBottom())) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(menu.thumbs, 56.dp, Modifier.size(56.dp), if (menu.round) CircleShape else RoundedCornerShape(12.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(menu.title, color = Ytm.text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (menu.subtitle.isNotEmpty()) Text(menu.subtitle, color = Ytm.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ytm.line))
        Spacer(Modifier.height(6.dp))
        for (a in menu.actions) {
            MenuItem(a.icon, a.label, enabled = a.enabled) {
                ui.closeSheet()
                a.run()
            }
        }
    }
}

/** A row added while the queue is open (Undo, Play next) slides in from 28 to the left as it fades in. */
@Composable
private fun Modifier.slideInIfNew(known: MutableSet<String>, key: String): Modifier {
    val motion = LocalMotion.current
    val x = remember { Animatable(if (known.add(key)) -28f else 0f) }
    LaunchedEffect(Unit) { if (x.value != 0f) x.animateTo(0f, motion.moveTween(320, Settle)) }
    return graphicsLayer { translationX = x.value.dp.toPx() }
}
