package io.github.grapedjuice.ytmrs.link

import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.bool
import io.github.grapedjuice.ytmrs.innertube.double
import io.github.grapedjuice.ytmrs.innertube.items
import io.github.grapedjuice.ytmrs.innertube.long
import io.github.grapedjuice.ytmrs.innertube.shown
import io.github.grapedjuice.ytmrs.innertube.str
import io.github.grapedjuice.ytmrs.jam.JamWire
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the two apps can do together; a feature is used only when both list it. */
object LinkCaps {
    const val REMOTE = "remote"
    const val PLAY = "play"

    /** The computer may ask for its music to go on here ([LinkIn.Come]). */
    const val COME = "come"

    /** The phone counts by [LinkState.speed]. The computer puts one that does not right again and again. */
    const val SPEED = "speed"

    // What syncs: the name of each is its kind's as well.
    const val SOUND = "sound"
    const val HIDDEN = "hidden"
    const val SOURCES = "sources"
    const val THEMES = "themes"
}

/** Who a side says it is, first thing in a session. */
data class LinkHello(val app: String, val version: String, val name: String, val now: Long, val caps: Set<String>)

enum class LinkRepeat(val wire: String) {
    Off("off"), All("all"), One("one");

    companion object {
        fun of(wire: String?): LinkRepeat = entries.firstOrNull { it.wire == wire } ?: Off
    }
}

/** What the computer plays, as it says. [pos] is where it was when it was sent. */
data class LinkState(
    val track: Track? = null,
    /** The song's place in the whole queue, and how many songs that has. */
    val index: Int = 0,
    val count: Int = 0,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val pos: Long = 0,
    /** 0 when it is not known. */
    val dur: Long = 0,
    val liked: Boolean = false,
    val disliked: Boolean = false,
    val repeat: LinkRepeat = LinkRepeat.Off,
    val shuffle: Boolean = false,
    /** 0 to 1. */
    val volume: Float = 1f,
    /** It is in a jam, as its host or a guest. */
    val jam: Boolean = false,
    /** Changes whenever the queue does. */
    val queue: Long = 0,
    /** The last command it has dealt with. */
    val cmd: Long = 0,
    /** How fast it plays. An older computer does not say, and puts the phone right instead. */
    val speed: Float = 1f,
)

/** What the phone asks the computer to do. */
sealed interface LinkCmd {
    data object Play : LinkCmd
    data object Pause : LinkCmd
    data object Next : LinkCmd
    data object Prev : LinkCmd
    data object Shuffle : LinkCmd
    data class Seek(val pos: Long) : LinkCmd
    data class Volume(val value: Float) : LinkCmd
    data class Like(val on: Boolean) : LinkCmd
    data class Dislike(val on: Boolean) : LinkCmd
    data class Repeat(val mode: LinkRepeat) : LinkCmd
    /** [index] counts in the whole queue; [id] is the song expected there. */
    data class Jump(val index: Int, val id: String) : LinkCmd
    data class Remove(val index: Int, val id: String) : LinkCmd
    /** [to] is the song's place once it has moved. */
    data class Move(val from: Int, val to: Int, val id: String) : LinkCmd
    data class Add(val track: Track, val next: Boolean) : LinkCmd
}

/** A queue handed over, in the order it plays. */
data class LinkQueue(
    val items: List<Track>,
    /** The song to play, within [items]. */
    val index: Int,
    val pos: Long,
    val playing: Boolean,
    val repeat: LinkRepeat = LinkRepeat.Off,
    /** When it is shuffled: the songs' ids in the order they had before. */
    val order: List<String>? = null,
    /** What it is played from, to show. */
    val title: String? = null,
)

/** One thing that syncs, in a [LinkIn.Put]. [data] is null when it was deleted. */
data class SyncItem(val id: String, val at: Long, val data: JsonElement?)

