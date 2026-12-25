package io.github.grapedjuice.ytmrs.innertube

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Collections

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

    // ------------------------------------------------------------------ writing, signed in

    /** What the account can do with comment [id]. */
    private fun surface(id: String) =
        """{"entityKey":"f-$id","payload":{"engagementToolbarSurfaceEntityPayload":{
        "likeCommand":{"innertubeCommand":{"performCommentActionEndpoint":{"action":"LIKE-$id"}}},
        "unlikeCommand":{"innertubeCommand":{"performCommentActionEndpoint":{"action":"UNLIKE-$id"}}},
        "replyCommand":{"innertubeCommand":{"createCommentReplyDialogEndpoint":{"dialog":{"commentReplyDialogRenderer":{"replyButton":{"buttonRenderer":{"serviceEndpoint":{"createCommentReplyEndpoint":{"createReplyParams":"REPLY-$id"}}}}}}}}}}}}"""

    private fun ownModel(id: String) = """{"commentViewModel":{"commentId":"$id","commentKey":"k-$id","toolbarStateKey":"s-$id","toolbarSurfaceKey":"f-$id"}}"""

    /** A first page with comment "a" on it, as an account gets it. */
    private val ownPage = """{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[
        {"commentsHeaderRenderer":{"countText":{"runs":[{"text":"1 Comment"}]},
        "createRenderer":{"commentSimpleboxRenderer":{"submitButton":{"buttonRenderer":{"serviceEndpoint":{"createCommentEndpoint":{"createCommentParams":"CREATE"}}}}}}}},
        {"commentThreadRenderer":{"commentViewModel":${ownModel("a")}}}]}}],
        "frameworkUpdates":{"entityBatchUpdate":{"mutations":[
        {"entityKey":"k-a","payload":{"commentEntityPayload":{"author":{"displayName":"@a"},"properties":{"content":{"content":"hi"}},"toolbar":{"likeCountNotliked":"0","likeCountLiked":"1"}}}},
        {"entityKey":"s-a","payload":{"engagementToolbarStateEntityPayload":{"likeState":"TOOLBAR_LIKE_STATE_LIKED"}}},${surface("a")}]}}}"""

    private fun made(action: String, contents: String, id: String, more: String = "") =
        """{"actions":[{"runAttestationCommand":{}},{"$action":{"contents":$contents}}]$more,"frameworkUpdates":{"entityBatchUpdate":{"mutations":[${entity(id, "hello")},${surface(id)}]}}}"""

    @Test
    fun readsWhatTheAccountCanDo() {
        val p = CommentParse.page(json(ownPage))
        assertEquals("CREATE", p.create)
        val a = p.comments.single()
        assertTrue(a.liked)
        assertEquals("", a.likes)
        assertEquals("1", a.likesLiked)
        assertEquals("LIKE-a", a.like)
        assertEquals("UNLIKE-a", a.unlike)
        assertEquals("REPLY-a", a.replyParams)
    }

    @Test
    fun signedOutNothingCanBeDone() {
        val p = CommentParse.page(
            json(
                """{"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[
                {"commentsHeaderRenderer":{"countText":{"runs":[{"text":"1 Comment"}]},"createRenderer":{"commentSimpleboxRenderer":{"prepareAccountEndpoint":{"signInEndpoint":{}}}}}},
                {"commentThreadRenderer":{"commentViewModel":${ownModel("a")}}}]}}],
                "frameworkUpdates":{"entityBatchUpdate":{"mutations":[${entity("a", "hi")},
                {"entityKey":"f-a","payload":{"engagementToolbarSurfaceEntityPayload":{"likeCommand":{"innertubeCommand":{"signInEndpoint":{}}},"replyCommand":{"innertubeCommand":{"signInEndpoint":{}}}}}}]}}}""",
            ),
        )
        assertNull(p.create)
        val a = p.comments.single()
        assertTrue(a.like == null && a.unlike == null && a.replyParams == null && !a.liked)
    }

    @Test
    fun buildsTheThreeBodies() {
        assertEquals(json("""{"createCommentParams":"P","commentText":"a \"b\"\nc"}"""), CommentParse.commentBody("P", "a \"b\"\nc"))
        assertEquals(json("""{"createReplyParams":"P","commentText":"@a hi"}"""), CommentParse.replyBody("P", "@a hi"))
        assertEquals(json("""{"actions":["LIKE"]}"""), CommentParse.actionBody("LIKE"))
    }

    @Test
    fun readsAPostedCommentAndAReply() {
        val done = CommentParse.posted(json(made("createCommentAction", """{"commentThreadRenderer":{"commentViewModel":${ownModel("n")}}}""", "n", ""","actionResult":{"status":"STATUS_SUCCEEDED"}""")))
        val c = (done as PostAnswer.Done).comment!!
        assertEquals("n", c.id)
        assertEquals("hello", c.text)
        assertEquals("REPLY-n", c.replyParams)
        // A reply comes without a thread around it, and a status isn't always there.
        val reply = CommentParse.posted(json(made("createCommentReplyAction", ownModel("r"), "r")))
        assertEquals("r", (reply as PostAnswer.Done).comment?.id)
        // It is there, in a form that can't be read.
        assertEquals(PostAnswer.Done(null), CommentParse.posted(json("""{"actions":[{"createCommentAction":{"contents":{"commentThreadRenderer":{"comment":{}}}}}]}""")))
    }

    @Test
    fun aRefusedCommentIsNoSuccess() {
        val dialog = """{"openPopupAction":{"popup":{"confirmDialogRenderer":{"title":{"runs":[{"text":"Hold on"}]},"dialogMessages":[{"runs":[{"text":"Keep it "},{"text":"friendly"}]}]}}}}"""
        assertEquals(PostAnswer.Refused("Keep it friendly"), CommentParse.posted(json("""{"actions":[$dialog]}""")))
        assertEquals(PostAnswer.Refused("Keep it friendly"), CommentParse.posted(json("""{"actionResult":{"status":"STATUS_FAILED"},"actions":[$dialog]}""")))
        assertEquals(PostAnswer.Refused(null), CommentParse.posted(json("""{"actionResult":{"status":"STATUS_FAILED"}}""")))
        // An answer that says nothing isn't a yes.
        assertEquals(PostAnswer.Refused(null), CommentParse.posted(json("""{"responseContext":{}}""")))
    }

    @Test
    fun aCommentThatIsTakenButNotShownIsHeld() {
        val v = """{"actionResult":{"status":"STATUS_SUCCEEDED"},"actions":[{"openPopupAction":{"popup":{"notificationActionRenderer":{"responseText":{"simpleText":"Held for review"}}}}}]}"""
        assertEquals(PostAnswer.Held("Held for review"), CommentParse.posted(json(v)))
        assertEquals(PostAnswer.Held(null), CommentParse.posted(json("""{"actionResults":[{"status":"STATUS_SUCCEEDED"}]}""")))
    }

    @Test
    fun aLikeIsRefusedByStatusOrByAMessage() {
        assertFalse(CommentParse.refused(json("""{"actionResults":[{"status":"STATUS_SUCCEEDED"}]}""")))
        assertFalse(CommentParse.refused(json("""{"responseContext":{}}""")))
        assertTrue(CommentParse.refused(json("""{"actionResults":[{"status":"STATUS_FAILED"}]}""")))
        assertTrue(CommentParse.refused(json("""{"actions":[{"openPopupAction":{"popup":{"notificationActionRenderer":{}}}}]}""")))
    }

    private class FakeHttp(val answer: (Request) -> Pair<Int, String>) {
        val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf())
        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            val page = req.url.host == "music.youtube.com" && req.url.encodedPath == "/"
            if (!page) requests += req
            val (code, body) = if (page) 200 to START else answer(req)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("").body(body.toResponseBody("text/plain".toMediaType())).build()
        }.build()

        private companion object {
            const val START = "\"INNERTUBE_CONTEXT_GL\":\"US\",\"VISITOR_DATA\":\"VIS\",\"INNERTUBE_CLIENT_VERSION\":\"1.20260101.00.00\""
        }
    }

    private fun api(http: FakeHttp, signedIn: Boolean = true) = InnerTube(http.client).also { if (signedIn) it.account = Session("SAPISID=abc123", visitorData = "V") }

    private fun Request.own() = header("Authorization") != null

    private fun Request.text(): String = Buffer().also { body!!.writeTo(it) }.readUtf8()

    @Test
    fun readsAsTheAccountWhenThereIsOne() = runBlocking {
        val http = FakeHttp { 200 to ownPage }
        assertEquals("CREATE", api(http).commentsMore("T").create)
        assertTrue(http.requests.single().own())
        val out = FakeHttp { 200 to ownPage }
        api(out, signedIn = false).commentsMore("T")
        assertFalse(out.requests.single().own())
    }

    @Test
    fun whatTheAccountDoesNotGetIsReadSignedOut() = runBlocking {
        val refused = FakeHttp { if (it.own()) 404 to "" else 200 to ownPage }
        assertEquals("a", api(refused).commentsMore("T").comments.single().id)
        val empty = FakeHttp { 200 to if (it.own()) "{}" else ownPage }
        assertEquals("a", api(empty).commentsMore("T").comments.single().id)
        // No comments for the account on a video that has them.
        val tab = """{"contents":{"singleColumnMusicWatchNextResultsRenderer":{"tabbedRenderer":{"watchNextTabbedResultsRenderer":{"tabs":[
            {"tabRenderer":{"title":"Comments","content":{"sectionListRenderer":{"continuations":[{"reloadContinuationData":{"continuation":"TOKEN"}}]}}}}]}}}}}"""
        val off = FakeHttp { 200 to if (it.own()) "{}" else if (it.text().contains("TOKEN")) ownPage else tab }
        assertNotNull(api(off).comments("v"))
    }

    @Test
    fun aCommentIsSentOnceWhateverComesBack() {
        for (code in listOf(400, 403, 429, 500)) {
            val http = FakeHttp { code to "" }
            assertThrows(ApiError::class.java) { runBlocking { api(http).postComment("P", "hi") } }
            assertEquals(1, http.requests.size)
        }
        val late = FakeHttp { throw SocketTimeoutException() }
        assertThrows(IOException::class.java) { runBlocking { api(late).postReply("P", "hi") } }
        val sent = late.requests.single()
        assertEquals("/youtubei/v1/comment/create_comment_reply", sent.url.encodedPath)
        assertTrue(sent.body!!.isOneShot())
        val none = FakeHttp { 200 to "{}" }
        assertThrows(NotSignedIn::class.java) { runBlocking { api(none, signedIn = false).postComment("P", "hi") } }
        assertTrue(none.requests.isEmpty())
    }

    @Test
    fun aLikeGoesOutAsTheAccountAndSaysWhenItIsTurnedDown() {
        val http = FakeHttp { 200 to """{"actionResults":[{"status":"STATUS_SUCCEEDED"}]}""" }
        runBlocking { api(http).likeComment("LIKE-a") }
        val sent = http.requests.single()
        assertTrue(sent.own() && sent.text().contains(""""actions":["LIKE-a"]"""))
        assertEquals("/youtubei/v1/comment/perform_comment_action", sent.url.encodedPath)
        val no = FakeHttp { 200 to """{"actionResults":[{"status":"STATUS_FAILED"}]}""" }
        assertThrows(IOException::class.java) { runBlocking { api(no).likeComment("LIKE-a") } }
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
