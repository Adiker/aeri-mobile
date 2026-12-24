package io.github.grapedjuice.ytmrs.innertube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentsTest {
    private fun json(s: String) = InnerTube.json.parseToJsonElement(s)

    private fun entity(id: String, text: String, extra: String = "", likes: String = "12", replies: String = "") =
        """{"entityKey":"k-$id","payload":{"commentEntityPayload":{"author":{"displayName":"@$id","avatarThumbnailUrl":"https://yt3.ggpht.com/$id"$extra},
        "properties":{"content":{"content":"$text"},"publishedTime":"2 weeks ago"},"toolbar":{"likeCountNotliked":"$likes","replyCount":"$replies"}}}}"""

    private fun model(id: String) = """{"commentViewModel":{"commentId":"$id","commentKey":"k-$id","toolbarStateKey":"s-$id"}}"""

    @Test
    fun findsTheCommentsTab() {
        fun watch(tab: String) = json(
            """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"title":"Up next","content":{"musicQueueRenderer":{}}}},{"tabRenderer":{"title":"Lyrics","endpoint":{"browseEndpoint":{"browseId":"MPLYx"}}}},$tab]}}}}}""",
        )
        val list = """"content":{"sectionListRenderer":{"continuations":[{"reloadContinuationData":{"continuation":"TOKEN"}}]}}"""
        assertEquals("TOKEN", CommentParse.firstToken(watch("""{"tabRenderer":{"title":"Comments",$list}}""")))
        assertEquals("TOKEN", CommentParse.firstToken(watch("""{"tabRenderer":{"title":"Kommentare",$list}}""")))
        // Turned off: the tab holds only a message.
        assertNull(CommentParse.firstToken(watch("""{"tabRenderer":{"title":"Comments","content":{"messageRenderer":{}}}}""")))
    }

    @Test
    fun readsAFirstPage() {
        val p = CommentParse.page(
            json(
                """{"onResponseReceivedEndpoints":[
                {"reloadContinuationItemsCommand":{"continuationItems":[{"commentsHeaderRenderer":{"countText":{"runs":[{"text":"1,204"},{"text":" Comments"}]},
                "sortMenu":{"sortFilterSubMenuRenderer":{"subMenuItems":[{"serviceEndpoint":{"continuationCommand":{"token":"TOP"}}},{"serviceEndpoint":{"continuationCommand":{"token":"NEW"}}}]}}}}]}},
                {"reloadContinuationItemsCommand":{"continuationItems":[
                {"commentThreadRenderer":{"commentViewModel":${model("a")},"replies":{"commentRepliesRenderer":{"subThreads":[{"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"R-A"}}}}]}}}},
                {"commentThreadRenderer":{"commentViewModel":${model("b")}}},
                {"commentThreadRenderer":{"commentViewModel":${model("gone")}}},
                {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"PAGE2"}}}}]}}],
                "frameworkUpdates":{"entityBatchUpdate":{"mutations":[${entity("a", "best part 1:23", replies = "3")},${entity("b", "ok", ",\"isCreator\":true", likes = "0")},
                {"entityKey":"s-a","payload":{"engagementToolbarStateEntityPayload":{"heartState":"TOOLBAR_HEART_STATE_HEARTED"}}}]}}}""",
            ),
        )
        assertEquals("1,204 Comments", p.count)
        assertEquals("TOP", p.top)
        assertEquals("NEW", p.newest)
        assertEquals("PAGE2", p.next)
        // One whose text did not come along is left out.
        assertEquals(listOf("a", "b"), p.comments.map { it.id })
        val a = p.comments[0]
        assertEquals("@a", a.author)
        assertEquals("best part 1:23", a.text)
        assertEquals("12", a.likes)
        assertEquals("3", a.replies)
        assertEquals("R-A", a.repliesToken)
        assertTrue(a.hearted && !a.creator)
        val b = p.comments[1]
        assertEquals("", b.likes)
        assertTrue(b.creator && !b.hearted && b.repliesToken == null)
    }

    @Test
    fun readsRepliesAndTheirReplies() {
        val p = CommentParse.page(
            json(
                """{"onResponseReceivedEndpoints":[{"appendContinuationItemsAction":{"continuationItems":[
                ${model("a")},{"commentThreadRenderer":{"commentViewModel":${model("b")},"replies":{"commentRepliesRenderer":{"subThreads":[{"commentThreadRenderer":{"commentViewModel":${model("c")}}}]}}}},
                {"continuationItemRenderer":{"button":{"buttonRenderer":{"command":{"continuationCommand":{"token":"MORE"}}}}}}]}}],
                "frameworkUpdates":{"entityBatchUpdate":{"mutations":[${entity("a", "one")},${entity("b", "two")},${entity("c", "three")}]}}}""",
            ),
            replies = true,
        )
        assertEquals(listOf("one", "two", "three"), p.comments.map { it.text })
        assertEquals("MORE", p.next)
        assertNull(p.count)
    }

    @Test
    fun findsTimesInAText() {
        fun at(text: String, length: Int? = null) = TextTimes.find(text, length).map { it.seconds }
        assertEquals(listOf(83), at("best part 1:23"))
        assertEquals(listOf(83, 225), at("1:23 and (3:45)!"))
        assertEquals(listOf(3723), at("mix goes off at 1:02:03."))
        assertEquals(listOf(4500), at("75:00"))
        // Past the end of the song, or no time at all.
        assertEquals(emptyList<Int>(), at("9:59", 200))
        assertEquals(emptyList<Int>(), at("a 16:9 screen, 1:234, 10:75, 1.2:30, 1:99:10"))
        val m = TextTimes.find("at 1:23 yes", null).single()
        assertEquals("1:23", "at 1:23 yes".substring(m.range))
    }
}
