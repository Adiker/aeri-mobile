package io.github.grapedjuice.ytmrs.link

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone's half against a computer's written on its own ([FakeDesktop]), over a server that is as well ([FakeServer]). */
class LinkConnectionTest {
    private val phone = "0011223344556677"
    private val me = LinkHello("mobile", "0.6.0", "Pixel 9", 1766500000000, setOf("remote", "play", "sound"))

    // Not on the test's own thread: the fake computer's calls block it, and the phone's need one meanwhile.
    private fun test(block: suspend CoroutineScope.(FakeDesktop) -> Unit) = FakeDesktop().use { d ->
        runBlocking(Dispatchers.Default) {
            withTimeout(60_000) {
                block(d)
                coroutineContext.cancelChildren()
            }
        }
        assertEquals(emptyList(), d.server.problems.toList())
    }

    private suspend fun FakeDesktop.pairUp(typed: String = "K7PQ-4M2X"): Paired {
        code = "4M2X"
        return LinkPairing.pair(LinkServer(server), phone, "Pixel 9", assertNotNull(LinkCode.of(typed)))
    }

    /** The phone's connection to the server, kept up beside the test. */
    private suspend fun CoroutineScope.connect(d: FakeDesktop, c: Paired, timing: LinkServer.Timing = LinkServer.Timing()): LinkSocket {
        val up = CompletableDeferred<LinkSocket>()
        launch {
            try {
                LinkServer(d.server, timing = timing).phone(c) {
                    up.complete(it)
                    awaitCancellation()
                }
            } catch (e: LinkException) {
                up.completeExceptionally(e)
            }
        }
        return up.await()
    }

    private suspend fun open(stream: LinkStream?, c: Paired) = LinkConnection.open(assertNotNull(stream), phone, c, me)

    private suspend fun CoroutineScope.open(d: FakeDesktop, c: Paired) = open(connect(d, c).next(), c)

    private suspend fun failure(block: suspend () -> Any?): LinkFail = assertFailsWith<LinkException> { block() }.why

    @Test
    fun pairsAndTalks() = test { d ->
        val c = d.pairUp()
        assertEquals(d.id, c.id)
        assertEquals("STUDIO-PC", c.name)
        assertContentEquals(d.phones[phone], c.key)
        assertEquals(FakeDesktop.ROOM, c.room)
        assertEquals(FakeDesktop.PHONE_KEY, c.phoneKey)
        // Half of the code is all of it that the server hears.
        val pairing = d.server.phone().request()
        assertEquals("https://link.aerimusic.app/pair?v=1", pairing.url.toString())
        assertEquals(listOf("Aeri-Slot-Key" to "K7PQ"), pairing.headers.toList())

        val link = open(d, c)
        val session = d.server.phone().request()
        assertEquals("https://link.aerimusic.app/phone?v=1", session.url.toString())
        assertEquals(listOf("Aeri-Room-Key" to FakeDesktop.ROOM, "Aeri-Phone-Key" to FakeDesktop.PHONE_KEY), session.headers.toList())
        assertEquals("STUDIO-PC", link.hello.name)
        assertTrue("teleport" in link.hello.caps)
        val s = d.session()
        val hello = s.next("hello")
        assertEquals("Pixel 9", hello.text("name"))

        val heard = LinkedBlockingQueue<LinkIn>()
        val run = async { link.run { heard += it } }
        // Unknown messages and fields are left alone, and a wrong field costs only its message.
        s.send("""{"t":"somethingNew","x":1}""")
        s.send("""{"t":"tick","pos":"soon"}""")
        s.send("""{"t":"tick","pos":61250,"mood":"fine"}""")
        assertEquals(LinkIn.Tick(61250), heard.poll(10, TimeUnit.SECONDS))
        link.send(LinkWire.cmd(1, LinkCmd.Seek(5000)))
        assertEquals(5000, s.next("cmd").number("pos"))
        // Over many blocks, both ways.
        val name = "n".repeat(100_000)
        s.send("""{"t":"no","code":"$name"}""")
        assertEquals(LinkIn.No(null, name), heard.poll(10, TimeUnit.SECONDS))
        link.send(LinkWire.get("hidden", List(5000) { "s:$it-abcdefgh" })[0])
        assertEquals(5000, (s.next("get")["ids"] as kotlinx.serialization.json.JsonArray).size)
        link.close()
        assertEquals(LinkFail.Lost, run.await())
        assertTrue(s.awaitGone())
    }

