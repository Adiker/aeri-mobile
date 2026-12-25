package io.github.grapedjuice.ytmrs.link

import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Aeri's server and one computer's connection to it, written from the server's description, in
 * the place of a network. [computer] has each stream on a thread of its own.
 */
class FakeServer(private val computer: (Stream) -> Unit) : WebSocket.Factory {
    /** Whether the computer is connected as a phone comes. */
    @Volatile var here = true

    /** Turns phones away: an HTTP status, or a code to close with. */
    @Volatile var refuses: Int? = null

    /** Whether it answers a ping. */
    @Volatile var answers = true

    /** The phones' connections, oldest first. */
    val phones = LinkedBlockingQueue<Phone>()

    /** What a phone did that the server would end its connection for. */
    val problems = LinkedBlockingQueue<String>()

    @Volatile private var last = 0

    fun phone(): Phone = checkNotNull(phones.poll(10, TimeUnit.SECONDS)) { "no phone came" }

    override fun newWebSocket(request: Request, listener: WebSocketListener): WebSocket = Phone(request, listener).also {
        phones += it
        it.come()
    }

    inner class Phone(private val request: Request, private val listener: WebSocketListener) : WebSocket {
        // As the real one does, one after another and on a thread of its own.
        private val events = Executors.newSingleThreadExecutor { r -> Thread(r).apply { isDaemon = true } }

        @Volatile var stream: Stream? = null
            private set
        @Volatile var over = false
            private set
        val pings = Semaphore(0)

        internal fun come() = events.execute {
            val no = refuses
            if (no != null && no < 1000) return@execute listener.onFailure(this, IOException("refused"), response(no))
            listener.onOpen(this, response(101))
            when {
                no != null -> end(no)
                here -> here()
                else -> away()
            }
        }

        private fun response(code: Int) = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("").build()

        fun here() {
            stream?.end()
            val s = Stream(this, ++last)
            stream = s
            text("""{"t":"here","stream":${s.number}}""")
            thread(isDaemon = true) { computer(s) }
        }

        fun away() {
            stream?.end()
            stream = null
            text("""{"t":"away"}""")
        }

        /** Closes it with [code], after all that was sent before. */
        fun end(code: Int) {
            stream?.end()
            events.execute { listener.onClosing(this, code, "") }
        }

        fun text(text: String) = events.execute { if (!over) listener.onMessage(this, text) }

        fun frame(number: Int, kind: Int, data: ByteArray) = events.execute {
            if (!over) listener.onMessage(this, ByteBuffer.allocate(5 + data.size).putInt(number).put(kind.toByte()).put(data).array().toByteString())
        }

        override fun send(text: String): Boolean {
            if (text == "ping") pings.release() else problems += "a text: $text"
            if (text == "ping" && answers) this.text("pong")
            return !over
        }

        override fun send(bytes: ByteString): Boolean {
            val b = bytes.asByteBuffer()
            val number = b.getInt()
            val kind = b.get().toInt()
            val data = ByteArray(b.remaining()).also(b::get)
            if (kind != 2 && kind != 4 || data.isEmpty() || data.size > CHUNK) problems += "a frame of kind $kind with ${data.size} bytes"
            stream?.takeIf { it.number == number }?.let { if (kind == 2) it.came(data) else it.taken(ByteBuffer.wrap(data).getInt()) }
            return !over
        }

        override fun close(code: Int, reason: String?): Boolean {
            over = true
            stream?.end()
            return true
        }

        override fun cancel() {
            close(1006, null)
        }

        override fun queueSize(): Long = 0
        override fun request(): Request = request
    }

    /** The computer's end of a stream. */
    inner class Stream(private val phone: Phone, val number: Int) {
        private val unread = LinkedBlockingQueue<ByteArray>()

        /** How much the computer may send before the phone says that it took some, and the phone before the computer does. */
        private val may = Semaphore(WINDOW)
        private var theirs = WINDOW
        private var untold = 0
        @Volatile private var over = false

        val input: InputStream = object : InputStream() {
            private var now = ByteArray(0)
            private var at = 0

            override fun read(): Int {
                while (at == now.size) {
                    now = unread.take()
                    at = 0
                    // The end stays the end.
                    if (now.isEmpty()) return (-1).also { unread += now }
                    tell(now.size)
                }
                return now[at++].toInt() and 255
            }
        }

        val output: OutputStream = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                for (from in off until off + len step CHUNK) {
                    val n = minOf(CHUNK, off + len - from)
                    if (!may.tryAcquire(n, 10, TimeUnit.SECONDS)) throw IOException("the phone takes nothing")
                    if (over) throw IOException("closed")
                    phone.frame(number, 2, b.copyOfRange(from, from + n))
                }
            }
        }

        private fun tell(size: Int) {
            untold += size
            if (untold < TELL_AT) return
            synchronized(this) { theirs += untold }
            phone.frame(number, 4, ByteBuffer.allocate(4).putInt(untold).array())
            untold = 0
        }

        internal fun came(data: ByteArray) {
            synchronized(this) { theirs -= data.size }
            if (theirs < 0) problems += "more than the window"
            unread += data
        }

        internal fun taken(count: Int) = may.release(count)

        internal fun end() {
            over = true
            unread += ByteArray(0)
        }

        fun close() {
            if (!over) phone.end(4003)
        }
    }

    companion object {
        const val CHUNK = 65_536
        const val WINDOW = 1_048_576
        private const val TELL_AT = 262_144
    }
}
