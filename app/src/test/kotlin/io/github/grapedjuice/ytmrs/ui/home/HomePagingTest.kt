package io.github.grapedjuice.ytmrs.ui.home

import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.ui.Load
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class HomePagingTest {
    private fun shelf(title: String) = Shelf(title, kind = ShelfKind.Cards(listOf(Card(title, "", emptyList(), Target.Album(title), round = false))))
    private fun page(token: String?, vararg titles: String) = HomePage(emptyList(), titles.map(::shelf), token)

    /** Lets everything that can go on do so. */
    private suspend fun settle() = repeat(60) { yield() }

    /** A feed whose first page is [first] and whose other pages are by their token; [asked] is what it was asked for. */
    private inner class Feed(scope: CoroutineScope, first: HomePage, val pages: MutableMap<String, HomePage>) {
        val asked = ArrayList<String>()
        var fails: Exception? = null
        val paging = HomePaging(
            scope,
            first = { p -> asked += "first $p"; fails?.let { throw it }; first },
            next = { t -> asked += t; fails?.let { throw it }; pages.getValue(t) },
            message = { 7 },
        )
        val now: HomePage get() = (paging.page.value as Load.Ready).value
        val titles: List<String> get() = now.shelves.map { it.title }
    }

    @Test
    fun startsWithAFewScreensAndGoesOnWhenAsked() = runBlocking<Unit> {
        val f = Feed(this, page("1", "a", "b", "c"), mutableMapOf("1" to page("2", "d", "e", "f"), "2" to page("3", "g", "h", "i"), "3" to page("4", "j"), "4" to page(null, "k")))
        f.paging.load()
        settle()
        assertEquals(listOf("first null", "1", "2"), f.asked)
        assertEquals(9, f.titles.size)
        assertEquals(HomeMore.Idle, f.paging.more.value)
        f.paging.more()
        assertEquals(HomeMore.Idle, f.paging.more.value)
        settle()
        assertEquals("j", f.titles.last())
        f.paging.more()
        settle()
        assertEquals("k", f.titles.last())
        // The end: nothing more is asked for.
        assertNull(f.now.continuation)
        f.paging.more()
        settle()
        assertEquals(listOf("first null", "1", "2", "3", "4"), f.asked)
    }

    @Test
    fun aShelfThatIsThereIsNotPutThereTwice() = runBlocking<Unit> {
        val f = Feed(this, page("1", "a", "b", "c", "d", "e", "f", "g", "h"), mutableMapOf("1" to page("2", "a", "b"), "2" to page("3", "h", "i", "i")))
        f.paging.load()
        settle()
        f.paging.more()
        settle()
        // The page with nothing new is passed over in the same go.
        assertEquals(listOf("first null", "1", "2"), f.asked)
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g", "h", "i"), f.titles)
        assertEquals("3", f.now.continuation)
    }

    @Test
    fun pagesThatBringNothingEndTheFeed() = runBlocking<Unit> {
        val start = page("1", "a", "b", "c", "d", "e", "f", "g", "h")
        val f = Feed(this, start, mutableMapOf("1" to page("2"), "2" to page("3"), "3" to page("4", "a"), "4" to page("5", "z")))
        f.paging.load()
        settle()
        f.paging.more()
        settle()
        assertEquals(listOf("first null", "1", "2", "3"), f.asked)
        assertNull(f.now.continuation)
        // The same token again would never end.
        assertNull(start.followedBy(page("1", "y")).continuation)
        assertEquals("y", start.followedBy(page("1", "y")).shelves.last().title)
    }

    @Test
    fun aFailureKeepsTheFeedAndCanBeTriedAgain() = runBlocking<Unit> {
        val f = Feed(this, page("1", "a", "b", "c", "d", "e", "f", "g", "h"), mutableMapOf("1" to page(null, "i")))
        f.paging.load()
        settle()
        f.fails = IOException()
        f.paging.more()
        settle()
        assertEquals(HomeMore.Failed, f.paging.more.value)
        assertEquals(8, f.titles.size)
        f.fails = null
        f.paging.more()
        settle()
        assertEquals(HomeMore.Idle, f.paging.more.value)
        assertEquals("i", f.titles.last())
    }

    @Test
    fun aFeedThatDoesNotStartSaysWhy() = runBlocking<Unit> {
        val f = Feed(this, page(null, "a"), mutableMapOf())
        f.fails = IOException()
        f.paging.load()
        settle()
        assertEquals(Load.Failed(7), f.paging.page.value)
        f.fails = null
        f.paging.load()
        settle()
        assertEquals(listOf("a"), f.titles)
        // Home loaded again and failing keeps what is there; a mood does not show Home in its place.
        f.fails = IOException()
        f.paging.load()
        settle()
        assertEquals(listOf("a"), f.titles)
        f.paging.load("mood")
        settle()
        assertEquals(Load.Failed(7), f.paging.page.value)
    }

    @Test
    fun anotherFeedStopsTheOneThatWasLoading() = runBlocking<Unit> {
        val held = CompletableDeferred<HomePage>()
        val paging = HomePaging(this, first = { p -> if (p == null) held.await() else page(null, "mood") }, next = { error("not asked for") }, message = { 7 })
        paging.load()
        settle()
        assertEquals(Load.Loading, paging.page.value)
        paging.load("mood")
        settle()
        held.complete(page(null, "home"))
        settle()
        assertEquals(listOf("mood"), (paging.page.value as Load.Ready).value.shelves.map { it.title })
        paging.clear()
        assertTrue(paging.page.value is Load.Loading)
    }
}