    @Test
    fun connectsAgainWithNewKeys() = test { d ->
        val c = d.pairUp()
        val first = open(d, c)
        val one = d.session()
        one.next("hello")
        // What was sealed for the first session means nothing in the second.
        val recorded = one.seal(one.framed("""{"t":"tick","pos":1}"""))
        first.close()
        val second = open(d, c)
        val two = d.session()
        two.next("hello")
        val run = async { second.run {} }
        two.raw(recorded)
        assertEquals(LinkFail.NotProven, run.await())
        assertTrue(two.awaitGone())
        open(d, c).close()
    }

    @Test
    fun aWrongCodeIsTheComputersTry() = test { d ->
        assertEquals(LinkFail.WrongCode, failure { d.pairUp("K7PQ-4M2Y") })
        assertEquals(1, d.tries)
        assertTrue(d.phones.isEmpty())
        repeat(4) { assertEquals(LinkFail.WrongCode, failure { d.pairUp("K7PQ-AAAA") }) }
        assertEquals(LinkFail.Tries, failure { d.pairUp() })
    }

    @Test
    fun aPairingTheComputerDoesNotConfirmIsNone() = test { d ->
        for (said in listOf("""{"t":"pair"}""", """{"t":"pair","ok":true}""",
            """{"t":"pair","ok":false,"sealed":"$"}""", """{"t":"pair","ok":"true","sealed":"$"}""", """{"t":"pair","ok":1,"sealed":"$"}""",
            """{"t":"open","ok":true,"sealed":"$"}""", """{"t":"pair","ok":true,"sealed":"$$"}""", """{"t":"pair","ok":true,"sealed":7}""")) {
            d.saved = said
            assertEquals(LinkFail.NotProven, failure { d.pairUp() }, said)
        }
        d.saved = """{"t":"no","code":"busy"}"""
        assertEquals(LinkFail.Busy, failure { d.pairUp() })
        d.saved = null
        assertEquals(LinkFail.Lost, failure { d.pairUp() })
        // More than the phone knows of is fine, as anywhere.
        d.saved = """{"t":"pair","ok":true,"sealed":"$","later":[1]}"""
        assertContentEquals(d.pairUp().key, d.phones[phone])
        for (sealed in listOf("[]", "{}", """{"room":"${FakeDesktop.ROOM}"}""", """{"room":"${FakeDesktop.ROOM}","phone_key":"${FakeDesktop.PHONE_KEY.uppercase()}"}""")) {
            d.secrets = sealed
            assertEquals(LinkFail.NotProven, failure { d.pairUp() }, sealed)
        }
    }

    @Test
    fun withoutACodeItSaysSo() = test { d ->
        assertEquals(LinkFail.NoCode, failure { LinkPairing.pair(LinkServer(d.server), phone, "Pixel 9", assertNotNull(LinkCode.of("K7PQ-4M2X"))) })
    }

    @Test
    fun anUnknownPhoneIsTold() = test { d ->
        assertEquals(LinkFail.Unpaired, failure { open(d, Paired(d.id, "STUDIO-PC", ByteArray(32), FakeDesktop.ROOM, FakeDesktop.PHONE_KEY)) })
    }

    @Test
    fun aFakeComputerGetsNowhere() = test { d ->
        val c = d.pairUp()
        // The right id, but not the key: its hello does not open.
        d.wrongKey = true
        assertEquals(LinkFail.NotProven, failure { open(d, c) })
        d.wrongKey = false
        d.answerId = "ffffffffffffffff"
        assertEquals(LinkFail.NotProven, failure { open(d, c) })
        d.answerId = d.id
        for (bad in listOf(ByteArray(384), ByteArray(384).also { it[383] = 1 }, LinkCrypto.pad(LinkCrypto.N), LinkCrypto.pad(LinkCrypto.N - java.math.BigInteger.ONE), ByteArray(3))) {
            d.evilOneTime = bad
            assertEquals(LinkFail.NotProven, failure { open(d, c) })
        }
        d.evilOneTime = null
        d.evilPublic = LinkCrypto.bytes(LinkCrypto.N)
        assertEquals(LinkFail.WrongCode, failure { d.pairUp() })
        // The pairing it had still stands.
        open(d, c).close()
    }

