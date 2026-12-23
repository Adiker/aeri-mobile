package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Comment
import io.github.grapedjuice.ytmrs.innertube.TextTimes
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.player.toTrack
import io.github.grapedjuice.ytmrs.ui.BusyRing
import io.github.grapedjuice.ytmrs.ui.Cover
import io.github.grapedjuice.ytmrs.ui.Failed
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.Load
import io.github.grapedjuice.ytmrs.ui.LoadMoreAtEnd
import io.github.grapedjuice.ytmrs.ui.Loading
import io.github.grapedjuice.ytmrs.ui.SheetTitle
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.icon
import io.github.grapedjuice.ytmrs.ui.settings.Segmented
import io.github.grapedjuice.ytmrs.ui.sheetBottom
import io.github.grapedjuice.ytmrs.ui.tight

/** The icons only the comments use. */
private object CommentIcons {
    val Bubble = icon("comments", "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z")
    val ThumbsUp = icon("thumbs_up", "M7 10v12", "M15 5.88L14 10h5.83a2 2 0 0 1 1.92 2.56l-2.33 8A2 2 0 0 1 17.5 22H4a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2h2.76a2 2 0 0 0 1.79-1.11L12 2a3.13 3.13 0 0 1 3 3.88z")
}

/** What people say about the song that plays. An upload has no comments. */
internal val commentsAction = NpAction { scene ->
    val ui = scene.ui
    val track = scene.queue.current?.item?.toTrack()
    if (track == null || track.uploaded) return@NpAction null
    NpButton(CommentIcons.Bubble, stringResource(R.string.comments)) { ui.openSheet { drag -> CommentsSheet(ui, track, drag) } }
}

/** Lines of a comment before "Read more". */
private const val LINES = 6

/** How far replies stand in, and what is left of a comment's picture there. */
private val INDENT = 44.dp

/** The comments of [track], the top or the newest first, with their replies under them. */
@Composable
private fun ColumnScope.CommentsSheet(ui: Ui, track: Track, drag: Modifier) {
    val api = YtmServices.get(LocalContext.current).api
    val scope = rememberCoroutineScope()
    val player by ui.player.state.collectAsState()
    val s = remember(track.id) { CommentsState(api, track, ui.player.state.value.takeIf { it.mediaId == track.id }?.listedId, scope) }
    Column(drag.fillMaxWidth()) {
        SheetTitle(stringResource(R.string.comments))
        val line = listOfNotNull(s.count, if (s.ofVideo) stringResource(R.string.comments_of_video) else null).joinToString(" • ")
        if (line.isNotEmpty()) Text(line, color = Ytm.dim, fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
    }
    if (s.sorts) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) {
            Segmented(listOf(stringResource(R.string.comments_top), stringResource(R.string.comments_newest)), if (s.newest) 1 else 0) {
                s.sort(it == 1) { ui.toast(ui.string(R.string.comments_failed)) }
            }
        }
    }
    // As tall whatever is in it, so the sheet doesn't jump as they come.
    Box(Modifier.fillMaxWidth().weight(1f)) {
        when (val load = s.load) {
            Load.Loading -> Loading()
            is Load.Failed -> Failed(load.message, onRetry = s::start)
            is Load.Ready -> if (s.list.isEmpty()) {
                Text(
                    stringResource(if (load.value) R.string.comments_none else R.string.comments_off), color = Ytm.dim, fontSize = 15.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                )
            } else {
                // Its times are for the song it was opened for.
                val seek: ((Int) -> Unit)? = if (s.timesFit && player.mediaId == track.id) { sec -> ui.player.seekTo(sec * 1000L) } else null
                Comments(s, track.duration, seek)
            }
        }
    }
}

@Composable
private fun Comments(s: CommentsState, length: Int?, seek: ((Int) -> Unit)?) {
    // Another order starts at its top.
    val list = remember(s.newest) { LazyListState() }
    LoadMoreAtEnd(list, s.next != null && !s.busy && !s.failed, s::more)
    LazyColumn(state = list, contentPadding = PaddingValues(bottom = sheetBottom())) {
        for (c in s.list) {
            item(key = c.id, contentType = "comment") { CommentRow(c, 0.dp, length, seek, s.replies[c.id]?.open == true) { s.toggleReplies(c) } }
            val r = s.replies[c.id]?.takeIf { it.open } ?: continue
            items(r.list, key = { "${c.id}/${it.id}" }, contentType = { "comment" }) { CommentRow(it, INDENT, length, seek, false, null) }
            if (r.busy) {
                item(key = "${c.id}/busy") { Box(Modifier.padding(start = 16.dp + INDENT, top = 14.dp, bottom = 14.dp)) { BusyRing(Ytm.dim) } }
            } else if (r.failed || r.next != null) {
                item(key = "${c.id}/more") {
                    TextButton(stringResource(if (r.failed) R.string.retry else R.string.comments_more_replies), Modifier.padding(start = 4.dp + INDENT)) { s.moreReplies(c.id) }
                }
            }
        }
        if (s.failed) {
            item(key = "failed") { Failed(R.string.comments_failed, onRetry = s::more) }
        } else if (s.busy) {
            item(key = "busy") { Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) { BusyRing(Ytm.dim) } }
        }
    }
}

