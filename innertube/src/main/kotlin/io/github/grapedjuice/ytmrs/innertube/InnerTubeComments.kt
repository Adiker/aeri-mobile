package io.github.grapedjuice.ytmrs.innertube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A comment on a song or video, or a reply to one. */
data class Comment(
    val id: String,
    /** The writer's handle ("@name"). */
    val author: String,
    val avatar: String?,
    /** When, in words ("2 weeks ago"). */
    val published: String,
    val text: String,
    /** How many liked it, as YouTube writes it ("1.2K"); empty for none. */
    val likes: String,
    /** How many replies, the same way. */
    val replies: String,
    /** Written by the channel the video is on. */
    val creator: Boolean = false,
    /** The channel gave it a heart. */
    val hearted: Boolean = false,
    /** Loads its replies ([commentsMore]). */
    val repliesToken: String? = null,
)

/** One page of comments, or of a comment's replies. */
data class CommentPage(
    val comments: List<Comment>,
    /** Loads the page after it. */
    val next: String?,
    /** How many there are in all, in words; on the first page. */
    val count: String? = null,
    /** Load the list in the other orders; on the first page. */
    val top: String? = null,
    val newest: String? = null,
)

/**
 * The first comments on [videoId], the top ones first; null when comments are turned off there.
 * Read signed out: nothing about it reaches the account.
 */
suspend fun InnerTube.comments(videoId: String): CommentPage? {
    val watch = callSignedOut("next", buildJsonObject { put("videoId", videoId) })
    return commentsMore(CommentParse.firstToken(watch) ?: return null)
}

/** The comments behind [token]: a further page, another order, or a comment's [replies]. */
suspend fun InnerTube.commentsMore(token: String, replies: Boolean = false): CommentPage =
    CommentParse.page(callSignedOut("next", buildJsonObject { put("continuation", token) }), replies)

/** The official music video of [song], by a signed-out search; only a sure match counts. */
suspend fun InnerTube.videoOf(song: Track): Track? {
    val artist = song.artists.firstOrNull() ?: return null
    if (song.duration == null || song.video) return null
    val hits = videosNamed("${song.title} ${artist.name}")
    return hits.take(5).firstOrNull { it.musicVideo && SongMatch.sameSong(it, song) }
}

/** Reads comments out of YouTube's answers: threads point by key at entities sent beside them. */
internal object CommentParse {
    /** The token of the first page, on the Comments tab of a `next` answer. */
    fun firstToken(watch: JsonElement?): String? {
        val tabs = watch["contents"]["singleColumnMusicWatchNextResultsRenderer"]["tabbedRenderer"]["watchNextTabbedResultsRenderer"]["tabs"].items
            .map { it["tabRenderer"] }
        // By its title in English; in another language by what it holds: Up next holds the queue,
        // Lyrics and Related are pages of their own, Comments a list loaded later.
        val tab = tabs.firstOrNull { it["title"].str == "Comments" } ?: tabs.firstOrNull { !it["content"]["sectionListRenderer"].isNull }
        return first(tab["content"], "continuation")
    }

    /** One page in [v]; with [replies] it is the replies to a comment. */
    fun page(v: JsonElement?, replies: Boolean = false): CommentPage {
        val items = v["onResponseReceivedEndpoints"].items.flatMap {
            it["reloadContinuationItemsCommand"]["continuationItems"].items + it["appendContinuationItemsAction"]["continuationItems"].items
        }
        val entities = v["frameworkUpdates"]["entityBatchUpdate"]["mutations"].items.mapNotNull { m -> m["entityKey"].str?.let { it to m["payload"] } }.toMap()
        val header = items.map { it["commentsHeaderRenderer"] }.firstOrNull { !it.isNull }
        val orders = header["sortMenu"]["sortFilterSubMenuRenderer"]["subMenuItems"].items.map { first(it["continuation"], "continuation") ?: first(it["serviceEndpoint"], "token") }
        val out = ArrayList<Comment>()
        read(items, entities, reply = replies, out)
        return CommentPage(
            comments = out.distinctBy { it.id },
            next = items.firstNotNullOfOrNull { token(it["continuationItemRenderer"]) },
            count = header["countText"]["runs"].items.joinToString("") { it["text"].str.orEmpty() }.ifEmpty { null },
            top = orders.getOrNull(0),
            newest = orders.getOrNull(1),
        )
    }

