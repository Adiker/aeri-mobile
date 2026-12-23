package io.github.grapedjuice.ytmrs.link

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs

/** What taking an item in came to. */
enum class Taken {
    /** It is what this phone has now. */
    Yes,

    /** This phone's own value stands, by the kind's rule for the first sync. */
    Own,

    /** The phone can't use it: it keeps its own and does not send that back. */
    Unusable,
}

/**
 * One kind of thing that syncs. The app has one for each: the sound's settings, hidden songs
 * and artists, sources, themes. Its calls come one at a time, off the main thread.
 */
interface LinkKind {
    /** Its name on the wire, which is also the capability's. */
    val name: String

    /** Whether something deleted on one side goes on the other. */
    val deletions: Boolean

    /**
     * Whether the two sides' values can differ for an item both had before they first synced, so
     * that one must be picked ([take] with `first`).
     */
    val settles: Boolean

    /** Its ledger holds something private, so it is kept with the secrets. */
    val secret: Boolean get() = false

    /** Emits when an item may have changed, whoever changed it. */
    val changes: Flow<Any?>

    /** Every item there is, by id, with a text that changes when its value does. */
    suspend fun items(): Map<String, String>

    /** Item [id] as it is sent, or null when it is gone. */
    suspend fun data(id: String): JsonElement?

    /**
     * Takes [data] in for [id] (null: delete it). With [first], both had one from before the
     * first sync, and the kind's rule picks. Items of one message come together, so what is
     * saved once for all of them can wait for [done].
     */
    suspend fun take(id: String, data: JsonElement?, first: Boolean): Taken

    /** All of a message's items are in. */
    suspend fun done(taken: Int) {}
}

/**
 * Keeps [kinds] the same here and on the computers connected now, item by item: the later change
 * wins. Each side says when its items last changed, asks for what is newer on the other, and
 * sends what it is asked for. What one computer brings, the others hear of too. Call it from one
 * coroutine at a time.
 */
class LinkSync(
    private val ledger: LinkLedger,
    kinds: List<LinkKind>,
    private val now: () -> Long,
    /** The ledger changed: [LinkKind.name]s to save. */
    private val save: (Set<String>) -> Unit,
) {
    private val kinds = kinds.associateBy { it.name }
    private val peers = LinkedHashSet<Peer>()

    /** A connected computer: the names of the kinds it shares, and what sends it a message. */
    class Peer(val shares: Set<String>, val send: (JsonObject) -> Unit)

    /** [peer]'s session is up: it is told what there is of every kind it shares. */
    suspend fun join(peer: Peer) {
        peers += peer
        look(peer.shares)
        for (k in kinds.values) {
            if (k.name in peer.shares) LinkWire.list(k.name, ledger.times(k.name, k.deletions)).forEach(peer.send)
        }
    }

    fun leave(peer: Peer) {
        peers -= peer
    }

    /** Looks for changes made here since, in the kinds of these [names], and tells the computers. */
    suspend fun look(names: Set<String>) {
        val touched = HashSet<String>()
        for (k in kinds.values) {
            if (k.name !in names) continue
            val ids = look(k)
            if (ids.isEmpty()) continue
            touched += k.name
            tell(k, ids)
        }
        if (touched.isNotEmpty()) save(touched)
    }

    private suspend fun look(k: LinkKind): Set<String> = ledger.look(k.name, k.items(), now(), k.deletions)

    private fun tell(k: LinkKind, ids: Set<String>, not: Peer? = null) {
        val to = peers.filter { it !== not && k.name in it.shares }
        if (to.isEmpty()) return
        val times = ledger.times(k.name, k.deletions, ids)
        if (times.isEmpty()) return
        val messages = LinkWire.list(k.name, times)
        for (p in to) messages.forEach(p.send)
    }

    /** Handles [m] from [peer] when it is about syncing; a kind it does not share is left alone. */
    suspend fun hear(peer: Peer, m: LinkIn) {
        when (m) {
            is LinkIn.Items -> {
                val k = shared(peer, m.kind) ?: return
                val ids = ledger.wanted(k.name, m.times, now(), k.deletions, k.settles)
                if (ids.isNotEmpty()) LinkWire.get(k.name, ids).forEach(peer.send)
            }
            is LinkIn.Get -> {
                val k = shared(peer, m.kind) ?: return
                val items = ledger.times(k.name, k.deletions, m.ids.toSet()).map { (id, at) ->
                    // One gone since the last look goes as deleted, where that is said at all.
                    SyncItem(id, abs(at), if (at < 0) null else k.data(id))
                }
                LinkWire.put(k.name, if (k.deletions) items else items.filter { it.data != null }).forEach(peer.send)
            }
            is LinkIn.Put -> take(peer, shared(peer, m.kind) ?: return, m.items)
            else -> {}
        }
    }

    private fun shared(peer: Peer, kind: String): LinkKind? = kinds[kind]?.takeIf { kind in peer.shares }

    private suspend fun take(peer: Peer, k: LinkKind, items: List<SyncItem>) {
        // Changes made here a moment ago count: they may be later than what came.
        val before = look(k)
        val settled = HashSet<String>()
        val unusable = HashSet<String>()
        val came = LinkedHashMap<String, Long>()
        var taken = 0
        for (item in items) {
            if (item.data == null && !k.deletions) continue
            if (!ledger.takes(k.name, item.id, item.at, now())) continue
            // Both had it from before they synced: settled here, with the time it is settled at.
            val first = item.data != null && ledger.unsettled(k.name, item.id, item.at)
            val what = k.take(item.id, item.data, first)
            if (what == Taken.Yes) taken++
            // One that can't be used is known about, so it is not asked for again, but nothing is settled.
            if (what == Taken.Unusable) unusable += item.id else if (first) settled += item.id
            came[item.id] = if (first && what != Taken.Unusable) now() else item.at
        }
        if (taken > 0) k.done(taken)
        // What is here now, with the times as they came: neither side takes it for a change made here.
        val values = k.items()
        for ((id, at) in came) {
            val value = values[id]
            if (value == null && id in unusable) ledger.bad(k.name, id, at, now()) else ledger.put(k.name, id, value, at, now())
        }
        // Taking one can change another (a list's order, with a new item in it): that is a change made here.
        val more = look(k)
        save(setOf(k.name))
        tell(k, before + settled + more)
        tell(k, came.keys - settled - unusable, not = peer)
    }
}
