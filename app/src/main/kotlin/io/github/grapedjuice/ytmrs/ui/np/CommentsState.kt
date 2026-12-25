package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Comment
import io.github.grapedjuice.ytmrs.innertube.CommentPage
import io.github.grapedjuice.ytmrs.innertube.InnerTube
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.comments
import io.github.grapedjuice.ytmrs.innertube.commentsMore
import io.github.grapedjuice.ytmrs.innertube.videoOf
import io.github.grapedjuice.ytmrs.ui.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** The replies under one comment, while they show. */
internal data class Replies(val list: List<Comment> = emptyList(), val next: String?, val busy: Boolean = false, val failed: Boolean = false, val open: Boolean = true)

/**
 * The comments of [song], as far as they are loaded. [listed] is the music video it plays for, when
 * it does. The first ones are asked for once [ready] returns: when it is known who is signed in.
 */
@Stable
internal class CommentsState(
    private val api: InnerTube,
    private val song: Track,
    private val listed: String?,
    private val scope: CoroutineScope,
    val likes: CommentLikes,
    private val ready: suspend () -> Unit = {},
) {
    /** Ready with false: comments are turned off. */
    var load by mutableStateOf<Load<Boolean>>(Load.Loading)
        private set
    var count by mutableStateOf<String?>(null)
        private set
    var list by mutableStateOf<List<Comment>>(emptyList())
        private set
    var next by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var newest by mutableStateOf(false)
        private set
    /** Whether Top and Newest can be picked between. */
    var sorts by mutableStateOf(false)
        private set
    /** They were written under the song's music video. */
    var ofVideo by mutableStateOf(false)
        private set
    /** Writes a new one here; null where the account can't, and signed out. */
    var create by mutableStateOf<String?>(null)
        private set
    /** The one the list is to go to: a comment just written, or the one just answered. */
    var goTo by mutableStateOf<String?>(null)
        private set
    /** The times in them are times in the song that plays. */
    var timesFit = true
        private set
    val replies = mutableStateMapOf<String, Replies>()

    private var orders: Pair<String?, String?> = null to null
    private var job: Job? = null

    init {
        start()
    }

    /** Loads the first comments, from the beginning. */
    fun start() {
        job?.cancel()
        load = Load.Loading
        job = scope.launch {
            val page = try {
                ready()
                first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                load = Load.Failed(R.string.comments_failed)
                return@launch
            }
            if (page != null) {
                count = page.count
                create = page.create
                orders = page.top to page.newest
                sorts = page.top != null && page.newest != null && page.comments.isNotEmpty()
                list = page.comments
                next = page.next
            }
            load = Load.Ready(page != null)
        }
    }

    private suspend fun <T> io(ask: suspend () -> T): T = withContext(Dispatchers.IO) { ask() }

    /** The song's own, or its music video's when it has none: most songs are talked about there. */
    private suspend fun first(): CommentPage? {
        var found: CommentPage? = null
        for (id in listOfNotNull(listed, song.id).distinct()) {
            val page = io { api.comments(id) } ?: continue
            if (found != null && page.comments.isEmpty()) continue
            found = page
            // A new one goes there too, so this is said of an empty list as well.
            ofVideo = id != song.id
            timesFit = id == song.id
            if (page.comments.isNotEmpty()) return page
        }
        val video = io { api.videoOf(song) } ?: return found
        val page = io { api.comments(video.id) } ?: return found
        if (page.comments.isEmpty() && found != null) return found
        ofVideo = true
        val a = video.duration
        val b = song.duration
        timesFit = a != null && b != null && abs(a - b) <= SAME_LENGTH_S
        return page
    }

    /** Shows the newest first, or the top ones; [onFail] when they can't be loaded, and the list stays as it was. */
    fun sort(newest: Boolean, onFail: () -> Unit) {
        if (newest == this.newest) return
        val token = (if (newest) orders.second else orders.first) ?: return
        val was = this.newest
        this.newest = newest
        job?.cancel()
        busy = true
        failed = false
        job = scope.launch {
            try {
                val page = io { api.commentsMore(token) }
                replies.clear()
                list = page.comments
                next = page.next
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                this@CommentsState.newest = was
                onFail()
            }
            busy = false
        }
    }

    /** The next page, under the last one. */
    fun more() {
        val token = next ?: return
        if (busy) return
        busy = true
        failed = false
        job = scope.launch {
            try {
                val page = io { api.commentsMore(token) }
                val here = list.mapTo(HashSet()) { it.id }
                val fresh = page.comments.filter { it.id !in here }
                list = list + fresh
                // One that brings nothing new is the end.
                next = page.next.takeIf { fresh.isNotEmpty() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
            busy = false
        }
    }

    /** Opens or closes the replies under [c]; the first time they load. */
    fun toggleReplies(c: Comment) {
        val now = replies[c.id]
        when {
            now == null -> c.repliesToken?.let { loadReplies(c.id, Replies(next = it)) }
            else -> replies[c.id] = now.copy(open = !now.open)
        }
    }

    fun moreReplies(id: String) {
        replies[id]?.takeIf { !it.busy }?.let { loadReplies(id, it) }
    }

    private fun loadReplies(id: String, from: Replies) {
        val token = from.next ?: return
        replies[id] = from.copy(busy = true, failed = false)
        scope.launch {
            val page = try {
                io { api.commentsMore(token, replies = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            // The list was sorted anew meanwhile.
            val now = replies[id] ?: return@launch
            replies[id] = if (page == null) {
                now.copy(busy = false, failed = true)
            } else {
                val here = now.list.mapTo(HashSet()) { it.id }
                val fresh = page.comments.filter { it.id !in here }
                now.copy(list = now.list + fresh, next = page.next.takeIf { fresh.isNotEmpty() }, busy = false, failed = false)
            }
        }
    }

    /** Puts [made], which was just written, on top of the list, or of the replies it is one of ([to]), which open. */
    fun add(to: ReplyTo?, made: Comment) {
        if (to == null) {
            list = listOf(made) + list.filter { it.id != made.id }
            goTo = made.id
            return
        }
        val top = list.firstOrNull { it.id == to.thread } ?: return
        list = list.map { if (it.id == top.id) it.copy(replies = oneMore(it.replies)) else it }
        val now = replies[top.id]
        if (now != null) {
            replies[top.id] = now.copy(list = listOf(made) + now.list.filter { it.id != made.id }, open = true)
        } else {
            val first = Replies(listOf(made), next = top.repliesToken)
            replies[top.id] = first
            // The ones that were there already come in under it.
            loadReplies(top.id, first)
        }
        goTo = top.id
    }

    /** Where in the list, with the open replies in it, [goTo] stands; null when it isn't there. */
    fun placeToGo(): Int? {
        var at = 0
        for (c in list) {
            if (c.id == goTo) return at
            at++
            val r = replies[c.id]?.takeIf { it.open } ?: continue
            at += r.list.size
            if (r.busy || r.failed || r.next != null) at++
        }
        return null
    }

    fun wentThere() {
        goTo = null
    }

    internal companion object {
        /** [count], as YouTube writes it, and one more; a rounded one ("1.2K") stays. */
        fun oneMore(count: String): String = if (count.isEmpty()) "1" else count.toIntOrNull()?.takeIf { it < 999 }?.let { "${it + 1}" } ?: count

        /** A video this close in length to its song runs along with it. */
        const val SAME_LENGTH_S = 2
    }
}
