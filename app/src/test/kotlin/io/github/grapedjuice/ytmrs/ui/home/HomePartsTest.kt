package io.github.grapedjuice.ytmrs.ui.home

import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.innertube.ItemKind
import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomePartsTest {
    private val art = listOf(Thumb("https://lh3.googleusercontent.com/a=w226-h226", 226, 226))
    private fun song(id: String) = Track(id, "Song $id", thumbs = art)
    private fun album(id: String) = Card("Album $id", "", art, Target.Album(id), round = false, kind = ItemKind.Album)
    private fun shelf(title: String, vararg ids: String) = Shelf(title, kind = ShelfKind.Cards(ids.map(::album)))

    private val quick = Shelf("Quick picks", kind = ShelfKind.Songs((1..12).map { song("s$it") }, 4))
    private val again = shelf("Listen again", "a1", "a2", "a3")
    private val fresh = shelf("New releases", "n1")
    private val live = shelf("Live", "l1")
    private val covers = shelf("Covers", "c1")
    private val layout = HomeLayout(HomePage(emptyList(), listOf(quick, again, fresh, live, covers), null))
    private val own = Own(forgotten = (1..4).map { song("f$it") }, artists = (1..4).map { album("o$it") }, ready = true)
    private val word = { id: Int -> if (id == R.string.speed_dial) "Speed dial" else "word" }

    private fun parts(layout: HomeLayout? = this.layout, main: Boolean = true, setup: HomeSetup = HomeSetup(), own: Own = this.own, loaded: Boolean = false) =
        HomeParts.of(layout, main, setup, own, emptyList(), loaded, word)

    @Test
    fun theAppsOwnRowsStandAmongTheFeeds() {
        assertEquals(
            listOf(HomeParts.HERO, HomeParts.DIAL, "Listen again", HomeParts.FORGOTTEN, "New releases", "Live", HomeParts.ARTISTS, "Covers"),
            parts().map { it.name },
        )
        // Too few to make a row of.
        assertTrue(parts(own = Own(forgotten = own.forgotten.take(3))).none { it.kind == PartKind.Forgotten })
    }

    @Test
    fun withoutAFeedThereAreThePinsAndTheOwnRows() {
        assertEquals(listOf(HomeParts.DIAL, HomeParts.FORGOTTEN, HomeParts.ARTISTS), parts(layout = null, setup = HomeSetup(pins = listOf(album("p")))).map { it.name })
        assertEquals(emptyList<HomePart>(), parts(layout = null, own = Own(), loaded = true))
    }

    @Test
    fun hidingTheSpeedDialLeavesAMoodsSongs() {
        val setup = HomeSetup(hidden = listOf(HomeParts.DIAL to "Speed dial"))
        assertTrue(HomeParts.shown(parts(), setup).none { it.kind == PartKind.Dial })
        assertTrue(HomeParts.shown(parts(main = false), setup).any { it.kind == PartKind.Dial })
    }

    @Test
    fun aHiddenTitleHidesEveryShelfOfThatName() {
        val twice = HomeLayout(HomePage(emptyList(), listOf(quick, again, fresh, live, fresh), null))
        val all = parts(twice, own = Own())
        assertEquals(all.size, all.map { it.key }.distinct().size)
        val setup = HomeSetup(hidden = listOf("New releases" to "New releases"))
        assertEquals(listOf(HomeParts.HERO, HomeParts.DIAL, "Listen again", "Live"), HomeParts.shown(all, setup).map { it.name })
    }

    @Test
    fun whatWasMovedStandsInItsOrderAndTheRestStays() {
        assertEquals(listOf("a", "b", "c"), HomeParts.arrange(listOf("a", "b", "c"), emptyList()))
        assertEquals(listOf("c", "new", "a", "b"), HomeParts.arrange(listOf("a", "new", "b", "c"), listOf("c", "gone", "a", "b")))
        // An order that names one twice.
        assertEquals(listOf("b", "a"), HomeParts.arrange(listOf("a", "b"), listOf("b", "b", "a")))
    }

    @Test
    fun movingGoesPastWhatIsShown() {
        val keys = listOf("a", "hidden", "b", "c")
        val shown = listOf("a", "b", "c")
        // Up past "a", not only past the hidden one.
        val up = HomeParts.move(keys, shown, emptyList(), "b", -1)
        assertEquals(listOf("b", "a", "hidden", "c"), up)
        assertEquals(listOf("a", "hidden", "c", "b"), HomeParts.move(keys, shown, emptyList(), "b", 1))
        // The ends stay where they are.
        assertEquals(up, HomeParts.move(keys, shown, up, "a", -1))
        assertEquals(up, HomeParts.move(keys, shown, up, "c", 1))
    }

    @Test
    fun aSectionNotThereTodayKeepsItsPlace() {
        val order = listOf("a", "away", "b")
        assertEquals(listOf("b", "a", "away"), HomeParts.move(listOf("a", "b"), listOf("a", "b"), order, "b", -1))
        assertEquals(listOf("away", "b", "a"), HomeParts.move(listOf("a", "b"), listOf("a", "b"), listOf("away", "a", "b"), "a", 1))
    }

    @Test
    fun pinsComeFirstOnTheDialAndOnce() {
        val pins = listOf(album("p1"), song("s2").asCard())
        val tiles = DialPins.tiles(pins, layout.dial)
        assertEquals(8, tiles.size)
        assertEquals(pins, tiles.take(2))
        assertEquals(1, tiles.count { it.target == Target.Song(song("s2")) })
        assertEquals(listOf(pins[1]), DialPins.toggle(pins, album("p1").copy(title = "Renamed")))
        assertEquals(pins + album("p3"), DialPins.toggle(pins, album("p3")))
        val full = (1..DialPins.MAX).map { album("p$it") }
        assertNull(DialPins.toggle(full, album("one more")))
        assertEquals(DialPins.MAX - 1, DialPins.toggle(full, album("p1"))?.size)
    }

    @Test
    fun theSetupIsReadAsItWasWritten() {
        val pins = listOf(
            song("s1").copy(artists = listOf(Link("Someone", "UC1"))).asCard(),
            album("MPRE1").copy(detail = "Someone"),
            Card("Mix", "", art, Target.Playlist("PL1"), round = false, kind = ItemKind.Playlist),
            Card("Someone", "", art, Target.Artist("UC1"), round = true, kind = ItemKind.Artist),
        )
        // The line under a card is kept once.
        assertEquals(pins.map { it.copy(subtitle = it.detail) }, HomeJson.readPins(HomeJson.writePins(pins)))
        val hidden = listOf("New releases" to "New releases", HomeParts.DIAL to "Speed dial")
        assertEquals(hidden, HomeJson.readHidden(HomeJson.writeHidden(hidden)))
        assertEquals(listOf("a", "b\n2"), HomeJson.readOrder(HomeJson.writeOrder(listOf("a", "b\n2"))))
        for (broken in listOf(null, "", "{", "{}", "[1,{}]")) {
            assertEquals(emptyList<Card>(), HomeJson.readPins(broken))
            assertEquals(emptyList<Pair<String, String>>(), HomeJson.readHidden(broken))
        }
    }
}
