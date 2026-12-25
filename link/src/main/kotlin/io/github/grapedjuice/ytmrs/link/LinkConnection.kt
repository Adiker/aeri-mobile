package io.github.grapedjuice.ytmrs.link

import io.github.grapedjuice.ytmrs.innertube.bool
import io.github.grapedjuice.ytmrs.innertube.long
import io.github.grapedjuice.ytmrs.innertube.str
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.DataInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** Why there is no connection; the app puts these in its own words. */
enum class LinkFail {
    /** The phone has no internet. */
    Offline,

    /** The server can't be reached, or has a problem. */
    Unreachable,

    /** The server is there and the computer isn't: it is off, or Aeri isn't open on it. The connection waits for it. */
    Away,

    /** The computer says it does not know this phone, or the server does. It is not proven, so the pairing stays. */
    Unpaired,

    /** No computer shows the code typed: mistyped, or it has run out. */
    NoCode,

    /** Codes were tried too often. */
    Tries,

    /** The code typed is not the one it shows. */
    WrongCode,

    /** There is no place left, or the server heard too much from this phone. It is not to be tried again at once. */
    Busy,

    /** The server speaks another version than this app. */
    Outdated,

    /** What answers is not the computer that was paired, or does not keep to the protocol. */
    NotProven,

    /** It answered, and then the connection was gone. */
    Lost,

    /** The phone could not read or save its pairings. */
    NotSaved,
}

class LinkException(val why: LinkFail) : IOException(why.name)

/**
 * A computer this phone is paired with: [key] is what every session's keys are made from, and
 * the server lets the phone into the computer's [room] by its [phoneKey].
 */
class Paired(val id: String, val name: String, val key: ByteArray, val room: String, val phoneKey: String)

/**
 * Runs [block], which waits on [stream], and closes the stream when that takes over [limitMs] or
 * the caller is cancelled: a stream's calls only end that way.
 */
private suspend fun <T> guarded(stream: LinkStream, limitMs: Long, block: () -> T): T = coroutineScope {
    val done = AtomicBoolean()
    // At once, before [block] waits: cancelled before it ran, it would leave the stream open for good.
    val dog = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            delay(limitMs)
        } finally {
            if (!done.get()) stream.close()
        }
    }
    try {
        block().also { done.set(true) }
    } finally {
        dog.cancel()
    }
}

/** The connection before its keys are made: the greeting, then small plain messages. */
private class PlainWire(private val stream: LinkStream) {
    fun greet() {
        stream.output.write(LinkWire.MAGIC)
        val theirs = ByteArray(LinkWire.MAGIC.size)
        DataInputStream(stream.input).readFully(theirs)
        if (!theirs.contentEquals(LinkWire.MAGIC)) throw LinkException(LinkFail.NotProven)
    }

    fun send(o: JsonObject) = stream.output.write(LinkWire.frame(o))

    /** The next message, which must be a [type]; a `no` in its place says why there will be none. */
    fun read(type: String): JsonObject {
        val data = DataInputStream(stream.input)
        val size = data.readInt()
        if (size !in 2..LinkWire.PLAIN_MAX) throw LinkException(LinkFail.NotProven)
        val o = LinkWire.parse(ByteArray(size).also(data::readFully)) ?: throw LinkException(LinkFail.NotProven)
        val t = o["t"].str
        if (t == "no") throw LinkException(refusal(o["code"].str))
        if (t != type) throw LinkException(LinkFail.NotProven)
        return o
    }

    private fun refusal(code: String?): LinkFail = when (code) {
        "unpaired" -> LinkFail.Unpaired
        "closed" -> LinkFail.NoCode
        "tries" -> LinkFail.Tries
        "busy" -> LinkFail.Busy
        else -> LinkFail.NotProven
    }
}

/** How long the whole handshake may take. */
private const val HANDSHAKE_MS = 10_000L