    /** A thread keeps its replies behind a token; a reply's own replies come inline, one level down. */
    private fun read(items: List<JsonElement>, entities: Map<String, JsonElement?>, reply: Boolean, out: MutableList<Comment>) {
        for (item in items) {
            val thread = item["commentThreadRenderer"]
            if (!thread.isNull) {
                val subs = thread["replies"]["commentRepliesRenderer"].let { r -> r["subThreads"].items.ifEmpty { r["contents"].items } }
                val token = if (reply) null else subs.firstNotNullOfOrNull { token(it["continuationItemRenderer"]) }
                comment(thread["commentViewModel"], entities, token)?.let { out += it }
                if (reply) read(subs, entities, reply = true, out)
            } else if (!item["commentViewModel"].isNull) {
                comment(item["commentViewModel"], entities, null)?.let { out += it }
            }
        }
    }

    private fun comment(model: JsonElement?, entities: Map<String, JsonElement?>, repliesToken: String?): Comment? {
        val vm = model["commentViewModel"].takeUnless { it.isNull } ?: model
        val id = vm["commentId"].str ?: return null
        val e = entities[vm["commentKey"].str]["commentEntityPayload"].takeUnless { it.isNull } ?: return null
        val state = entities[vm["toolbarStateKey"].str]["engagementToolbarStateEntityPayload"]
        val toolbar = e["toolbar"]
        return Comment(
            id = id,
            author = e["author"]["displayName"].str.orEmpty(),
            avatar = e["author"]["avatarThumbnailUrl"].str?.takeIf { it.isNotEmpty() },
            published = e["properties"]["publishedTime"].str.orEmpty(),
            text = e["properties"]["content"]["content"].str.orEmpty().trimStart('\u200b').trim(),
            likes = toolbar["likeCountNotliked"].str.orEmpty().trim().takeIf { it != "0" }.orEmpty(),
            replies = toolbar["replyCount"].str.orEmpty().trim().takeIf { it != "0" }.orEmpty(),
            creator = e["author"]["isCreator"].bool == true,
            hearted = state["heartState"].str == "TOOLBAR_HEART_STATE_HEARTED",
            repliesToken = repliesToken,
        )
    }

    private fun token(r: JsonElement?): String? =
        r["continuationEndpoint"]["continuationCommand"]["token"].str ?: r["button"]["buttonRenderer"]["command"]["continuationCommand"]["token"].str

    /** The first string under [key], anywhere in [v]. */
    private fun first(v: JsonElement?, key: String): String? = when (v) {
        is JsonObject -> v[key].str ?: v.values.firstNotNullOfOrNull { first(it, key) }
        is JsonArray -> v.firstNotNullOfOrNull { first(it, key) }
        else -> null
    }
}

/** Times written in a text ("1:23", "at 1:02:03"), to jump there. */
object TextTimes {
    class At(val range: IntRange, val seconds: Int)

    private val pattern = Regex("(?<![\\d:.])(?:(\\d{1,2}):)?(\\d{1,3}):([0-5]\\d)(?![\\d:])")

    /** The times in [text] that are within [length] seconds (any, when it is not known). */
    fun find(text: String, length: Int?): List<At> = pattern.findAll(text).mapNotNull { m ->
        val (h, min, s) = m.destructured
        val minutes = min.toInt()
        // With hours, the minutes go up to 59.
        if (h.isNotEmpty() && minutes > 59) return@mapNotNull null
        val at = (h.toIntOrNull() ?: 0) * 3600 + minutes * 60 + s.toInt()
        if (length == null || at < length) At(m.range, at) else null
    }.toList()
}
