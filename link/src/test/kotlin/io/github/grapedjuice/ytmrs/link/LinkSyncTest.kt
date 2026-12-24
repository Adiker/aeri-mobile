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

        /** What is on the disk, with the number beside it, and whether there is room on it. */
        var disk: Map<String, String> = emptyMap()
        var number = 0L
        var room = true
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

        override suspend fun keep(stamp: Long): Boolean {
            if (!room) return false
            disk = map.toMap()
            number = stamp
            return true
        }

        override suspend fun holds(stamp: Long) = number >= stamp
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

    /** One device: its ledger outlives its sessions. Its own clock is [ahead] of the right time. */
    private inner class Side(val kinds: List<Values>, var ahead: Long = 0, val ledger: LinkLedger = LinkLedger()) {
        val names = kinds.map { it.name }.toSet()

        /** The ledger as it was saved last. */
        var saved = JsonObject(emptyMap())
        val sync = LinkSync(ledger, kinds, { clock + ahead }) {
            saved = ledger.save(without = emptySet())
            // Nothing is said to be here that isn't on the disk.
            for (k in kinds) for ((id, at) in ledger.times(k.name, deletions = false)) {
                assertTrue(id in k.disk, "$id is in the ledger as of $at, and not on the disk")
            }
        }
        val sent = ArrayDeque<JsonObject>()
        val peer = LinkSync.Peer(names) { sent += it }

        suspend fun look() = sync.look(names)
    }

    private fun side(vararg k: Values) = Side(k.toList())

    /** [side] after the app was gone at once and is started again: with what was on the disk. */
    private fun again(side: Side): Side {
        for (k in side.kinds) {
            k.map.clear()
            k.map += k.disk
        }
        return Side(side.kinds, side.ahead, LinkLedger(side.saved))
    }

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
    fun theLedgerIsSavedAfterWhatItSaysIsHere() {
        val p = hidden()
        val d = hidden().apply { map["s:1"] = "One" }
        val (phone, desk) = side(p) to side(d)
        p.room = false
        talk(phone, desk)
        assertEquals("One", p.map["s:1"])
        assertTrue(phone.saved.isEmpty())
        // Gone and started again, it has neither the song nor a word of it, and takes it once more.
        var restarted = again(phone)
        assertTrue(p.map.isEmpty())
        clock += 1000
        talk(restarted, desk)
        assertEquals("One", d.map["s:1"])
        assertEquals("One", p.map["s:1"])
        // With room again, whatever changes next saves both.
        p.room = true
        p.map["s:2"] = "Two"
        runBlocking { restarted.look() }
        restarted = again(restarted)
        assertEquals(setOf("s:1", "s:2"), p.map.keys)
        clock += 1000
        talk(restarted, desk)
        assertEquals(setOf("s:1", "s:2"), d.map.keys)
    }

    @Test
    fun settingsOlderThanTheLedgerDeleteAndChangeNothing() {
        fun sound(eq: String) = Values("sound", deletions = false, settles = true).apply { map["eq"] = eq }
        val (p, d) = hidden().apply { map["s:mine"] = "Mine" } to hidden().apply { map["s:1"] = "One" }
        val (pSound, dSound) = sound("0") to sound("0")
        val (phone, desk) = side(p, pSound) to side(d, dSound)
        talk(phone, desk)
        clock += 1000
        d.map["s:2"] = "Two"
        dSound.map["eq"] = "1"
        runBlocking { desk.look() }
        talk(phone, desk, start = false)
        assertEquals("1", pSound.map["eq"])
        // The phone's settings are gone, or an old copy of them is back. The ledger is not.
        p.disk = emptyMap()
        p.number = 0
        pSound.disk = mapOf("eq" to "0")
        pSound.number = 1
        val restarted = again(phone)
        clock += 1000
        talk(restarted, desk)
        assertEquals(setOf("s:mine", "s:1", "s:2"), d.map.keys)
        assertEquals(d.map.keys, p.map.keys)
        assertEquals("1", dSound.map["eq"])
        assertEquals("1", pSound.map["eq"])
        // From then on what is missing was deleted, as ever: also when it went while nobody looked.
        p.map -= "s:1"
        p.disk = p.map.toMap()
        val later = again(restarted)
        clock += 1000
        talk(later, desk)
        assertEquals(setOf("s:mine", "s:2"), d.map.keys)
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
    fun aChangeHereStandsThoughTheComputersClockIsAhead() {
        val p = Values("sound", deletions = false, settles = true).apply { map["eq"] = "0" }
        val d = Values("sound", deletions = false, settles = false).apply { map["eq"] = "0" }
        val phone = side(p)
        val desk = Side(listOf(d), ahead = 2 * MINUTE)
        talk(phone, desk)
        clock += 10 * MINUTE
        d.map["eq"] = "1"
        runBlocking { desk.look() }
        talk(phone, desk, start = false)
        assertEquals("1", p.map["eq"])
        // Switched off here a minute later: by the clocks that is before it was switched on there.
        clock += MINUTE
        p.map["eq"] = "0"
        runBlocking { phone.look() }
        talk(phone, desk, start = false)
        assertEquals("0", d.map["eq"])
        // And it doesn't come back when they connect again.
        talk(phone, desk)
        assertEquals("0", p.map["eq"])
        assertEquals("0", d.map["eq"])
        assertEquals(phone.ledger.times("sound", false), desk.ledger.times("sound", false))
        // What the computer changes after that is later still, and wins.
        clock += MINUTE
        d.map["eq"] = "1"
        runBlocking { desk.look() }
        talk(phone, desk, start = false)
        assertEquals("1", p.map["eq"])
    }

    @Test
    fun aDeletionHereStandsThoughTheComputersClockIsAhead() {
        val p = hidden()
        val d = hidden()
        val phone = side(p)
        val desk = Side(listOf(d), ahead = 2 * MINUTE)
        talk(phone, desk)
        clock += 10 * MINUTE
        d.map["s:1"] = "One"
        runBlocking { desk.look() }
        talk(phone, desk, start = false)
        assertEquals("One", p.map["s:1"])
        clock += MINUTE
        p.map -= "s:1"
        runBlocking { phone.look() }
        talk(phone, desk, start = false)
        talk(phone, desk)
        assertTrue(p.map.isEmpty())
        assertTrue(d.map.isEmpty())
        // Hidden there once more: that is later than the deletion.
        clock += MINUTE
        d.map["s:1"] = "Again"
        talk(phone, desk)
        assertEquals("Again", p.map["s:1"])
    }

    @Test
    fun aChangeHereStandsThoughThePhonesClockWentBack() {
        val p = hidden().apply { map["s:1"] = "One" }
        val d = hidden()
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        clock += MINUTE
        d.map += mapOf("s:1" to "Uno", "s:2" to "Two")
        talk(phone, desk)
        assertEquals(d.map, p.map)
        phone.ahead = -5 * MINUTE
        clock += MINUTE
        p.map["s:1"] = "Eins"
        p.map -= "s:2"
        talk(phone, desk)
        assertEquals(mapOf("s:1" to "Eins"), p.map.toMap())
        assertEquals(p.map, d.map)
        assertEquals(phone.ledger.times("hidden", true), desk.ledger.times("hidden", true))
        // The clock is right again: the later change wins as ever.
        phone.ahead = 0
        clock += MINUTE
        d.map["s:1"] = "Un"
        talk(phone, desk)
        assertEquals("Un", p.map["s:1"])
    }

    @Test
    fun aChangeStillCrossesAfterThePhonesClockWasFarAhead() {
        val p = hidden().apply { map += mapOf("s:1" to "One", "s:2" to "Two") }
        val d = hidden()
        val (phone, desk) = side(p) to side(d)
        talk(phone, desk)
        phone.ahead = DAY
        clock += MINUTE
        p.map += mapOf("s:1" to "Uno", "s:2" to "Dos")
        talk(phone, desk)
        assertEquals(p.map, d.map)
        // The clock is right again, and what changes here has the time it is.
        phone.ahead = 0
        clock += MINUTE
        p.map["s:1"] = "Eins"
        p.map -= "s:2"
        talk(phone, desk)
        assertEquals(mapOf("s:1" to "Eins"), d.map.toMap())
        assertEquals(mapOf("s:1" to clock, "s:2" to -clock), phone.ledger.times("hidden", true))
        assertEquals(phone.ledger.times("hidden", true), desk.ledger.times("hidden", true))
        // So the computer's next change is later, and wins.
        clock += MINUTE
        d.map += mapOf("s:1" to "Un", "s:2" to "Deux")
        talk(phone, desk)
        assertEquals(mapOf("s:1" to "Un", "s:2" to "Deux"), p.map.toMap())
        assertEquals(p.map, d.map)
    }

    @Test
    fun theTimeOfAChangeComesAfterWhatItChangedAndNoFurther() {
        val l = LinkLedger()
        l.look("hidden", mapOf("s:1" to "One", "s:2" to "Two"), clock, true)
        assertEquals(mapOf("s:1" to 0L, "s:2" to 0L), l.times("hidden", true), "the first look knows no times")
        val theirs = clock + 2 * MINUTE
        l.put("hidden", "s:1", "Uno", theirs, clock)
        l.put("hidden", "s:2", "Dos", theirs, clock)
        assertEquals(setOf("s:1", "s:2"), l.look("hidden", mapOf("s:1" to "One"), clock, true))
        assertEquals(mapOf("s:1" to theirs + 1, "s:2" to -(theirs + 1)), l.times("hidden", true))
        // After a restart it is still so, with a clock that went back too: no change is made up, and a real one comes after.
        val back = LinkLedger(JsonObject(mapOf("hidden" to l.save("hidden"))))
        assertEquals(l.times("hidden", true), back.times("hidden", true))
        assertEquals(emptySet(), back.look("hidden", mapOf("s:1" to "One"), clock - 5 * MINUTE, true))
        back.look("hidden", mapOf("s:1" to "Eins", "s:2" to "Zwei"), clock - 5 * MINUTE, true)
        assertEquals(mapOf("s:1" to theirs + 2, "s:2" to theirs + 2), back.times("hidden", true))
        // Once the clock is past it, it is the plain time again.
        back.look("hidden", mapOf("s:1" to "Un", "s:2" to "Deux"), clock + DAY, true)
        assertEquals(mapOf("s:1" to clock + DAY, "s:2" to clock + DAY), back.times("hidden", true))
        // And so it is when that clock was a day ahead: no computer has such a time.
        back.look("hidden", mapOf("s:1" to "Ein"), clock, true)
        assertEquals(mapOf("s:1" to clock, "s:2" to -clock), back.times("hidden", true))
        // A time from far ahead was taken as now, so what comes after it is no further than that.
        l.put("hidden", "s:9", "Nine", clock + 365 * DAY, clock)
        l.look("hidden", mapOf("s:1" to "One", "s:9" to "Neun"), clock, true)
        assertEquals(clock + 1, l.times("hidden", true)["s:9"])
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
    fun aDeletionOfWhatWasNeverHereIsLeftAlone() = runBlocking {
        val p = Values("hidden", deletions = true, settles = false, refuses = "broken").apply { map["s:1"] = "One" }
        val phone = side(p)
        phone.sync.join(phone.peer)
        phone.sync.hear(phone.peer, LinkIn.Put("hidden", listOf(SyncItem("s:2", 3, JsonPrimitive("broken")))))
        phone.sent.clear()
        p.took = 0
        // Neither asked for, nor taken and noted when it comes all the same.
        phone.sync.hear(phone.peer, LinkIn.Items("hidden", mapOf("s:9" to -5L, "s:2" to -5L)))
        phone.sync.hear(phone.peer, LinkIn.Put("hidden", listOf(SyncItem("s:9", 5, null), SyncItem("s:2", 5, null))))
        assertTrue(phone.sent.isEmpty())
        assertEquals(0, p.took)
        assertFalse(phone.ledger.knows("hidden", "s:9"))
        assertEquals(setOf("s:1"), phone.ledger.times("hidden", true).keys)
        // What is here is still deleted, and that is remembered.
        val deleted = clock - MINUTE
        phone.sync.hear(phone.peer, LinkIn.Put("hidden", listOf(SyncItem("s:1", deleted, null))))
        assertTrue(p.map.isEmpty())
        assertEquals(mapOf("s:1" to -deleted), phone.ledger.times("hidden", true))
    }

    @Test
    fun aComputerCantFillTheLedgerWithoutEnd() {
        val l = LinkLedger()
        l.look("hidden", mapOf("s:a" to "A"), clock, true)
        val ids = l.wanted("hidden", (0 until LinkLedger.MAX_ITEMS + 500).associate { "s:$it" to 1L }, clock, deletions = true, settle = false)
        assertEquals(LinkLedger.MAX_ITEMS - 1, ids.size)
        for (id in ids) l.put("hidden", id, id, 1, clock)
        assertFalse(l.takes("hidden", "s:more", 1, clock, gone = false))
        // What is here already still changes.
        assertTrue(l.takes("hidden", "s:a", 1, clock, gone = false))
        assertEquals(listOf("s:a"), l.wanted("hidden", mapOf("s:more" to 1L, "s:a" to 1L), clock, deletions = true, settle = false))
    }

    @Test
    fun norCanOneMessage() = runBlocking {
        val p = hidden().apply { map["s:a"] = "A" }
        val phone = side(p)
        phone.sync.join(phone.peer)
        val many = List(LinkLedger.MAX_ITEMS + 5) { SyncItem("s:$it", 1, JsonPrimitive("x")) }
        phone.sync.hear(phone.peer, LinkIn.Put("hidden", many + SyncItem("s:a", 1, JsonPrimitive("B"))))
        assertEquals(LinkLedger.MAX_ITEMS, p.map.size)
        assertEquals(LinkLedger.MAX_ITEMS, phone.ledger.times("hidden", true).size)
        assertEquals("B", p.map["s:a"])
    }

    @Test
    fun theLedgerIsKeptAndForgetsOldDeletions() {
        val l = LinkLedger()
        assertEquals(setOf("s:1", "s:2"), l.look("hidden", mapOf("s:1" to "One", "s:2" to "Two"), clock, true))
        assertEquals(mapOf("s:1" to 0L, "s:2" to 0L), l.times("hidden", true))
        assertEquals(emptySet(), l.look("hidden", mapOf("s:1" to "One", "s:2" to "Two"), clock, true))
        assertEquals(setOf("s:2"), l.look("hidden", mapOf("s:1" to "One"), clock, true))
        l.look("sources", mapOf("abc" to "x"), clock, true)
        l.stamped("sources")
        assertEquals(listOf(1L, 2L), List(2) { l.stamped("hidden") })
        val saved = l.save(without = setOf("sources"))
        assertEquals(setOf("hidden", "stamps"), saved.keys)
        assertEquals(2L to 0L, LinkLedger(saved).let { it.stamp("hidden") to it.stamp("sources") })
        assertFalse("stamps" in LinkLedger(saved))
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

    private companion object {
        const val MINUTE = 60_000L
        const val DAY = 24 * 60 * MINUTE
    }
}