/** Greets and runs [block]; the stream is closed when that fails or it is not to [keep], and every failure is a [LinkException]. */
private suspend fun <T> handshake(stream: LinkStream, keep: Boolean, block: (PlainWire) -> T): T = withContext(Dispatchers.IO) {
    var ok = false
    try {
        guarded(stream, HANDSHAKE_MS) {
            val wire = PlainWire(stream)
            wire.greet()
            block(wire)
        }.also { ok = keep }
    } catch (e: LinkException) {
        throw e
    } catch (_: IOException) {
        // Cancelled, the stream was closed for it: that is what is told, not a failure.
        coroutineContext.ensureActive()
        throw LinkException(LinkFail.Lost)
    } finally {
        if (!ok) stream.close()
    }
}

object LinkPairing {
    /**
     * Pairs with the computer that shows [code], over [server]. The phone proves nothing before
     * the computer has, and hangs up when the code is wrong.
     */
    suspend fun pair(server: LinkServer, phoneId: String, phoneName: String, code: LinkCode): Paired {
        // Before connecting: it is what takes longest on a slow phone, and the handshake's time runs.
        val half = withContext(Dispatchers.Default) { PairServer(code.secret) }
        // This connection ends with the pairing; the first session is a new one.
        return server.pair(code) { socket -> pair(socket.next() ?: throw LinkException(LinkFail.NoCode), half, phoneId, phoneName) }
    }

    private suspend fun pair(stream: LinkStream, half: PairServer, phoneId: String, phoneName: String): Paired =
        handshake(stream, keep = false) { wire ->
            wire.send(
                buildJsonObject {
                    put("t", "pair")
                    put("v", LinkWire.VERSION)
                    put("id", phoneId)
                    put("name", phoneName)
                    put("salt", LinkCrypto.b64(half.salt))
                    put("B", LinkCrypto.b64(half.public))
                },
            )
            val answer = wire.read("pair")
            val id = answer["id"].str?.takeIf(LinkCrypto::isId)
            val a = LinkCrypto.unb64(answer["A"].str)
            val m1 = LinkCrypto.unb64(answer["M1"].str)
            if (answer["v"].long != LinkWire.VERSION || id == null || a == null || m1 == null) throw LinkException(LinkFail.NotProven)
            val proven = half.prove(a, m1) ?: throw LinkException(LinkFail.WrongCode)
            wire.send(
                buildJsonObject {
                    put("t", "pair")
                    put("M2", LinkCrypto.b64(proven.answer))
                },
            )
            // Only once the computer says it has saved the phone is it a pairing.
            val last = wire.read("pair")
            val key = LinkCrypto.pairKey(proven.key, phoneId, id).also { proven.key.fill(0) }
            val sealed = LinkCrypto.unb64(last["sealed"].str)
            val keys = sealed?.let { LinkCrypto.openPaired(key, it) }?.let(LinkWire::parse)
            val room = keys?.get("room").str?.takeIf(LinkCrypto::isServerKey)
            val phoneKey = keys?.get("phone_key").str?.takeIf(LinkCrypto::isServerKey)
            if (last["ok"].bool != true || room == null || phoneKey == null) throw LinkException(LinkFail.NotProven)
            Paired(id, LinkWire.name(answer["name"].str, "Computer"), key, room, phoneKey)
        }
}

/**
 * One session with a paired computer: made by [open], which ends once both have proven who they
 * are, then [run] until it closes. Whoever opened it closes it if [run] never comes to be called.
 */
