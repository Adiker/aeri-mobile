package io.github.grapedjuice.ytmrs.player.link

import io.github.grapedjuice.ytmrs.link.LinkFail
import io.github.grapedjuice.ytmrs.link.Paired
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkStoreTest {
    private val key = ByteArray(32) { it.toByte() }

    private val room = "5cec305524b1667afd967069ec44395b"
    private val phoneKey = "0123456789abcdef0123456789abcdef"

    private fun kept(c: Computer, key: ByteArray = this.key) = Kept(c, Paired(c.id, c.name, key, room, phoneKey))

    private fun read(text: String) = LinkStore.read(text.toByteArray())

    @Test
    fun `computers come back as they were saved`() {
        val a = Computer("0123456789abcdef", "STUDIO-PC", added = 1_766_500_000_000, shareSources = true)
        val b = Computer("fedcba9876543210", "Laptop", added = 5)
        val back = read(LinkStore.write(listOf(kept(a), kept(b, key.reversedArray()))))
        assertEquals(listOf(a, b), back.map { it.computer })
        assertArrayEquals(key, back[0].pairing.key)
        assertArrayEquals(key.reversedArray(), back[1].pairing.key)
        assertEquals(listOf(room, phoneKey), back[0].pairing.let { listOf(it.room, it.phoneKey) })
    }

    @Test
    fun `sharing sources is off unless it was switched on`() {
        val c = Computer("0123456789abcdef", "PC")
        assertFalse(LinkStore.write(listOf(kept(c))).contains("share_sources"))
        assertFalse(read(LinkStore.write(listOf(kept(c)))).single().computer.shareSources)
    }

    @Test
    fun `sources are kept the same since both share them, and the rest since it was paired`() {
        val c = Computer("0123456789abcdef", "PC", added = 1_000)
        assertEquals(1_000, c.since("hidden"))
        // Not shared on either side, on one, and then on both.
        assertEquals(0, c.met(setOf("hidden"), setOf("hidden"), 2_000).sourcesSince)
        assertEquals(0, c.met(setOf("sources"), emptySet(), 2_000).sourcesSince)
        val on = c.copy(shareSources = true)
        assertEquals(0, on.met(setOf("hidden"), emptySet(), 2_000).sourcesSince)
        val both = on.met(setOf("sources"), setOf("sources"), 3_000)
        assertEquals(3_000, both.since("sources"))
        assertEquals(1_000, both.since("hidden"))
        assertEquals(listOf(both), read(LinkStore.write(listOf(kept(both)))).map { it.computer })
        // It goes on in the next session, also when they are not read here yet.
        assertEquals(both, both.met(setOf("sources"), setOf("sources"), 4_000))
        assertEquals(both, both.met(setOf("sources"), emptySet(), 4_000))
        // Not once the computer had it off: what went there in between says nothing here.
        val off = both.met(setOf("hidden"), emptySet(), 4_000)
        assertEquals(5_000, off.met(setOf("sources"), setOf("sources"), 5_000).since("sources"))
        assertEquals(6_000, both.copy(added = 6_000).since("sources"))
    }

    @Test
    fun `a pairing is never from later than now`() {
        val c = Computer("0123456789abcdef", "PC", added = 9_000, shareSources = true, sourcesSince = 9_500)
        assertEquals(c, c.asOf(10_000))
        assertEquals(c.copy(added = 5_000, sourcesSince = 5_000), c.asOf(5_000))
    }

    @Test
    fun `what cannot be read is left out, and the rest stays`() {
        fun one(more: String) = """{"id":"0123456789abcdef","name":"PC","key":"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="$more}"""
        val good = one(""","room":"$room","phone_key":"$phoneKey"""")
        // One from when a computer had an address, and others without all that the server asks for.
        val old = listOf(""","host":"192.168.1.20"""", ""","room":"$room"""", ""","phone_key":"$phoneKey"""", ""","room":"PC","phone_key":"$phoneKey"""").joinToString { one(it) }
        val list = read("""[{"id":"nope"},{"id":"0123456789abcdef","key":"AAEC","room":"$room","phone_key":"$phoneKey"},$old,$good,7]""")
        assertEquals(listOf("PC"), list.map { it.computer.name })
        assertTrue(read("not json").isEmpty())
        assertTrue(read("{}").isEmpty())
    }

    @Test
    fun `the waits double up to a minute, and are never all the same`() {
        for ((tries, most) in listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L).withIndex()) {
            val waits = List(200) { checkNotNull(LinkRetries.after(tries, LinkFail.Unreachable)) }
            assertTrue("$tries: $waits", waits.all { it in most * 3 / 4..most * 5 / 4 })
            assertTrue(waits.toSet().size > 10)
        }
        assertTrue(checkNotNull(LinkRetries.after(1_000_000, null)) >= 45_000)
        // The server wants none of it for a while.
        assertTrue(checkNotNull(LinkRetries.after(0, LinkFail.Busy)) >= 45_000)
        // These are the same however often it's tried.
        assertNull(LinkRetries.after(0, LinkFail.Unpaired))
        assertNull(LinkRetries.after(0, LinkFail.Outdated))
    }
}
