package io.github.grapedjuice.ytmrs.link

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.abs

/** What taking an item in came to. */
enum class Taken {
    /** It is what this phone has now. */
    Yes,

    /** This phone's own value stands, by the kind's rule for the first sync. */
    Own,

    /** The phone can't use it: it keeps its own and does not send that back. */
    Unusable,

    /** Not now: it is asked for again the next time the computer connects. */
    Later,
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

    /**
     * There is something private in it: it is shared only with the computers it is switched on
     * for, and its ledger is kept with the secrets.
     */
    val secret: Boolean get() = false

    /** What there is can be read. A kind that is not ready is not shared, as nothing would look like all deleted. */
    val ready: Boolean get() = true

    /** Emits when an item may have changed from now on, whoever changed it. */
    val changes: Flow<Any?>

    /** Every item there is, by id, with a text that changes when its value does. */
    suspend fun items(): Map<String, String>

    /** Item [id] as it is sent, or null when it is gone. */
    suspend fun data(id: String): JsonElement?

    /** [items] of one message are about to be taken: what must be asked elsewhere first is asked here. It may take its time. */
    suspend fun prepare(items: List<SyncItem>) {}

    /**
     * Takes [data] in for [id] (null: delete it). With [first], both had one from before the
     * first sync, and the kind's rule picks. Items of one message come together, so what is
     * saved once for all of them can wait for [done].
     */
    suspend fun take(id: String, data: JsonElement?, first: Boolean): Taken

    /** All of a message's items are in. False when they could not be saved: then none was taken. */
    suspend fun done(): Boolean = true

    /**
     * Has what [items] says on the disk, with [stamp] beside it: only then is the ledger saved,
     * which says that it is here. Otherwise what a computer sent just before the app was gone would
     * look deleted at the next start, and go from the computer too. False when it could not be
     * saved. A kind that is saved as it changes needs nothing.
     */
    suspend fun keep(stamp: Long): Boolean = true

    /** Whether what was read at the start is at least as new as what was [keep]t with [stamp]. */
    suspend fun holds(stamp: Long): Boolean = true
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
    private val peers = CopyOnWriteArraySet<Peer>()

    /** The kinds there has been a look at since the start. */
    private val met = HashSet<String>()

    /** Those whose ledger is to be saved. */
    private val due = HashSet<String>()

    /** A connected computer: the names of the kinds it shares, and what sends it a message. */
    class Peer(val shares: Set<String>, val send: (JsonObject) -> Unit)

    /** [peer]'s session is up: it is told what there is of every kind it shares. */
    suspend fun join(peer: Peer) {
        peers += peer
        // It gets the whole list below: told of the changes too, it would ask for them twice.
        look(peer.shares, not = peer)
        for (k in kinds.values) {
            if (k.name in peer.shares) LinkWire.list(k.name, ledger.times(k.name, k.deletions)).forEach(peer.send)
        }
    }

    /** [peer]'s session is over: nothing more is taken from it, not even what is being prepared. From any thread. */
    fun leave(peer: Peer) {
        peers -= peer
    }

    /** Looks for changes made here since, in the kinds of these [names], and tells the computers. */
    suspend fun look(names: Set<String>) = look(names, not = null)

    private suspend fun look(names: Set<String>, not: Peer?) {
        val touched = HashSet<String>()
        for (k in kinds.values) {
            if (k.name !in names || !k.ready) continue
            // That there was nothing at the first look is worth remembering too.
            val fresh = k.name !in ledger
            val ids = look(k)
            if (ids.isEmpty() && !fresh) continue
            touched += k.name
            tell(k, ids, not)
        }
        keep(touched)
    }

    private suspend fun look(k: LinkKind): Set<String> {
        val values = k.items()
        if (k.name !in met) {
            if (!k.holds(ledger.stamp(k.name))) ledger.older(k.name, values)
            met += k.name
        }
        return ledger.look(k.name, values, now(), k.deletions)
    }

    /** Saves the ledger of the kinds [names], and of those it could not be saved for before: after what it says is here. */
    private suspend fun keep(names: Set<String>) {
        due += names
        if (due.isEmpty() || !due.toList().all { kinds.getValue(it).keep(ledger.stamped(it)) }) return
        save(due.toSet())
        due.clear()
    }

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
        val due = items.filter { (it.data != null || k.deletions) && ledger.takes(k.name, it.id, it.at, now(), gone = it.data == null) }
        if (due.isEmpty()) return
        k.prepare(due)
        // It may be gone by now, or no longer share this.
        if (peer !in peers) return
        // What is taken and what is noted of it go together.
        withContext(NonCancellable) { takeNow(peer, k, due) }
    }

    private suspend fun takeNow(peer: Peer, k: LinkKind, items: List<SyncItem>) {
        // Changes made here a moment ago count: they may be later than what came.
        val before = look(k)
        val settled = HashSet<String>()
        val unusable = HashSet<String>()
        val deleted = HashSet<String>()
        val came = LinkedHashMap<String, Long>()
        // Those the ledger does not know yet, which count for its limit.
        val new = HashSet<String>()
        var taken = 0
        for (item in items) {
            if (!ledger.takes(k.name, item.id, item.at, now(), gone = item.data == null, coming = new.size)) continue
            // Both had it from before they synced: settled here, with the time it is settled at.
            val first = item.data != null && ledger.unsettled(k.name, item.id, item.at)
            val what = k.take(item.id, item.data, first)
            if (what == Taken.Later) continue
            if (what == Taken.Yes) taken++
            if (item.data == null) deleted += item.id else deleted -= item.id
            // One that can't be used is known about, so it is not asked for again, but nothing is settled.
            if (what == Taken.Unusable) unusable += item.id else if (first) settled += item.id
            came[item.id] = if (first && what != Taken.Unusable) now() else item.at
            if (!ledger.knows(k.name, item.id)) new += item.id
        }
        if (taken > 0 && !k.done()) {
            // Not saved, and not noted either: it is asked for again the next time.
            if (before.isNotEmpty()) keep(setOf(k.name))
            tell(k, before)
            return
        }
        // What is here now, with the times as they came: neither side takes it for a change made here.
        val values = k.items()
        for ((id, at) in came) {
            val value = values[id]
            // One that came and is not here all the same was not deleted.
            if (value == null && id !in deleted) {
                unusable += id
                ledger.bad(k.name, id, at, now())
            } else {
                ledger.put(k.name, id, value, at, now())
            }
        }
        // Taking one can change another (a list's order, with a new item in it): that is a change made here.
        val more = look(k)
        keep(setOf(k.name))
        tell(k, before + settled + more)
        tell(k, came.keys - settled - unusable, not = peer)
    }
}