class LinkConnection private constructor(
    private val stream: LinkStream,
    keys: SessionKeys,
) {
    private val writes = BlockCipher(keys.toDesktop)
    private val reads = BlockCipher(keys.toPhone)
    private val out = Channel<JsonObject>(Channel.UNLIMITED)

    /** What the computer said about itself. */
    lateinit var hello: LinkHello
        private set

    // What has been opened and not read yet.
    private var plain = ByteArray(0)
    private var at = 0

    private fun writeNow(o: JsonObject) = stream.output.write(writes.seal(LinkWire.frame(o)))

    private fun fill() {
        val data = DataInputStream(stream.input)
        val header = ByteArray(2).also(data::readFully)
        val size = (header[0].toInt() and 255) or ((header[1].toInt() and 255) shl 8)
        if (size !in 1..BlockCipher.BLOCK) throw LinkException(LinkFail.NotProven)
        val sealed = ByteArray(size + BlockCipher.TAG).also(data::readFully)
        plain = reads.open(header, sealed) ?: throw LinkException(LinkFail.NotProven)
        at = 0
    }

    private fun read(size: Int): ByteArray {
        val into = ByteArray(size)
        var have = 0
        while (have < size) {
            if (at == plain.size) fill()
            val n = minOf(size - have, plain.size - at)
            plain.copyInto(into, have, at, at + n)
            at += n
            have += n
        }
        return into
    }

    /** The next message; null for one the phone has no use for. */
    private fun readNow(): LinkIn? {
        var size = 0
        for (b in read(4)) size = (size shl 8) or (b.toInt() and 255)
        if (size !in 2..LinkWire.MAX) throw LinkException(LinkFail.NotProven)
        return LinkWire.read(LinkWire.parse(read(size)) ?: throw LinkException(LinkFail.NotProven))
    }

    /** Queues [o] to be sent, in order. Nothing happens once the session is over. */
    fun send(o: JsonObject) {
        out.trySend(o)
    }

    /** Ends the session, if [run] has not. */
    fun close() = stream.close()

    /**
     * Hands each message to [onMessage], in order and on one thread, and sends what [send] was
     * given, until the connection ends: why it did. Cancelling ends it too. It may be quiet for
     * as long as it likes: whether both are still there is for the server to say.
     */
    suspend fun run(onMessage: (LinkIn) -> Unit): LinkFail = withContext(Dispatchers.IO) {
        try {
            coroutineScope {
                val writer = launch {
                    for (o in out) {
                        try {
                            writeNow(o)
                        } catch (_: IOException) {
                            // The reader hears of it too, and ends the session.
                            stream.close()
                            return@launch
                        }
                    }
                }
                try {
                    // No limit: it goes on until the connection ends.
                    guarded<Unit>(stream, Long.MAX_VALUE) {
                        while (true) readNow()?.let(onMessage)
                    }
                } finally {
                    writer.cancel()
                }
            }
            LinkFail.Lost
        } catch (e: LinkException) {
            e.why
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            coroutineContext.ensureActive()
            LinkFail.Lost
        } finally {
            out.close()
            stream.close()
        }
    }

    companion object {
        /**
         * Opens a session with [computer] on [stream] and says [hello]. It is up once the
         * computer's own hello has opened: only who holds the pairing's key can have sent that.
         */
        suspend fun open(stream: LinkStream, phoneId: String, computer: Paired, hello: LinkHello): LinkConnection {
            val once = withContext(Dispatchers.Default) { OneTime() }
            var made: LinkConnection? = null
            return try {
                handshake(stream, keep = true) { wire -> greet(stream, wire, phoneId, computer, once, hello).also { made = it } }
            } catch (e: CancellationException) {
                // Cancelled just as it was up: nobody would ever close it.
                made?.close()
                throw e
            }
        }

        private fun greet(stream: LinkStream, wire: PlainWire, phoneId: String, computer: Paired, once: OneTime, hello: LinkHello): LinkConnection {
            val mine = LinkCrypto.random(NONCE)
            wire.send(
                buildJsonObject {
                    put("t", "open")
                    put("v", LinkWire.VERSION)
                    put("id", phoneId)
                    put("n", LinkCrypto.b64(mine))
                    put("e", LinkCrypto.b64(once.public))
                },
            )
            val answer = wire.read("open")
            val theirs = LinkCrypto.unb64(answer["n"].str)
            val e = LinkCrypto.unb64(answer["e"].str)
            if (answer["v"].long != LinkWire.VERSION || answer["id"].str != computer.id || theirs?.size != NONCE || e == null) throw LinkException(LinkFail.NotProven)
            val dh = once.agree(e) ?: throw LinkException(LinkFail.NotProven)
            val keys = LinkCrypto.sessionKeys(computer.key, dh, mine, theirs, once.public, e)
            dh.fill(0)
            val c = LinkConnection(stream, keys)
            c.writeNow(LinkWire.hello(hello))
            c.hello = (c.readNow() as? LinkIn.Hello)?.hello ?: throw LinkException(LinkFail.NotProven)
            return c
        }

        private const val NONCE = 32
    }
}
