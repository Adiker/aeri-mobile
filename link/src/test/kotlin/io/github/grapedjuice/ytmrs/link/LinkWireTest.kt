package io.github.grapedjuice.ytmrs.link

import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkWireTest {
    private fun id(i: Int) = "song%07d".format(i)
    private fun song(i: Int, title: String = "Song $i") = Track(id = id(i), title = title, artists = listOf(Link("Someone", "UC1")), duration = 200)
    private fun read(text: String) = LinkWire.read(Json.parseToJsonElement(text) as JsonObject)
    private val rick = """{"id":"dQw4w9WgXcQ","title":"Never","artists":[{"name":"Rick","id":null}],"album":null,"duration":213,"thumbs":[],"track_nr":null,"plays":null,"stands_for":null}"""

    @Test
    fun readsTheComputersState() {
        val s = assertIs<LinkIn.State>(
            read(
                """{"t":"state","track":$rick,"index":3,"count":41,"playing":true,"loading":false,"pos":61250,"dur":214000,
                "liked":true,"disliked":false,"repeat":"all","shuffle":true,"volume":0.85,"jam":null,"queue":17,"cmd":4}""",
            ),
        ).state
        assertEquals("dQw4w9WgXcQ", s.track?.id)
        assertEquals(LinkState(s.track, 3, 41, true, false, 61250, 214000, true, false, LinkRepeat.All, true, 0.85f, false, 17, 4), s)
        val quiet = assertIs<LinkIn.State>(read("""{"t":"state","track":null,"playing":false,"jam":"guest","volume":7,"repeat":"backwards","pos":-5}""")).state
        assertEquals(LinkState(jam = true), quiet)
        assertNull(read("""{"t":"state","track":null}"""))
        assertEquals(LinkIn.Come, read("""{"t":"come"}"""))
        for ((said, speed) in listOf("1.5" to 1.5f, "0.5" to 0.5f, "0" to 1f, "-2" to 1f, "1e9" to 1f, "null" to 1f, "\"fast\"" to 1f)) {
            assertEquals(speed, assertIs<LinkIn.State>(read("""{"t":"state","playing":true,"speed":$said}""")).state.speed, said)
        }
    }

    @Test
    fun queueItemsKeepTheirPlaces() {
        val q = assertIs<LinkIn.Queue>(read("""{"t":"queue","queue":17,"first":40,"items":[$rick,{"id":"nope"},$rick]}"""))
        assertEquals(listOf(40, 42), q.items.map { it.first })
        assertNull(read("""{"t":"queue","queue":17,"first":-1,"items":[]}"""))
    }

    @Test
    fun aQueueHandedBackKeepsItsSong() {
        val g = assertIs<LinkIn.Give>(read("""{"t":"give","re":8,"items":[{"id":"bad"},$rick,$rick],"index":1,"pos":10,"playing":true,"order":["dQw4w9WgXcQ",3],"title":"Mix"}"""))
        assertEquals(8, g.re)
        assertEquals(2, g.queue.items.size)
        assertEquals(0, g.queue.index)
        assertEquals(listOf("dQw4w9WgXcQ"), g.queue.order)
        assertEquals("Mix", g.queue.title)
        fun title(said: String) = assertIs<LinkIn.Give>(read("""{"t":"give","re":8,"items":[$rick],"index":0,"title":"$said"}""")).queue.title
        assertEquals("My mix", title("\u202eMy\u2066 mix"))
        assertNull(title("\u200f "))
        assertNull(read("""{"t":"give","re":8,"items":[{"id":"bad"},$rick],"index":0}"""), "the song to play can't be read")
        assertNull(read("""{"t":"give","items":[$rick],"index":0}"""), "only as an answer")
    }

    @Test
    fun commandsAreWrittenAsAgreed() {
        fun text(c: LinkCmd) = LinkWire.cmd(4, c).toString()
        assertEquals("""{"t":"cmd","n":4,"k":"pause"}""", text(LinkCmd.Pause))
        assertEquals("""{"t":"cmd","n":4,"k":"seek","pos":0}""", text(LinkCmd.Seek(-3)))
        assertEquals("""{"t":"cmd","n":4,"k":"volume","value":0.35}""", text(LinkCmd.Volume(0.35f)))
        assertEquals("""{"t":"cmd","n":4,"k":"like","value":true}""", text(LinkCmd.Like(true)))
        assertEquals("""{"t":"cmd","n":4,"k":"repeat","value":"one"}""", text(LinkCmd.Repeat(LinkRepeat.One)))
        assertEquals("""{"t":"cmd","n":4,"k":"move","from":7,"to":4,"id":"dQw4w9WgXcQ"}""", text(LinkCmd.Move(7, 4, "dQw4w9WgXcQ")))
        assertTrue(text(LinkCmd.Add(song(1), true)).endsWith(""","next":true}"""))
    }

    @Test
    fun aLongQueueIsCutAroundItsSong() {
        val items = List(2000) { song(it) }
        val w = assertNotNull(LinkWire.window(LinkQueue(items, 1000, 5, true, order = items.map { it.id }.reversed())))
        assertEquals(551, w.items.size)
        assertEquals(id(1000), w.items[w.index].id)
        assertEquals(50, w.index)
        assertEquals(w.items.map { it.id }.reversed(), w.order)
        val start = assertNotNull(LinkWire.window(LinkQueue(items, 3, 5, true)))
        assertEquals(504, start.items.size)
        assertEquals(3, start.index)
    }

    @Test
    fun songsNotOnYouTubeStayHere() {
        val mine = Track(id = "content://media/1", title = "A file")
        val w = assertNotNull(LinkWire.window(LinkQueue(listOf(mine, song(1), mine, song(2)), 1, 0, true)))
        assertEquals(listOf(id(1), id(2)), w.items.map { it.id })
        assertEquals(0, w.index)
        assertNull(LinkWire.give(1, LinkQueue(listOf(mine), 0, 0, true)))
        assertNull(LinkWire.give(1, LinkQueue(emptyList(), 0, 0, true)))
    }

    @Test
    fun aSongQueuedTwiceIsInTheOrderTwice() {
        val w = assertNotNull(LinkWire.window(LinkQueue(listOf(song(1), song(2), song(1)), 0, 0, true, order = listOf(id(1), id(1), id(1), id(2), id(9)))))
        assertEquals(listOf(id(1), id(1), id(2)), w.order)
    }

    @Test
    fun aGiveNeverGoesOverTheLimit() {
        val items = List(551) { song(it, "é".repeat(3000)) }
        val g = assertNotNull(LinkWire.give(7, LinkQueue(items, 20, 0, true)))
        assertTrue(g.toString().toByteArray().size <= LinkWire.MAX)
        assertEquals(20, g.number("index"))
        assertTrue((g["items"] as JsonArray).size > 21)
    }

    @Test
    fun putsAreSplit() {
        val big = JsonPrimitive("x".repeat(400_000))
        val parts = LinkWire.put("themes", List(5) { SyncItem("t$it", 5, big) } + SyncItem("huge", 5, JsonPrimitive("x".repeat(LinkWire.MAX))) + SyncItem("gone", 9, null))
        assertTrue(parts.all { it.toString().length <= LinkWire.MAX })
        val back = parts.flatMap { assertIs<LinkIn.Put>(LinkWire.read(it)).items }
        assertEquals(listOf("t0", "t1", "t2", "t3", "t4", "gone"), back.map { it.id })
        assertNull(back.last().data)
        assertEquals(3, LinkWire.list("hidden", List(12_000) { "s$it" to 5L }.toMap()).size)
        assertEquals(1, LinkWire.list("hidden", emptyMap()).size, "an empty list is still said")
    }

    @Test
    fun namesAreOneShortLine() {
        assertEquals("My PC", LinkWire.name(" My\n PC ", "Computer"))
        assertEquals("Computer", LinkWire.name("\u0000 ", "Computer"))
        // Anybody on the network can announce one: it must not turn the row it stands in.
        assertEquals("My PC", LinkWire.name("\u202eMy \u2066PC\u2069\u200f", "Computer"))
        assertEquals("Computer", LinkWire.name("\u202e\u200f", "Computer"))
        val rightToLeft = "\u05d4\u05de\u05d7\u05e9\u05d1 \u05e9\u05dc\u05d9"
        assertEquals(rightToLeft, LinkWire.name("\u200f$rightToLeft", "Computer"))
        assertEquals(40, LinkWire.name("x".repeat(500), "Computer").length)
    }

    @Test
    fun addressesAreNumbersOnly() {
        assertEquals(LinkAddress("192.168.1.20"), LinkAddress.parse(" 192.168.1.20 "))
        assertEquals(LinkAddress("192.168.1.20", 4000), LinkAddress.parse("192.168.1.20:4000"))
        assertEquals("192.168.1.20:4000", LinkAddress("192.168.1.20", 4000).toString())
        assertEquals("192.168.1.20", LinkAddress("192.168.1.20").toString())
        for (bad in listOf("", "192.168.1", "192.168.1.300", "192.168.1.20:", "192.168.1.20:0", "192.168.1.20:99999", "example.com", "http://192.168.1.20", "fd12::1", "1.2.3.4:5:6")) {
            assertNull(LinkAddress.parse(bad), bad)
        }
    }
}
