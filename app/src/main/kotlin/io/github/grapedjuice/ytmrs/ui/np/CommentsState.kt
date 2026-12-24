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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The replies under one comment, while they show. */
internal data class Replies(val list: List<Comment> = emptyList(), val next: String?, val busy: Boolean = false, val failed: Boolean = false, val open: Boolean = true)

/** The comments of [song], as far as they are loaded. [listed] is the music video it plays for, when it does. */
@Stable
internal class CommentsState(private val api: InnerTube, private val song: Track, private val listed: String?, private val scope: CoroutineScope) {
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
                first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                load = Load.Failed(R.string.comments_failed)
                return@launch
            }
            if (page != null) {
                count = page.count
                orders = page.top to page.newest
                sorts = page.top != null && page.newest != null && page.comments.isNotEmpty()
                list = page.comments
                next = page.next
            }
            load = Load.Ready(page != null)
        }
    }

    /** The song's own, or its music video's when it has none: most songs are talked about there. */
    private suspend fun first(): CommentPage? {
        var found: CommentPage? = null
        for (id in listOfNotNull(listed, song.id).distinct()) {
            val page = api.comments(id) ?: continue
            if (found == null || page.comments.isNotEmpty()) found = page
            if (page.comments.isEmpty()) continue
            ofVideo = id != song.id
            timesFit = id == song.id
            return page
        }
        val video = api.videoOf(song) ?: return found
        val page = api.comments(video.id) ?: return found
        if (page.comments.isEmpty()) return found ?: page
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
                val page = api.commentsMore(token)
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
                val page = api.commentsMore(token)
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
                api.commentsMore(token, replies = true)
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

    private companion object {
        /** A video this close in length to its song runs along with it. */
        const val SAME_LENGTH_S = 2
    }
}