    @Test
    fun somethingElseAtTheOtherEndIsNotSpokenTo() = test { d ->
        d.greeting = "HTTP/".toByteArray()
        assertEquals(LinkFail.NotProven, failure { d.pairUp() })
        d.greeting = "AERI".toByteArray() + 2
        assertEquals(LinkFail.NotProven, failure { d.pairUp() })
    }

    @Test
    fun theServerSaysWhyItTurnsThePhoneAway() = test { d ->
        val c = d.pairUp()
        for ((no, pairing, session) in listOf(
            Triple(503, LinkFail.Unreachable, LinkFail.Unreachable),
            Triple(429, LinkFail.Tries, LinkFail.Busy),
            Triple(400, LinkFail.Busy, LinkFail.Busy),
            Triple(4004, LinkFail.NoCode, LinkFail.NoCode),
            Triple(4006, LinkFail.Unpaired, LinkFail.Unpaired),
            Triple(4010, LinkFail.Outdated, LinkFail.Outdated),
            Triple(4029, LinkFail.Busy, LinkFail.Busy),
            Triple(4001, LinkFail.Busy, LinkFail.Busy),
            Triple(4003, LinkFail.Lost, LinkFail.Lost),
            // One that is new since.
            Triple(4999, LinkFail.Lost, LinkFail.Lost),
        )) {
            d.server.refuses = no
            assertEquals(pairing, failure { d.pairUp() }, "$no")
            assertEquals(session, failure { connect(d, c).next() }, "$no")
        }
        d.server.refuses = null
        open(d, c).close()
    }

    @Test
    fun theComputerGoesAndComesBackOverOneConnection() = test { d ->
        val c = d.pairUp()
        d.server.phone()
        d.server.here = false
        val socket = connect(d, c)
        val line = d.server.phone()
        assertNull(socket.next())
        line.here()
        val first = open(socket.next(), c)
        val one = d.session()
        val run = async { first.run {} }
        val old = assertNotNull(line.stream).number
        line.away()
        assertEquals(LinkFail.Lost, run.await())
        assertNull(socket.next())
        // Again and again, without an away between: each is a new stream.
        line.here()
        val passed = socket.next()
        line.here()
        assertEquals(LinkFail.Lost, failure { open(passed, c) })
        val second = open(socket.next(), c)
        val two = d.session()
        val heard = LinkedBlockingQueue<LinkIn>()
        val again = async { second.run { heard += it } }
        // What is left of an old stream gets nowhere.
        line.frame(old, 2, one.seal(one.framed("""{"t":"tick","pos":1}""")))
        two.send("""{"t":"tick","pos":2}""")
        assertEquals(LinkIn.Tick(2), heard.poll(10, TimeUnit.SECONDS))
        assertFalse(line.over)
        second.close()
        assertEquals(LinkFail.Lost, again.await())
        // The phone hangs up by ending its connection.
        assertTrue(line.over)
        assertEquals(LinkFail.Lost, failure { socket.next() })
    }

    @Test
    fun aCloseInTheMiddleOfAMessageEndsIt() = test { d ->
        val c = d.pairUp()
        d.server.phone()
        val socket = connect(d, c)
        val link = open(socket.next(), c)
        val s = d.session()
        val heard = LinkedBlockingQueue<LinkIn>()
        val run = async { link.run { heard += it } }
        s.send("""{"t":"tick","pos":1}""")
        s.raw(s.seal(s.framed("""{"t":"tick","pos":2}""")).copyOf(12))
        d.server.phone().end(4029)
        assertEquals(LinkFail.Lost, run.await())
        // What came whole is still heard.
        assertEquals(listOf<LinkIn>(LinkIn.Tick(1)), heard.toList())
        assertEquals(LinkFail.Busy, failure { socket.next() })
    }

