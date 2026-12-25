package io.github.grapedjuice.ytmrs.ui.np

import android.content.Intent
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.SignInActivity
import io.github.grapedjuice.ytmrs.innertube.Comment
import io.github.grapedjuice.ytmrs.innertube.CommentReader
import io.github.grapedjuice.ytmrs.innertube.TextTimes
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.Who
import io.github.grapedjuice.ytmrs.innertube.videoOf
import io.github.grapedjuice.ytmrs.innertube.who
import io.github.grapedjuice.ytmrs.player.toTrack
import io.github.grapedjuice.ytmrs.ui.AccountState
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.BusyRing
import io.github.grapedjuice.ytmrs.ui.Cover
import io.github.grapedjuice.ytmrs.ui.EmptyPage
import io.github.grapedjuice.ytmrs.ui.Failed
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.Load
import io.github.grapedjuice.ytmrs.ui.LoadMoreAtEnd
import io.github.grapedjuice.ytmrs.ui.RowBones
import io.github.grapedjuice.ytmrs.ui.SheetTitle
import io.github.grapedjuice.ytmrs.ui.Skeleton
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.icon
import io.github.grapedjuice.ytmrs.ui.minTouchTarget
import io.github.grapedjuice.ytmrs.ui.settings.Segmented
import io.github.grapedjuice.ytmrs.ui.tight

/** The icons only the comments use. */
private object CommentIcons {
    val Bubble = icon("comments", "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z")
    private const val THUMB = "M15 5.88L14 10h5.83a2 2 0 0 1 1.92 2.56l-2.33 8A2 2 0 0 1 17.5 22H4a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2h2.76a2 2 0 0 0 1.79-1.11L12 2a3.13 3.13 0 0 1 3 3.88z"
    val ThumbsUp = icon("thumbs_up", "M7 10v12", THUMB)
    val ThumbsUpFilled = icon("thumbs_up_filled", THUMB, fills = listOf(THUMB))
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

/** The comments of [track], the top or the newest first, with their replies under them, and a field to write one in. */
@Composable
private fun ColumnScope.CommentsSheet(ui: Ui, track: Track, drag: Modifier) {
    val context = LocalContext.current
    val model = AppModel.get(context)
    val scope = rememberCoroutineScope()
    val player by ui.player.state.collectAsState()
    val account by model.account.state.collectAsState()
    // As someone else the list is another one: what can be done with it is the account's.
    val epoch by model.account.epoch.collectAsState()
    val s = remember(track.id, epoch, model.commentDesk.outdated) {
        val services = model.services
        val api = services.api
        val listed = ui.player.state.value.takeIf { it.mediaId == track.id }?.listedId
        CommentsState({ CommentReader(api, api.who) }, { api.videoOf(track) }, track, listed, scope, model.commentDesk.likes()) { services.accountLoaded.await() }
    }
    val draft = remember(track.id) { model.commentDesk.draft(track.id) }
    val focus = LocalFocusManager.current
    DisposableEffect(draft, s) {
        val watcher = { made: Made? ->
            focus.clearFocus()
            made != null && s.add(made)
        }
        draft.watcher = watcher
        // Opened again meanwhile, another sheet watches it now.
        onDispose { if (draft.watcher === watcher) draft.watcher = null }
    }
    // A comment's Reply was tapped: the field gets the keyboard.
    var asked by remember { mutableStateOf(false) }
    val signIn = { context.startActivity(Intent(context, SignInActivity::class.java)) }
    val acts = CommentActs(
        signedIn = account is AccountState.SignedIn,
        who = s.who,
        like = { c -> if (account is AccountState.SignedIn) s.who?.let { s.likes.toggle(c, it) } else ui.toast(ui.string(R.string.comments_sign_in_like), R.string.sign_in, signIn) },
        reply = { to ->
            draft.answer(to)
            asked = true
        },
    )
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
            Load.Loading -> Skeleton(Modifier.padding(top = 4.dp)) { RowBones(6, height = 72.dp, lead = 32.dp, shape = CircleShape) }
            is Load.Failed -> Failed(load.message, onRetry = s::start)
            is Load.Ready -> if (s.list.isEmpty()) {
                EmptyPage(CommentIcons.Bubble, stringResource(if (load.value) R.string.comments_none else R.string.comments_off))
            } else {
                // Its times are for the song it was opened for.
                val seek: ((Int) -> Unit)? = if (s.timesFit && player.mediaId == track.id) { sec -> ui.player.seekTo(sec * 1000L) } else null
                Comments(s, track.duration, seek, acts)
            }
        }
    }
    if ((s.load as? Load.Ready)?.value == true) {
        CommentComposer(model, account, draft, s, asked, onAsked = { asked = false }, onSignIn = signIn)
    } else {
        Spacer(Modifier.navigationBarsPadding())
    }
}

/** What a tap on a comment's buttons does. */
private class CommentActs(val signedIn: Boolean, val who: Who?, val like: (Comment) -> Unit, val reply: (ReplyTo) -> Unit)

