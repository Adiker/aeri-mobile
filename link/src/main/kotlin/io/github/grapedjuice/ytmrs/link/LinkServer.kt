package io.github.grapedjuice.ytmrs.link

import io.github.grapedjuice.ytmrs.innertube.long
import io.github.grapedjuice.ytmrs.innertube.str
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Aeri's server, which carries the bytes between a computer and its phones wherever each of them
 * is, and can read none of them. [sockets] opens the connections to it.
 */
class LinkServer(private val sockets: WebSocket.Factory, private val url: String = URL, private val timing: Timing = Timing()) {
    /** How long connecting may take, how often the server is asked for a sign of life, and how long it may give none. */
    class Timing(val connectMs: Long = 10_000, val pingMs: Long = 25_000, val deadMs: Long = 60_000)

    /** Connects as [computer]'s phone and runs [block], which has the socket until it ends. Throws [LinkException] when there is none, or no longer. */
    suspend fun <T> phone(computer: Paired, block: suspend (LinkSocket) -> T): T =
        connect("phone", listOf("Aeri-Room-Key" to computer.room, "Aeri-Phone-Key" to computer.phoneKey), block)

    /** Connects to the computer that shows [code]. Only the half that the server finds it by goes there. */
    internal suspend fun <T> pair(code: LinkCode, block: suspend (LinkSocket) -> T): T = connect("pair", listOf("Aeri-Slot-Key" to code.slot), block)

    private suspend fun <T> connect(path: String, keys: List<Pair<String, String>>, block: suspend (LinkSocket) -> T): T = coroutineScope {
        val request = Request.Builder().url("${url.trimEnd('/')}/$path?v=1").apply { keys.forEach { (name, key) -> header(name, key) } }.build()
        val socket = LinkSocket(pairing = path == "pair")
        val ws = sockets.newWebSocket(request, socket)
        try {
            socket.opened(ws, timing.connectMs)
            val pings = launch { socket.keepUp(timing) }
            block(socket).also { pings.cancel() }
        } finally {
            socket.close()
        }
    }

    companion object {
        const val URL = "wss://link.aerimusic.app"

        /** [http] as these connections need it: they stay open however quiet they are, and their keys go to no other host. */
        fun client(http: OkHttpClient): OkHttpClient = http.newBuilder()
            .pingInterval(0, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }
}

/** One connection to the server, and the streams to the computer that come up over it, one after another. */
class LinkSocket internal constructor(private val pairing: Boolean) : WebSocketListener() {
    @Volatile private var ws: WebSocket? = null
    private val opening = CompletableDeferred<WebSocket>()
    private val turns = Channel<LinkStream?>(Channel.UNLIMITED)

    // Under this object's lock.
    private var stream: LinkStream? = null
    private var over = false

    /** When something last came from the server. */
    @Volatile private var heard = System.nanoTime()

    /**
     * The stream that is open from now on: it starts with a handshake. Null when the computer is
     * not there; the next comes when it is. Throws [LinkException] once the connection has ended.
     */
    suspend fun next(): LinkStream? = turns.receive()

    internal suspend fun opened(made: WebSocket, limitMs: Long) {
        ws = made
        withTimeoutOrNull(limitMs) { opening.await() } ?: throw LinkException(LinkFail.Unreachable)
    }

    /** Asks for signs of life, and ends the connection when none come: nothing else notices. */
    internal suspend fun keepUp(timing: LinkServer.Timing) {
        while (true) {
            delay(timing.pingMs)
            if (System.nanoTime() - heard > timing.deadMs * 1_000_000) return end(LinkFail.Lost)
            ws?.send("ping")
        }
    }

    /** Ends the connection from here, and with it what is on it. */
    internal fun close() {
        val ws = ws ?: return
        val up = opening.isCompleted
        if (ended(LinkFail.Lost) && !(up && ws.close(1000, null))) ws.cancel()
    }

    /** It ended, because of [why]. */
    private fun end(why: LinkFail) {
        ended(why)
        ws?.cancel()
    }

    /** False when it already had. What is still to be read stays, so the last words are heard. */
    private fun ended(why: LinkFail): Boolean {
        val last = synchronized(this) {
            if (over) return false
            over = true
            stream.also { stream = null }
        }
        last?.end()
        val e = LinkException(why)
        opening.completeExceptionally(e)
        turns.close(e)
        return true
    }

    /** From now on [to] is the stream, or there is none: nothing of the one before gets into it. */
    private fun turn(to: LinkStream?) {
        val last = synchronized(this) {
            if (over) return
            stream.also { stream = to }
        }
        last?.end()
        turns.trySend(to)
    }

    override fun onOpen(webSocket: WebSocket, response: Response) {
        heard = System.nanoTime()
        opening.complete(webSocket)
    }