/** A message from the computer. */
sealed interface LinkIn {
    data class Hello(val hello: LinkHello) : LinkIn
    data class State(val state: LinkState) : LinkIn
    data class Tick(val pos: Long) : LinkIn
    /** Part of the queue: each song it could read, with its place in the whole queue. */
    data class Queue(val version: Long, val items: List<Pair<Int, Track>>) : LinkIn
    data class Ok(val n: Long) : LinkIn
    data class No(val n: Long?, val code: String) : LinkIn
    /** The answer to a `take` numbered [re]. */
    data class Give(val re: Long, val queue: LinkQueue) : LinkIn
    /** The phone was picked there: what the computer plays is to go on here. */
    data object Come : LinkIn
    /** What it has of [kind]: when each last changed, negative for one deleted then. */
    data class Items(val kind: String, val times: Map<String, Long>) : LinkIn
    data class Get(val kind: String, val ids: List<String>) : LinkIn
    data class Put(val kind: String, val items: List<SyncItem>) : LinkIn
    data object Ping : LinkIn
}

/**
 * The messages: JSON objects with a `t`, each with its length in front (4 bytes, big-endian).
 * Fields the phone doesn't know are left alone, and so are messages it doesn't know.
 */
object LinkWire {
    /** What each side sends first; the 1 is the handshake's version. */
    internal val MAGIC = "AERI".toByteArray() + 1

    /** The version in the handshake's messages. */
    internal const val VERSION = 1L

    /** The largest message before the keys are made, and after. */
    const val PLAIN_MAX = 4 * 1024
    const val MAX = 1024 * 1024

    /** How much of a queue goes across: so many songs before the one playing, and after it. */
    const val BEFORE = 50
    const val AFTER = 500

    /** The most ids in one `list` or `get`. */
    const val IDS = 5000

    private const val NAME_MAX = 40
    private const val TITLE_MAX = 200

    /** [o] with its length in front. */
    internal fun frame(o: JsonObject): ByteArray {
        val text = o.toString().toByteArray()
        val out = ByteArray(4 + text.size)
        for (i in 0 until 4) out[i] = (text.size ushr (24 - 8 * i)).toByte()
        text.copyInto(out, 4)
        return out
    }