/** One comment. With [onReplies] a button under it opens its replies, or puts them away ([open]). */
@Composable
private fun CommentRow(c: Comment, indent: Dp, length: Int?, seek: ((Int) -> Unit)?, open: Boolean, onReplies: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp + indent, end = 16.dp, top = 10.dp)) {
        val size = if (indent > 0.dp) 24.dp else 32.dp
        Cover(listOfNotNull(c.avatar?.let { Thumb(it, 88, 88) }), size, Modifier.size(size), CircleShape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.author, color = if (c.creator) Ytm.accent else Ytm.text, style = tight(13.5.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).then(if (c.creator) said(c.author + ", " + stringResource(R.string.comments_by_channel)) else Modifier),
                )
                Spacer(Modifier.width(8.dp))
                Text(c.published, color = Ytm.dim, style = tight(12.5.sp, FontWeight.Normal), maxLines = 1)
            }
            var all by rememberSaveable(c.id) { mutableStateOf(false) }
            var cut by remember(c.id) { mutableStateOf(false) }
            Text(
                timed(c.text, length, seek), color = Ytm.text, fontSize = 14.5.sp, lineHeight = 1.38.em, maxLines = if (all) Int.MAX_VALUE else LINES, overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!all) cut = it.hasVisualOverflow }, modifier = Modifier.padding(top = 4.dp),
            )
            if (cut && !all) TextButton(stringResource(R.string.comments_read_more), Modifier) { all = true }
            Likes(c)
            if (onReplies != null && c.repliesToken != null) {
                val label = if (c.replies.isEmpty()) stringResource(R.string.comments_replies) else counted(R.plurals.n_replies, c.replies)
                TextButton(label, Modifier, if (open) Icons.ChevronDown else Icons.ChevronRight, onReplies)
            }
        }
    }
}

/** How many liked it, and a heart when the channel did. Nothing where nobody has. */
@Composable
private fun Likes(c: Comment) {
    if (c.likes.isEmpty() && !c.hearted) return
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (c.likes.isNotEmpty()) {
            Row(said(counted(R.plurals.comments_likes, c.likes)), verticalAlignment = Alignment.CenterVertically) {
                Icon(CommentIcons.ThumbsUp, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(c.likes, color = Ytm.dim, style = tight(12.5.sp, FontWeight.Medium))
            }
        }
        if (c.hearted) Icon(Icons.HeartFilled, contentDescription = stringResource(R.string.comments_hearted), tint = Ytm.accent, modifier = Modifier.size(14.dp))
    }
}

/** Words to tap, as tall as a finger needs. */
@Composable
private fun TextButton(label: String, modifier: Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    Row(
        modifier.clip(Ytm.corners.panel(8)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Ytm.accent, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = Ytm.accent, style = tight(13.5.sp, FontWeight.Bold))
    }
}

/** [text] with the times in it to tap, when there is something to [seek]. */
@Composable
private fun timed(text: String, length: Int?, seek: ((Int) -> Unit)?): AnnotatedString {
    val accent = Ytm.accent
    val jumps = seek != null
    val go by rememberUpdatedState(seek)
    return remember(text, length, jumps, accent) {
        val times = if (jumps) TextTimes.find(text, length) else emptyList()
        if (times.isEmpty()) return@remember AnnotatedString(text)
        val styles = TextLinkStyles(
            style = SpanStyle(color = accent, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.None),
            pressedStyle = SpanStyle(textDecoration = TextDecoration.Underline),
        )
        buildAnnotatedString {
            append(text)
            for (t in times) addLink(LinkAnnotation.Clickable("t${t.seconds}", styles) { go?.invoke(t.seconds) }, t.range.first, t.range.last + 1)
        }
    }
}

/** [count] ("1.2K", as YouTube writes it) with its word. */
@Composable
private fun counted(plural: Int, count: String): String = pluralStringResource(plural, count.toIntOrNull() ?: 2, count)

/** What a screen reader says for it, in place of its texts. */
private fun said(words: String): Modifier = Modifier.clearAndSetSemantics { contentDescription = words }