    override fun onMessage(webSocket: WebSocket, text: String) {
        heard = System.nanoTime()
        val o = LinkWire.parse(text.toByteArray()) ?: return
        when (o["t"].str) {
            "here" -> {
                val number = o["stream"].long?.takeIf { it in 0..0xffffffffL } ?: return end(LinkFail.Lost)
                turn(LinkStream(number.toInt(), webSocket::send, this::close))
            }
            "away" -> turn(null)
        }
    }

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        heard = System.nanoTime()
        val frame = Buffer().write(bytes)
        if (frame.size < LinkStream.HEAD) return end(LinkFail.Lost)
        val number = frame.readInt()
        val kind = frame.readByte()
        val to = synchronized(this) { stream }?.takeIf { it.number == number } ?: return
        when (kind) {
            // More than it may have on its way would fill the phone.
            LinkStream.DATA -> if (!to.came(frame)) end(LinkFail.Lost)
            LinkStream.TAKEN -> if (frame.size == 4L) to.taken(frame.readInt().toLong() and 0xffffffffL)
        }
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        ended(whyClosed(code))
        webSocket.close(1000, null)
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        ended(
            when {
                response == null -> if (opening.isCompleted) LinkFail.Lost else LinkFail.Unreachable
                response.code == 429 && pairing -> LinkFail.Tries
                response.code in 400..499 -> LinkFail.Busy
                else -> LinkFail.Unreachable
            },
        )
    }

    /** The server's codes, as its README has them. One that isn't there is as good as a broken connection. */
    private fun whyClosed(code: Int): LinkFail = when (code) {
        4004 -> LinkFail.NoCode
        4006 -> LinkFail.Unpaired
        4010 -> LinkFail.Outdated
        // Not in the protocol, another with this phone's key, too many messages, too big, no place left.
        4000, 4001, 4008, 4009, 4029 -> LinkFail.Busy
        // 4003, the computer closed the stream, and 4013, somebody was too slow, are of that kind too.
        else -> LinkFail.Lost
    }
}

/**
 * The bytes to and from the computer, from one `here` to its end. Each side has at most
 * [WINDOW] of them on their way, and says what it has taken, so a slow phone or a slow network
 * holds the other side up in place of filling the server.
 */
class LinkStream internal constructor(internal val number: Int, private val send: (ByteString) -> Boolean, private val hangUp: () -> Unit) {
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()

    /** What came and is not read yet. */
    private val unread = Buffer()

    /** How much was read since the computer was last told. */
    private var untold = 0L

    /** How much may be sent before the computer says that it took some. */
    private var may = WINDOW

    /** It ended there: the computer left or closed it, or the connection to the server is gone. */
    @Volatile internal var gone = false
        private set

    /** It ended here. */
    private var closed = false

    /** Ends with the stream, after what came before that is read. Waits for as long as that takes. */
    val input: InputStream = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 255
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            var tell = 0L
            val n = lock.withLock {
                while (unread.exhausted() && !gone && !closed) changed.await()
                if (closed) throw IOException("closed")
                if (unread.exhausted()) return -1
                unread.read(b, off, len).also {
                    untold += it
                    if (untold >= TELL_AT && !gone) {
                        tell = untold
                        untold = 0
                    }
                }
            }
            if (tell > 0) send(frame(TAKEN).writeInt(tell.toInt()).readByteString())
            return n
        }
    }

    /** Waits while the computer has not taken what was sent. */
    val output: OutputStream = object : OutputStream() {
        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var at = off
            while (at < off + len) {
                val n = lock.withLock {
                    while (may == 0L && !gone && !closed) changed.await()
                    if (gone || closed) throw IOException("closed")
                    minOf(may, CHUNK, (off + len - at).toLong()).toInt().also { may -= it }
                }
                if (!send(frame(DATA).write(b, at, n).readByteString())) throw IOException("closed")
                at += n
            }
        }
    }

    private fun frame(kind: Byte): Buffer = Buffer().writeInt(number).writeByte(kind.toInt())

    /** [data] came. False when it is more than may be on its way. */
    internal fun came(data: Buffer): Boolean = lock.withLock {
        if (unread.size + untold + data.size > WINDOW) return false
        unread.writeAll(data)
        changed.signalAll()
        true
    }

    /** The computer took [count] bytes. */
    internal fun taken(count: Long) = lock.withLock {
        may = minOf(WINDOW, may + count)
        changed.signalAll()
    }

    internal fun end() = lock.withLock {
        gone = true
        changed.signalAll()
    }

    /** Ends it from here, and that takes the connection to the server with it. One that has ended leaves that alone: the next stream comes over it. */
    fun close() {
        lock.withLock {
            closed = true
            changed.signalAll()
        }
        if (!gone) hangUp()
    }

    internal companion object {
        /** A frame's number and kind. */
        const val HEAD = 5L
        const val DATA: Byte = 2
        const val TAKEN: Byte = 4

        /** The most bytes in one frame. */
        const val CHUNK = 64L * 1024
        const val WINDOW = 1024L * 1024
        const val TELL_AT = 256L * 1024
    }
}