    /** The object in [text], or null when it is anything else. */
    internal fun parse(text: ByteArray): JsonObject? = try {
        Json.parseToJsonElement(text.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: CharacterCodingException) {
        null
    }

    /** A device's name as it is shown: one line that leaves the text around it as it is, not endless, and never empty. */
    fun name(text: String?, otherwise: String): String = shown(text.orEmpty(), NAME_MAX).ifEmpty { otherwise }

    // ------------------------------------------------------------------ outgoing

    private fun message(t: String, fill: JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
        put("t", t)
        fill()
    }

    fun hello(h: LinkHello): JsonObject = message("hello") {
        put("app", h.app)
        put("ver", h.version)
        put("name", h.name)
        put("now", h.now)
        put("caps", JsonArray(h.caps.map(::JsonPrimitive)))
    }

    val ping: JsonObject = message("ping")

    /** Asks for the queue. */
    val queue: JsonObject = message("queue")

    fun cmd(n: Long, cmd: LinkCmd): JsonObject = message("cmd") {
        put("n", n)
        when (cmd) {
            LinkCmd.Play -> put("k", "play")
            LinkCmd.Pause -> put("k", "pause")
            LinkCmd.Next -> put("k", "next")
            LinkCmd.Prev -> put("k", "prev")
            LinkCmd.Shuffle -> put("k", "shuffle")
            is LinkCmd.Seek -> {
                put("k", "seek")
                put("pos", cmd.pos.coerceAtLeast(0))
            }
            is LinkCmd.Volume -> {
                put("k", "volume")
                // To a hundredth, as a decimal: a float's own digits would go on past it.
                put("value", Math.round(cmd.value.coerceIn(0f, 1f) * 100) / 100.0)
            }
            is LinkCmd.Like -> {
                put("k", "like")
                put("value", cmd.on)
            }
            is LinkCmd.Dislike -> {
                put("k", "dislike")
                put("value", cmd.on)
            }
            is LinkCmd.Repeat -> {
                put("k", "repeat")
                put("value", cmd.mode.wire)
            }
            is LinkCmd.Jump -> {
                put("k", "jump")
                put("index", cmd.index)
                put("id", cmd.id)
            }
            is LinkCmd.Remove -> {
                put("k", "remove")
                put("index", cmd.index)
                put("id", cmd.id)
            }
            is LinkCmd.Move -> {
                put("k", "move")
                put("from", cmd.from)
                put("to", cmd.to)
                put("id", cmd.id)
            }
            is LinkCmd.Add -> {
                put("k", "add")
                put("track", JamWire.encodeTrack(cmd.track))
                put("next", cmd.next)
            }
        }
    }

    /** Asks for what the computer plays, to play it here. */
    fun take(n: Long): JsonObject = message("take") { put("n", n) }

    /** The answer to [LinkIn.Come] when the music can't: it stays there. */
    val stay: JsonObject = message("stay")

    /**
     * Hands [q] over, cut to what goes across ([window]). Songs that are not on YouTube stay
     * here; null when the one to play is such a song, or there is none.
     */
    fun give(n: Long, q: LinkQueue): JsonObject? {
        var w = window(q) ?: return null
        while (true) {
            val m = giveOf(n, w)
            if (m.toString().toByteArray().size <= MAX) return m
            // Songs with very long texts: fewer of them, from the end.
            val keep = w.index + 1 + (w.items.size - w.index - 1) / 2
            if (keep >= w.items.size) return null
            w = window(w.copy(items = w.items.take(keep))) ?: return null
        }
    }

    private fun giveOf(n: Long, q: LinkQueue): JsonObject = message("give") {
        put("n", n)
        put("items", JsonArray(q.items.map(JamWire::encodeTrack)))
        put("index", q.index)
        put("pos", q.pos.coerceAtLeast(0))
        put("playing", q.playing)
        put("repeat", q.repeat.wire)
        q.order?.let { put("order", JsonArray(it.map(::JsonPrimitive))) }
        q.title?.let { put("title", it) }
    }

    /** The part of [q] that goes across: [BEFORE] songs before the one to play and [AFTER] after it, those on YouTube only. */
    internal fun window(q: LinkQueue): LinkQueue? {
        val playing = q.items.getOrNull(q.index)?.takeIf { JamWire.isVideoId(it.id) } ?: return null
        val before = q.items.subList((q.index - BEFORE).coerceAtLeast(0), q.index).filter { JamWire.isVideoId(it.id) }
        val after = q.items.subList(q.index + 1, minOf(q.index + 1 + AFTER, q.items.size)).filter { JamWire.isVideoId(it.id) }
        val items = before + playing + after
        // As many of each id as there are among the songs: one can be queued twice.
        val left = items.groupingBy { it.id }.eachCount().toMutableMap()
        val order = q.order?.filter { id ->
            val n = left[id] ?: 0
            left[id] = n - 1
            n > 0
        }
        return q.copy(items = items, index = before.size, order = order)
    }

    /** What there is of [kind], in as many messages as it takes. */
    fun list(kind: String, times: Map<String, Long>): List<JsonObject> =
        (if (times.isEmpty()) listOf(emptyList()) else times.entries.chunked(IDS)).map { part ->
            message("list") {
                put("kind", kind)
                put("items", JsonObject(part.associate { it.key to JsonPrimitive(it.value) }))
            }
        }

    fun get(kind: String, ids: List<String>): List<JsonObject> = ids.chunked(IDS).map { part ->
        message("get") {
            put("kind", kind)
            put("ids", JsonArray(part.map(::JsonPrimitive)))
        }
    }

    /** [items] of [kind], in messages that each stay within [MAX]. One too big on its own is left out. */
    fun put(kind: String, items: List<SyncItem>): List<JsonObject> {
        val out = ArrayList<JsonObject>()
        var part = ArrayList<JsonElement>()
        var size = 0
        fun flush() {
            if (part.isEmpty()) return
            val these = JsonArray(part)
            out += message("put") {
                put("kind", kind)
                put("items", these)
            }
            part = ArrayList()
            size = 0
        }
        for (item in items) {
            val o = buildJsonObject {
                put("id", item.id)
                put("at", item.at)
                if (item.data == null) put("del", true) else put("data", item.data)
            }
            val bytes = o.toString().toByteArray().size + 1
            if (bytes > MAX - ROOM) continue
            if (size + bytes > MAX - ROOM) flush()
            part += o
            size += bytes
        }
        flush()
        return out
    }

    /** What a `put` has around its items, with room to spare. */
    private const val ROOM = 256

    // ------------------------------------------------------------------ incoming

    /** A message in a session; null for one the phone has no use for (newer than it, or with a wrong field). */
    fun read(o: JsonObject): LinkIn? = when (o["t"].str) {
        "hello" -> LinkIn.Hello(
            LinkHello(
                app = o["app"].str.orEmpty(),
                version = o["ver"].str.orEmpty(),
                name = o["name"].str.orEmpty(),
                now = o["now"].long ?: 0,
                caps = o["caps"].items.mapNotNull { it.str }.toSet(),
            ),
        )
        "state" -> state(o)?.let { LinkIn.State(it) }
        "tick" -> o["pos"].long?.takeIf { it >= 0 }?.let { LinkIn.Tick(it) }
        "queue" -> {
            val first = o["first"].index
            val version = o["queue"].long
            val songs = o["items"] as? JsonArray
            if (first == null || version == null || songs == null) null
            else LinkIn.Queue(version, songs.mapIndexedNotNull { i, t -> JamWire.decodeTrack(t)?.let { first + i to it } })
        }
        "ok" -> o["n"].long?.let { LinkIn.Ok(it) }
        "come" -> LinkIn.Come
        "no" -> LinkIn.No(o["n"].long, o["code"].str.orEmpty())
        "give" -> give(o)
        "list" -> {
            val kind = o["kind"].str
            val times = o["items"] as? JsonObject
            if (kind == null || times == null) null else LinkIn.Items(kind, times.mapNotNull { (id, at) -> at.long?.let { id to it } }.toMap())
        }
        "get" -> o["kind"].str?.let { kind -> LinkIn.Get(kind, o["ids"].items.mapNotNull { it.str }.take(IDS)) }
        "put" -> o["kind"].str?.let { kind -> LinkIn.Put(kind, o["items"].items.mapNotNull(::item)) }
        "ping" -> LinkIn.Ping
        else -> null
    }

    private val JsonElement?.index: Int? get() = long?.takeIf { it in 0..Int.MAX_VALUE }?.toInt()

    private fun state(o: JsonObject): LinkState? = LinkState(
        track = JamWire.decodeTrack(o["track"]),
        index = o["index"].index ?: 0,
        count = o["count"].index ?: 0,
        playing = o["playing"].bool ?: return null,
        loading = o["loading"].bool ?: false,
        pos = o["pos"].long?.coerceAtLeast(0) ?: 0,
        dur = o["dur"].long?.coerceAtLeast(0) ?: 0,
        liked = o["liked"].bool ?: false,
        disliked = o["disliked"].bool ?: false,
        repeat = LinkRepeat.of(o["repeat"].str),
        shuffle = o["shuffle"].bool ?: false,
        volume = o["volume"].double?.toFloat()?.coerceIn(0f, 1f) ?: 1f,
        jam = o["jam"].str != null,
        queue = o["queue"].long ?: 0,
        cmd = o["cmd"].long ?: 0,
        speed = o["speed"].double?.toFloat()?.takeIf { it in 0.1f..10f } ?: 1f,
    )

    private fun give(o: JsonObject): LinkIn.Give? {
        val re = o["re"].long ?: return null
        val all = (o["items"] as? JsonArray ?: return null).take(BEFORE + AFTER + 1).map(JamWire::decodeTrack)
        val at = o["index"].index ?: return null
        if (all.getOrNull(at) == null) return null
        // A song it can't read is left out, and the one to play keeps its place among the rest.
        return LinkIn.Give(
            re,
            LinkQueue(
                items = all.filterNotNull(),
                index = all.subList(0, at).count { it != null },
                pos = o["pos"].long?.coerceAtLeast(0) ?: 0,
                playing = o["playing"].bool ?: false,
                repeat = LinkRepeat.of(o["repeat"].str),
                order = (o["order"] as? JsonArray)?.mapNotNull { it.str },
                title = o["title"].str?.let { shown(it, TITLE_MAX) }?.ifEmpty { null },
            ),
        )
    }

    private fun item(e: JsonElement): SyncItem? {
        val o = e as? JsonObject ?: return null
        val at = o["at"].long?.takeIf { it >= 0 } ?: return null
        val deleted = o["del"].bool ?: false
        val data = o["data"]
        if (!deleted && data == null) return null
        return SyncItem(o["id"].str ?: return null, at, if (deleted) null else data)
    }
}
