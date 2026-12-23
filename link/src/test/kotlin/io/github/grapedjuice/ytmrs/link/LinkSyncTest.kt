package io.github.grapedjuice.ytmrs.link

import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkSyncTest {
    private var clock = 1_000_000_000_000L

    /** Values by id, as text. [refuses]: a value it can't use. [keepsOwn]: its own stands on a first sync. */
    private inner class Values(
        override val name: String,
        override val deletions: Boolean,
        override val settles: Boolean,
        private val refuses: String? = null,
        private val keepsOwn: Boolean = false,
    ) : LinkKind {
        val map = LinkedHashMap<String, String>()
        override val changes = emptyFlow<Any?>()
        var took = 0

        /** Not to be had now. */
        var away: String? = null

        /** Taken in, and then not kept. */
        var full = false
        var saves = true
        var preparing: () -> Unit = {}
        private var was: Map<String, String>? = null

        override suspend fun prepare(items: List<SyncItem>) {
            preparing()
            was = map.toMap()
        }

        override suspend fun done(): Boolean {
            if (saves) return true
            map.clear()
            map += was!!
            return false
        }

        override suspend fun items() = map.toMap()
        override suspend fun data(id: String): JsonElement? = map[id]?.let(::JsonPrimitive)
        override suspend fun take(id: String, data: JsonElement?, first: Boolean): Taken {
            took++
            if (first && keepsOwn) return Taken.Own
            if (data == null) map -= id
            else {
                val v = (data as JsonPrimitive).contentOrNull!!
                if (v == refuses) return Taken.Unusable
                if (v == away) return Taken.Later
                if (!full) map[id] = v
            }
            return Taken.Yes
        }
    }

    /** One device: its ledger outlives its sessions. */
    private inner class Side(val kinds: List<Values>) {
        val ledger = LinkLedger()
        val names = kinds.map { it.name }.toSet()
        val sync = LinkSync(ledger, kinds, { clock }, {})
        val sent = ArrayDeque<JsonObject>()
        val peer = LinkSync.Peer(names) { sent += it }

        suspend fun look() = sync.look(names)
    }

    private fun side(vararg k: Values) = Side(k.toList())

    /** A session: both start, and messages go back and forth until neither has more to say. Counts them. */
    private fun talk(a: Side, b: Side, start: Boolean = true): Int = runBlocking {
        if (start) {
            a.sync.join(a.peer)
            b.sync.join(b.peer)
        }
        var n = 0
        while (a.sent.isNotEmpty() || b.sent.isNotEmpty()) {
            check(n++ < 100) { "they never stop" }
            a.sent.removeFirstOrNull()?.let { b.sync.hear(b.peer, LinkWire.read(it)!!) }
            b.sent.removeFirstOrNull()?.let { a.sync.hear(a.peer, LinkWire.read(it)!!) }
        }
        n
    }

    private fun hidden() = Values("hidden", deletions = true, settles = false)

    @Test
    fun theFirstSyncPutsBothSetsTogether() {
        val p = hidden().apply { map += mapOf("s:1" to "One", "s:2" to "Two") }
        val d = hidden().apply { map += mapOf("s:2" to "Two", "a:3" to "Three") }
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        assertEquals(setOf("s:1", "s:2", "a:3"), p.map.keys)
        assertEquals(p.map.toSortedMap(), d.map.toSortedMap())
        // Nothing more to say the next time but the lists themselves.
        val took = p.took + d.took
        assertEquals(1, talk(phone, desk))
        assertEquals(took, p.took + d.took)
    }

    @Test
    fun theLaterChangeWinsAndDeletionsCross() {
        val p = hidden().apply { map += mapOf("s:1" to "One", "s:2" to "Two") }
        val d = hidden()
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        clock += 1000
        d.map -= "s:1"
        runBlocking { desk.look() }
        clock += 1000
        p.map["s:4"] = "Four"
        runBlocking { phone.look() }
        talk(phone, desk, start = false)
        assertEquals(setOf("s:2", "s:4"), p.map.keys)
        assertEquals(setOf("s:2", "s:4"), d.map.keys)
        // Deleted on one side, then hidden again on the other: the later one stands.
        clock += 1000
        p.map -= "s:2"
        runBlocking { phone.look() }
        clock += 1000
        d.map["s:2"] = "Two again"
        runBlocking { desk.look() }
        talk(phone, desk, start = false)
        assertEquals("Two again", p.map["s:2"])
        assertEquals("Two again", d.map["s:2"])
    }

    @Test
    fun aFirstClashIsSettledByThePhoneOnce() {
        val p = Values("sound", deletions = false, settles = true).apply { map += mapOf("eq" to "1", "normalize" to "1") }
        // The desktop never asks about what is from before on both sides.
        val d = Values("sound", deletions = false, settles = false).apply { map += mapOf("eq" to "0", "normalize" to "1") }
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        assertEquals("0", p.map["eq"], "the desktop's stands")
        assertEquals(p.map, d.map)
        clock += 1000
        assertEquals(1, talk(phone, desk), "settled for good")
        // From then on the later one, whichever side.
        p.map["eq"] = "1"
        talk(phone, desk)
        assertEquals("1", d.map["eq"])
    }

    @Test
    fun aKindMayKeepThePhonesOwnAndTellTheDesktop() {
        val p = Values("themes", deletions = false, settles = true, keepsOwn = true).apply { map["ink"] = "v3" }
        val d = Values("themes", deletions = false, settles = false).apply { map["ink"] = "v2" }
        talk(side(p), side(d))
        assertEquals("v3", p.map["ink"])
        assertEquals("v3", d.map["ink"])
    }

    @Test
    fun aValueThePhoneCantUseStaysThere() {
        val p = Values("sound", deletions = false, settles = true, refuses = "loud").apply { map["normalize"] = "1" }
        val d = Values("sound", deletions = false, settles = false).apply { map["normalize"] = "1" }
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        clock += 1000
        d.map["normalize"] = "loud"
        talk(phone, desk)
        assertEquals("1", p.map["normalize"])
        assertEquals("loud", d.map["normalize"], "the phone's own is not sent back")
        val took = p.took
        clock += 1000
        talk(phone, desk)
        assertEquals(took, p.took, "nor is it asked for again")
        clock += 1000
        p.map["normalize"] = "quiet"
        talk(phone, desk)
        assertEquals("quiet", d.map["normalize"])
        // One the phone has none of: not taken, not told as deleted, and tried again once it changes.
        val pt = Values("themes", deletions = false, settles = true, refuses = "broken")
        val dt = Values("themes", deletions = false, settles = false).apply { map["x"] = "broken" }
        val (a, b) = side(pt) to side(dt)
        talk(a, b)
        clock += 1000
        talk(a, b)
        assertEquals(1, pt.took)
        assertEquals("broken", dt.map["x"])
        clock += 1000
        dt.map["x"] = "fine"
        talk(a, b)
        assertEquals("fine", pt.map["x"])
    }

    @Test
    fun whatCantBeHadNowIsAskedForAtTheNextConnection() {
        val p = hidden().apply { away = "Two" }
        val d = hidden().apply { map += mapOf("s:1" to "One", "s:2" to "Two") }
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        assertEquals(setOf("s:1"), p.map.keys)
        assertEquals(setOf("s:1", "s:2"), d.map.keys, "nor is it taken for deleted")
        p.away = null
        clock += 1000
        talk(phone, desk)
        assertEquals(setOf("s:1", "s:2"), p.map.keys)
    }

    @Test
    fun whatCouldNotBeSavedIsAskedForAgain() {
        val p = hidden().apply { saves = false }
        val d = hidden().apply { map["s:1"] = "One" }
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        assertTrue(p.map.isEmpty())
        p.saves = true
        clock += 1000
        talk(phone, desk)
        assertEquals("One", p.map["s:1"])
    }

    @Test
    fun oneThereWasNoRoomForIsNotToldAsDeleted() {
        val p = hidden().apply { full = true }
        val d = hidden().apply { map["s:1"] = "One" }
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        clock += 1000
        talk(phone, desk)
        assertTrue(p.map.isEmpty())
        assertEquals("One", d.map["s:1"])
        assertEquals(1, p.took)
    }

    @Test
    fun nothingIsTakenFromOneThatLeftMeanwhile() {
        val p = hidden()
        val d = hidden().apply { map["s:1"] = "One" }
        val (phone, desk) = side(p) to side(d)
        p.preparing = { phone.sync.leave(phone.peer) }
        talk(phone, desk)
        assertTrue(p.map.isEmpty())
        assertEquals(0, p.took)
        p.preparing = {}
        talk(phone, desk)
        assertEquals("One", p.map["s:1"])
    }

    @Test
    fun withoutDeletionsOneRemovedHereStaysThereAndDoesNotComeBack() {
        val p = Values("themes", deletions = false, settles = true).apply { map["ink"] = "v1" }
        val d = Values("themes", deletions = false, settles = false)
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        assertEquals("v1", d.map["ink"])
        clock += 1000
        p.map -= "ink"
        talk(phone, desk)
        assertTrue("ink" in d.map)
        assertFalse("ink" in p.map)
        // Not even long after, unless it changed there since.
        clock += 2 * LinkLedger.FORGET_MS
        talk(phone, desk)
        assertFalse("ink" in p.map)
        d.map["ink"] = "v2"
        talk(phone, desk)
        assertEquals("v2", p.map["ink"])
    }

    @Test
    fun aClockFarAheadCountsAsNow() {
        val l = LinkLedger()
        l.look("hidden", mapOf("s:1" to "One"), clock, true)
        l.look("hidden", mapOf("s:1" to "Uno"), clock, true)
        val future = clock + 365L * 24 * 60 * 60 * 1000
        assertEquals(emptyList(), l.wanted("hidden", mapOf("s:1" to future), clock, deletions = true, settle = false))
        assertEquals(listOf("s:1"), l.wanted("hidden", mapOf("s:1" to clock + 60_000), clock, deletions = true, settle = false))
        l.put("hidden", "s:9", "Nine", future, clock)
        assertEquals(clock, l.times("hidden", true)["s:9"])
    }

    @Test
    fun theLedgerIsKeptAndForgetsOldDeletions() {
        val l = LinkLedger()
        assertEquals(setOf("s:1", "s:2"), l.look("hidden", mapOf("s:1" to "One", "s:2" to "Two"), clock, true))
        assertEquals(mapOf("s:1" to 0L, "s:2" to 0L), l.times("hidden", true))
        assertEquals(emptySet(), l.look("hidden", mapOf("s:1" to "One", "s:2" to "Two"), clock, true))
        assertEquals(setOf("s:2"), l.look("hidden", mapOf("s:1" to "One"), clock, true))
        l.look("sources", mapOf("abc" to "x"), clock, true)
        assertEquals(setOf("hidden"), l.save(without = setOf("sources")).keys)
        val back = LinkLedger(JsonObject(mapOf("hidden" to l.save("hidden"))))
        assertEquals(mapOf("s:1" to 0L, "s:2" to -clock), back.times("hidden", true))
        // The kind was looked at before, so a new one is new.
        back.look("hidden", mapOf("s:1" to "One", "s:3" to "Three"), clock + 5, true)
        assertEquals(clock + 5, back.times("hidden", true)["s:3"])
        back.look("hidden", mapOf("s:1" to "One", "s:3" to "Three"), clock + LinkLedger.FORGET_MS + 1, true)
        assertFalse("s:2" in back.times("hidden", true))
        assertEquals(16, LinkLedger.hash("x").length)
    }

    @Test
    fun whatOneComputerBringsTheOthersHearOf() = runBlocking {
        val p = hidden()
        val d = hidden().apply { map["s:1"] = "One" }
        val (phone, desk) = side(p) to side(d)
        val other = ArrayDeque<JsonObject>()
        val alsoThere = LinkSync.Peer(setOf("hidden")) { other += it }
        phone.sync.join(alsoThere)
        val shares = ArrayDeque<JsonObject>()
        phone.sync.join(LinkSync.Peer(setOf("sound")) { shares += it })
        clock += 1000
        d.map["s:2"] = "Two"
        talk(phone, desk)
        val told = other.mapNotNull { LinkWire.read(it) as? LinkIn.Items }.flatMap { it.times.keys }
        assertEquals(setOf("s:1", "s:2"), told.toSet())
        assertTrue(shares.isEmpty())
        phone.sync.leave(alsoThere)
        other.clear()
        p.map -= "s:1"
        phone.look()
        assertTrue(other.isEmpty())
        assertEquals(1, phone.sent.size)
    }

    @Test
    fun whatIsNotSharedIsNotAnswered() = runBlocking {
        val p = side(hidden())
        p.sync.hear(p.peer, LinkIn.Items("sources", mapOf("a" to 5L)))
        p.sync.hear(p.peer, LinkIn.Get("sources", listOf("a")))
        p.sync.hear(p.peer, LinkIn.Put("sources", listOf(SyncItem("a", 5, JsonPrimitive("x")))))
        assertTrue(p.sent.isEmpty())
        assertEquals(0, p.kinds[0].took)
    }
}
