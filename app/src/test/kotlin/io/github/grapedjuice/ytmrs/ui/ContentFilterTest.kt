package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.SearchResults
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.Hidden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFilterTest {
    private val hiddenLink = Link("Artist", "UC1")
    private val theirs = Track("a", "Theirs", listOf(hiddenLink))
    private val other = Track("b", "Other", listOf(Link("Guest", "UC2")))
    private val explicit = Track("c", "Explicit", listOf(Link("Guest", "UC2")), explicit = true)
    private val hidden = Hidden.NONE.withArtist(listOf("UC1"), "Artist", true)

    private fun card(t: Target, links: List<Link> = emptyList()) = Card("x", "", emptyList(), t, round = false, links = links)

    @Test
    fun nothingHiddenGivesTheListsBackAsTheyAre() {
        val list = listOf(theirs, explicit)
        assertSame(list, ContentFilter().tracks(list))
        // A song hidden itself stays in its lists, dimmed.
        val one = ContentFilter(hidden = Hidden.NONE.withSong(theirs, true))
        assertSame(list, one.tracks(list))
        assertTrue(one.dims(theirs) && !one.dims(explicit))
    }

    @Test
    fun leavesOutExplicitSongsAndAHiddenArtists() {
        val f = ContentFilter(explicit = true, hidden = hidden)
        assertEquals(listOf(other), f.tracks(listOf(theirs, other, explicit)))
        assertEquals(listOf(other), f.items(listOf(theirs, other)))
        val r = f.search(SearchResults("q", listOf(theirs, other), listOf(card(Target.Album("MPRE1"), listOf(hiddenLink))), listOf(card(Target.Artist("UC1"))), emptyList(), listOf(theirs)))
        assertEquals(listOf(other), r.songs)
        assertTrue(r.videos.isEmpty())
        // Searched for by name, their page can still be reached.
        assertEquals(1, r.artists.size)
        assertEquals(1, r.albums.size)
    }

    @Test
    fun homeOffersNothingOfAHiddenArtist() {
        val f = ContentFilter(hidden = hidden)
        val cards = listOf(card(Target.Song(theirs)), card(Target.Artist("UC1")), card(Target.Album("MPRE1"), listOf(hiddenLink)), card(Target.Album("MPRE2"), listOf(Link("Guest", "UC2"))))
        val page = HomePage(
            emptyList(),
            listOf(
                Shelf("Cards", kind = ShelfKind.Cards(cards)),
                Shelf("Songs", kind = ShelfKind.Songs(listOf(theirs), 4)),
                Shelf("Theirs", kind = ShelfKind.Cards(cards.take(3))),
            ),
            null,
        )
        // The shelves left empty go.
        assertEquals(listOf(Shelf("Cards", kind = ShelfKind.Cards(cards.drop(3)))), f.home(page).shelves)
    }

    @Test
    fun aHiddenArtistsOwnListShowsTheirSongs() {
        val f = ContentFilter(hidden = hidden.withSong(other, true))
        val own = f.forPageOf(listOf(hiddenLink), listOf(theirs, other))
        assertEquals(listOf(theirs, other), own.tracks(listOf(theirs, other)))
        assertFalse(own.dims(theirs))
        assertTrue(own.dims(other))
        assertSame(f, f.forPageOf(emptyList(), listOf(theirs, other)))
    }

    @Test
    fun saysWhenEverySongIsExplicit() {
        val f = ContentFilter(explicit = true)
        assertEquals(1, f.allExplicit(listOf(explicit)))
        assertEquals(0, f.allExplicit(listOf(explicit, other)))
        assertEquals(0, ContentFilter().allExplicit(listOf(explicit)))
    }
}
