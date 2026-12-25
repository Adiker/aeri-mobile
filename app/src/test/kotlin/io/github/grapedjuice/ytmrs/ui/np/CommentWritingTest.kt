package io.github.grapedjuice.ytmrs.ui.np

import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.ApiError
import io.github.grapedjuice.ytmrs.innertube.Comment
import io.github.grapedjuice.ytmrs.innertube.InnerTube
import io.github.grapedjuice.ytmrs.innertube.PostAnswer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class CommentWritingTest {
    private fun comment(id: String, liked: Boolean = false, replyParams: String? = "P-$id") = Comment(
        id, author = "@$id", avatar = null, published = "", text = "", likes = "3", replies = "",
        liked = liked, likesLiked = "4", like = "like-$id", unlike = "unlike-$id", replyParams = replyParams,
    )

    /** A YouTube that answers when it is told to. */
    private class Tube(scope: CoroutineScope) {
        val sent = ArrayList<Triple<String, String, Boolean>>()
        val told = ArrayList<DraftNote>()
        var answer = CompletableDeferred<PostAnswer>()
        val draft = CommentDraft(scope, { params, text, reply -> sent += Triple(params, text, reply); answer.await() }) { told += it }
    }

    private suspend fun settle() = repeat(5) { yield() }

    @Test
    fun aCommentIsSentOnceAndLeavesTheFieldOnceItIsThere() = runBlocking {
        val t = Tube(this)
        val d = t.draft
        val made = ArrayList<Pair<ReplyTo?, Comment?>>()
        d.watcher = { to, c -> made += to to c }
        assertFalse(d.ready)
        d.write("  \n ")
        assertFalse(d.ready)
        d.write(" hello ")
        // A double tap.
        d.send("CREATE")
        d.send("CREATE")
        settle()
        d.send("CREATE")
        assertEquals(listOf(Triple("CREATE", "hello", false)), t.sent)
        assertTrue(d.sending && !d.ready)
        // What is on its way can't be changed.
        d.write("other")
        assertEquals(" hello ", d.shown)
        t.answer.complete(PostAnswer.Done(comment("n")))
        settle()
        assertEquals("", d.shown)
        assertFalse(d.sending)
        assertEquals(listOf(null to comment("n")), made)
        assertNull(d.note)
        assertTrue(t.told.isEmpty())
    }

    @Test
    fun aFailedOneStaysInTheFieldAndIsNotSentAgainByItself() = runBlocking {
        for ((failure, words) in listOf(
            UnknownHostException() to R.string.comments_post_failed,
            ApiError(403, "") to R.string.comments_post_failed,
            ApiError(500, "") to R.string.comments_unsure,
            SocketTimeoutException() to R.string.comments_unsure,
        )) {
            val t = Tube(this)
            t.draft.watcher = { _, _ -> }
            t.draft.write("hello")
            t.draft.send("CREATE")
            t.answer.completeExceptionally(failure)
            settle()
            assertEquals(1, t.sent.size)
            assertEquals("hello", t.draft.shown)
            assertEquals(DraftNote(words, bad = true), t.draft.note)
            assertTrue(t.draft.ready)
            t.draft.write("hello!")
            assertNull(t.draft.note)
        }
    }

    @Test
    fun aRefusedOneStaysAndAHeldOneGoes() = runBlocking {
        val no = Tube(this)
        no.draft.watcher = { _, _ -> }
        no.draft.write("hello")
        no.draft.send("CREATE")
        no.answer.complete(PostAnswer.Refused("Keep it friendly"))
        settle()
        assertEquals("hello", no.draft.shown)
        assertEquals("Keep it friendly", no.draft.note?.words)
        val held = Tube(this)
        held.draft.watcher = { _, _ -> }
        held.draft.write("hello")
        held.draft.send("CREATE")
        held.answer.complete(PostAnswer.Held(null))
        settle()
        assertEquals("", held.draft.shown)
        assertEquals(DraftNote(R.string.comments_held), held.draft.note)
    }

    @Test
    fun withTheSheetClosedItSaysHowItWent() = runBlocking {
        val t = Tube(this)
        t.draft.write("hello")
        t.draft.send("CREATE")
        t.answer.complete(PostAnswer.Done(comment("n")))
        settle()
        assertEquals(listOf(DraftNote(R.string.comments_posted)), t.told)
        assertNull(t.draft.note)
        t.answer = CompletableDeferred()
        t.draft.write("again")
        t.draft.send("CREATE")
        t.answer.completeExceptionally(UnknownHostException())
        settle()
        assertEquals(DraftNote(R.string.comments_post_failed, bad = true), t.told.last())
        // Still in the field the next time, with the reason.
        assertEquals("again", t.draft.shown)
        assertEquals(t.told.last(), t.draft.note)
    }

    @Test
    fun whereNothingCanBeWrittenNothingIsSent() = runBlocking {
        val t = Tube(this)
        t.draft.write("hello")
        t.draft.send(null)
        settle()
        assertTrue(t.sent.isEmpty() && !t.draft.sending)
    }

    @Test
    fun aReplyToAReplyGoesToItsThreadByName() = runBlocking {
        val top = comment("a")
        val to = comment("b").replyIn(top)!!
        assertEquals(ReplyTo("b", "a", "@b", "P-b", "@b "), to)
        assertEquals(ReplyTo("a", "a", "@a", "P-a"), top.replyIn(top))
        assertEquals("P-a", comment("b", replyParams = null).replyIn(top)?.params)
        assertNull(comment("b", replyParams = null).replyIn(comment("a", replyParams = null)))

        val t = Tube(this)
        val d = t.draft
        d.write("a new one")
        d.answer(to)
        assertEquals("@b ", d.shown)
        // The name alone is no answer.
        assertFalse(d.ready)
        d.write("@b yes")
        // Another comment's answer, or none, doesn't lose it.
        d.answer(top.replyIn(top)!!)
        assertEquals("", d.shown)
        d.leaveReply()
        assertEquals("a new one", d.shown)
        d.answer(to)
        assertEquals("@b yes", d.shown)
        d.send("CREATE")
        d.leaveReply()
        assertEquals(to, d.replyTo)
        t.answer.complete(PostAnswer.Done(null))
        settle()
        assertEquals(listOf(Triple("P-b", "@b yes", true)), t.sent)
        assertNull(d.replyTo)
        assertEquals("a new one", d.shown)
        d.answer(to)
        assertEquals("@b ", d.shown)
    }

    @Test
    fun aSongsDraftIsKept() = runBlocking {
        val work = launch {
            val desk = CommentDesk(InnerTube(), this, MutableStateFlow(0)) {}
            desk.draft("one").write("hello")
            desk.draft("two")
            assertEquals("hello", desk.draft("one").shown)
            assertEquals("", desk.draft("two").shown)
        }
        settle()
        // It listens for another account as long as the app runs.
        work.cancel()
    }

    @Test
    fun aLikeShowsAtOnceAndGoesBackWhenItFails() = runBlocking {
        val sent = ArrayList<String>()
        var gate = CompletableDeferred<Unit>()
        var failures = 0
        val likes = CommentLikes(this, { sent += it; gate.await() }) { failures++ }
        val c = comment("a")
        assertEquals("3", likes.count(c))
        likes.toggle(c)
        assertTrue(likes.liked(c))
        assertEquals("4", likes.count(c))
        settle()
        gate.completeExceptionally(java.io.IOException())
        settle()
        assertFalse(likes.liked(c))
        assertEquals(1, failures)
        assertEquals(listOf("like-a"), sent)
        // It can be tried again.
        gate = CompletableDeferred(Unit)
        likes.toggle(c)
        settle()
        assertTrue(likes.liked(c))
        assertEquals(listOf("like-a", "like-a"), sent)
    }

    @Test
    fun quickTapsEndWhereTheLastOneSaid() = runBlocking {
        val sent = ArrayList<String>()
        val gate = CompletableDeferred<Unit>()
        val likes = CommentLikes(this, { sent += it; gate.await() }) {}
        val c = comment("a", liked = true)
        likes.toggle(c)
        settle()
        likes.toggle(c)
        likes.toggle(c)
        likes.toggle(c)
        assertEquals(listOf("unlike-a"), sent)
        gate.complete(Unit)
        settle()
        assertTrue(likes.liked(c))
        assertEquals(listOf("unlike-a", "like-a"), sent)
    }

    @Test
    fun aLikeTheAccountCantGiveDoesNothing() = runBlocking {
        val likes = CommentLikes(this, { error("nothing to send") }) {}
        val c = comment("a").copy(like = null)
        likes.toggle(c)
        settle()
        assertFalse(likes.can(c) || likes.liked(c))
    }

    @Test
    fun aCountGoesUpWhereItIsAWholeOne() {
        assertEquals("1", CommentsState.oneMore(""))
        assertEquals("12", CommentsState.oneMore("11"))
        assertEquals("999", CommentsState.oneMore("999"))
        assertEquals("1.2K", CommentsState.oneMore("1.2K"))
    }
}