    @Test
    fun muchGoesAcrossWithoutFillingTheServer() = test { d ->
        val link = open(d, d.pairUp())
        val s = d.session()
        val heard = LinkedBlockingQueue<LinkIn>()
        val run = async { link.run { heard += it } }
        val ids = List(5000) { "s:$it-abcdefgh" }
        // Several times what may be on its way, in both directions at once.
        val down = async { repeat(4) { s.send("""{"t":"no","code":"${"x".repeat(1_000_000)}"}""") } }
        repeat(40) { link.send(LinkWire.get("hidden", ids)[0]) }
        repeat(40) { s.next("get") }
        down.await()
        repeat(4) { assertIs<LinkIn.No>(heard.poll(10, TimeUnit.SECONDS)) }
        link.close()
        run.await()
    }

    @Test
    fun aTamperedBlockEndsIt() = test { d ->
        val link = open(d, d.pairUp())
        val s = d.session()
        val heard = LinkedBlockingQueue<LinkIn>()
        val run = async { link.run { heard += it } }
        s.send("""{"t":"tick","pos":1}""")
        val bytes = s.seal(s.framed("""{"t":"tick","pos":2}"""))
        bytes[5] = (bytes[5] + 1).toByte()
        s.raw(bytes)
        assertEquals(LinkFail.NotProven, run.await())
        assertEquals(LinkIn.Tick(1), heard.poll())
        assertNull(heard.poll())
    }

    @Test
    fun aRepeatedBlockEndsIt() = test { d ->
        val link = open(d, d.pairUp())
        val s = d.session()
        val heard = LinkedBlockingQueue<LinkIn>()
        val run = async { link.run { heard += it } }
        val bytes = s.seal(s.framed("""{"t":"cmd"}""") + s.framed("""{"t":"tick","pos":7}"""))
        s.raw(bytes)
        s.raw(bytes)
        assertEquals(LinkFail.NotProven, run.await())
        assertEquals(listOf<LinkIn>(LinkIn.Tick(7)), heard.toList())
    }

    @Test
    fun hugeAndBrokenMessagesEndIt() = test { d ->
        val c = d.pairUp()
        suspend fun ends(bytes: FakeDesktop.Session.() -> ByteArray) {
            val link = open(d, c)
            val s = d.session()
            val run = async { link.run {} }
            s.raw(s.seal(s.bytes()))
            assertEquals(LinkFail.NotProven, run.await())
        }
        ends { byteArrayOf(0, 16, 0, 1) }
        ends { byteArrayOf(-1, -1, -1, -1) }
        ends { byteArrayOf(0, 0, 0, 0) }
        ends { framed("[1,2]") }
        ends { framed("""{"t":""") }
        ends { byteArrayOf(0, 0, 0, 2, -1, -2) }
        // Up to the limit is fine.
        val link = open(d, c)
        val s = d.session()
        val got = CompletableDeferred<LinkIn>()
        val run = async { link.run { got.complete(it) } }
        val around = """{"t":"no","code":""}""".length
        s.send("""{"t":"no","code":"${"x".repeat(LinkWire.MAX - around)}"}""")
        assertIs<LinkIn.No>(got.await())
        link.close()
        run.await()
    }

    @Test
    fun aServerThatFallsSilentIsGivenUp() = test { d ->
        val c = d.pairUp()
        d.server.phone()
        val socket = connect(d, c, LinkServer.Timing(pingMs = 100, deadMs = 600))
        val line = d.server.phone()
        // Quiet for longer than that, but for its answers.
        assertTrue(line.pings.tryAcquire(12, 10, TimeUnit.SECONDS))
        assertFalse(line.over)
        val link = open(socket.next(), c)
        d.server.answers = false
        assertEquals(LinkFail.Lost, link.run {})
        assertEquals(LinkFail.Lost, failure { socket.next() })
        assertTrue(line.over)
    }

    @Test
    fun cancellingClosesTheSocket() = test { d ->
        val link = open(d, d.pairUp())
        val s = d.session()
        val job = launch(Dispatchers.Default) { link.run {} }
        // It runs once something comes.
        link.send(LinkWire.queue)
        s.next("queue")
        job.cancelAndJoin()
        assertTrue(s.awaitGone())
        // And while it waits for an answer that never comes.
        d.sayHello = false
        val opening = launch(Dispatchers.Default) { open(d, d.pairUp()) }
        val quiet = d.session()
        opening.cancelAndJoin()
        assertTrue(quiet.awaitGone())
    }
}