@Composable
private fun Comments(s: CommentsState, length: Int?, seek: ((Int) -> Unit)?, acts: CommentActs) {
    // Another order starts at its top.
    val list = remember(s, s.newest) { LazyListState() }
    // What was just written is above what shows, or in a thread that may be out of sight.
    LaunchedEffect(s, s.goTo) {
        if (s.goTo == null) return@LaunchedEffect
        s.placeToGo()?.let { list.scrollToItem(it) }
        s.wentThere()
    }
    LoadMoreAtEnd(list, s.next != null && !s.busy && !s.failed, s::more)
    LazyColumn(state = list, contentPadding = PaddingValues(bottom = 12.dp)) {
        for (c in s.list) {
            item(key = c.id, contentType = "comment") {
                // One without replies has them once it was answered here.
                val more: (() -> Unit)? = if (c.repliesToken != null || s.replies[c.id] != null) ({ s.toggleReplies(c) }) else null
                CommentRow(c, c, s.likes, acts, length, seek, s.replies[c.id]?.open == true, more)
            }
            val r = s.replies[c.id]?.takeIf { it.open } ?: continue
            items(r.list, key = { "${c.id}/${it.id}" }, contentType = { "comment" }) { CommentRow(it, c, s.likes, acts, length, seek, false, null) }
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

/** One comment: [top] itself, or a reply in its thread. With [onReplies] a button under it opens its replies, or puts them away ([open]). */
@Composable
private fun CommentRow(c: Comment, top: Comment, likes: CommentLikes, acts: CommentActs, length: Int?, seek: ((Int) -> Unit)?, open: Boolean, onReplies: (() -> Unit)?) {
    val indent: Dp = if (c.id == top.id) 0.dp else INDENT
    Row(Modifier.fillMaxWidth().padding(start = 16.dp + indent, end = 16.dp, top = 10.dp)) {
        val size = if (indent > 0.dp) 24.dp else 32.dp
        Cover(listOfNotNull(c.avatar?.let { Thumb(it, 88, 88) }), size, Modifier.size(size), CircleShape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    c.author, color = if (c.creator) Ytm.accentText else Ytm.text, style = tight(13.5.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis,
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
            Foot(c, likes, acts, c.replyIn(top, acts.who)?.takeIf { acts.signedIn })
            if (onReplies != null) {
                val label = if (c.replies.isEmpty()) stringResource(R.string.comments_replies) else counted(R.plurals.n_replies, c.replies)
                TextButton(label, Modifier, if (open) Icons.ChevronDown else Icons.ChevronRight, onReplies)
            }
        }
    }
}

/**
 * The thumb, which likes it, with how many do, a button to answer it as [to], and a heart when the
 * channel gave it one. Drawn 36 tall; taps land in 48.
 */
@Composable
private fun Foot(c: Comment, likes: CommentLikes, acts: CommentActs, to: ReplyTo?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val liked = likes.liked(c)
        val count = likes.count(c)
        val many = if (count.isEmpty()) null else counted(R.plurals.comments_likes, count)
        // Signed out it says that it takes an account; where the account can't, it only tells how many.
        if (!acts.signedIn || likes.can(c)) {
            val label = listOfNotNull(stringResource(R.string.comments_like), many).joinToString(", ")
            Box(
                Modifier.heightIn(min = 36.dp).minTouchTarget().clip(Ytm.corners.panel(8))
                    .toggleable(liked, role = Role.Checkbox) { acts.like(c) }.semantics { contentDescription = label },
                contentAlignment = Alignment.CenterStart,
            ) { LikeCount(count, liked, Modifier.clearAndSetSemantics {}.widthIn(min = 48.dp).padding(end = 8.dp)) }
        } else if (many != null) {
            LikeCount(count, liked, Modifier.heightIn(min = 36.dp).padding(end = 8.dp).then(said(many)))
        }
        if (to != null) {
            Box(
                Modifier.heightIn(min = 36.dp).minTouchTarget().clip(Ytm.corners.panel(8)).clickable(role = Role.Button) { acts.reply(to) }.padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.comments_reply), color = Ytm.dim, style = tight(12.5.sp, FontWeight.Bold), maxLines = 1) }
        }
        if (c.hearted) Icon(Icons.HeartFilled, contentDescription = stringResource(R.string.comments_hearted), tint = Ytm.accentText, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun LikeCount(count: String, on: Boolean, modifier: Modifier) {
    val color: Color = if (on) Ytm.accentText else Ytm.dim
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (on) CommentIcons.ThumbsUpFilled else CommentIcons.ThumbsUp, contentDescription = null, tint = color, modifier = Modifier.size(15.dp))
        if (count.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(count, color = color, style = tight(12.5.sp, FontWeight.Medium), maxLines = 1)
        }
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
            Icon(icon, contentDescription = null, tint = Ytm.accentText, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = Ytm.accentText, style = tight(13.5.sp, FontWeight.Bold))
    }
}

/** [text] with the times in it to tap, when there is something to [seek]. */
@Composable
private fun timed(text: String, length: Int?, seek: ((Int) -> Unit)?): AnnotatedString {
    val accent = Ytm.accentText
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
