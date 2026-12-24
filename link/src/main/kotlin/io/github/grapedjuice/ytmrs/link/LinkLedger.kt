package io.github.grapedjuice.ytmrs.link

import io.github.grapedjuice.ytmrs.innertube.bool
import io.github.grapedjuice.ytmrs.innertube.get
import io.github.grapedjuice.ytmrs.innertube.long
import io.github.grapedjuice.ytmrs.innertube.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.security.MessageDigest

/**
 * When each thing that syncs last changed here, without the rest of the app having to know:
 * every item's value is kept as a hash, and one that differs at the next look changed now. The
 * hash is only ever compared with this app's own.
 */
class LinkLedger(saved: JsonElement? = null) {
    /**
     * [at] 0 is from before the ledger. A [gone] one was deleted then. A [bad] one never was
     * here: the other side's could not be used, and is only asked for again once it changes.
     */
    private class Mark(val hash: String?, val at: Long, val gone: Boolean, val bad: Boolean = false)

    private val kinds = HashMap<String, MutableMap<String, Mark>>()

    /** How often each kind was saved ([stamped]). */
    private val stamps = HashMap<String, Long>()

    init {
        saved[STAMPS].let { it as? JsonObject }?.forEach { (kind, n) -> n.long?.let { stamps[kind] = it } }
        (saved as? JsonObject)?.forEach { (kind, marks) ->
            if (marks is JsonObject && kind != STAMPS) kinds[kind] = marks.mapNotNullTo(ArrayList()) { (id, m) -> mark(m)?.let { id to it } }.toMap(LinkedHashMap())
        }
    }

    private fun mark(m: JsonElement): Mark? {
        val gone = m["del"].bool ?: false
        val bad = m["bad"].bool ?: false
        val hash = m["h"].str
        return if (gone || bad || hash != null) Mark(hash.takeIf { !gone && !bad }, (m["at"].long ?: 0).coerceAtLeast(0), gone, bad) else null
    }

    /**
     * The number of the last save of [kind]. The settings it speaks of hold the same one and are
     * saved first ([LinkKind.keep]), so that a start knows which of the two is newer.
     */
    fun stamp(kind: String): Long = stamps[kind] ?: 0

    /** [kind] is about to be saved: its next number. */
    fun stamped(kind: String): Long = (stamp(kind) + 1).also { stamps[kind] = it }

    /**
     * What there is of [kind] ([values], as [look] has them) is older than what this says: the app
     * was gone before it was saved, or the settings were lost. Nobody changed what is different,
     * nor deleted what is missing. A computer that has it gave it or was given it: with the time 0,
     * its own is the later one, and what is missing is new here.
     */
    fun older(kind: String, values: Map<String, String>) {
        val marks = kinds[kind] ?: return
        marks.entries.removeAll { (id, m) -> !m.gone && !m.bad && id !in values }
        for ((id, value) in values) {
            val hash = hash(value)
            if (marks[id]?.hash != hash) marks[id] = Mark(hash, 0, gone = false)
        }
    }

    /** Whether there has been a look at [kind]. */
    operator fun contains(kind: String): Boolean = kind in kinds

    /** Whether anything is known of item [id]. */
    fun knows(kind: String, id: String): Boolean = kinds[kind]?.containsKey(id) == true

    /**
     * Looks at [values] (each item of [kind] with a text that differs when its value does): a new
     * or changed one gets the time [now], and so does one that is gone, but never one before what
     * it takes the place of ([after]). The first look at a kind gives them all 0, as nobody
     * knows. The ids that changed come back. A deletion the other side is told of ([deletions])
     * is forgotten after [FORGET_MS]; one it is not keeps the other's copy from coming back, for
     * good.
     */
    fun look(kind: String, values: Map<String, String>, now: Long, deletions: Boolean): Set<String> {
        val first = kind !in kinds
        val marks = kinds.getOrPut(kind) { LinkedHashMap() }
        val changed = LinkedHashSet<String>()
        for ((id, value) in values) {
            val hash = hash(value)
            val was = marks[id]
            if (was?.hash == hash) continue
            marks[id] = Mark(hash, if (first) 0 else after(was, now), gone = false)
            changed += id
        }
        for ((id, m) in marks.entries.toList()) {
            if (id in values) continue
            if (!m.gone && !m.bad) {
                marks[id] = Mark(null, after(m, now), gone = true)
                changed += id
            } else if (m.gone && deletions && now - m.at > FORGET_MS) {
                marks -= id
            }
        }
        return changed
    }

    /**
     * When something that was as [was] says changed, if that is [now]. What it was can have a later
     * time: from a computer whose clock is ahead (as far as [sane] lets it), or from before this
     * phone's clock was set back. With the plain time, the older value would win and come back.
     * One further ahead is only known here, from when this phone's clock was wrong: a computer
     * noted its own now for it. The plain time is after that, and before what changes there next.
     */
    private fun after(was: Mark?, now: Long): Long = if (was == null || was.at > now + AHEAD_MS) now else maxOf(now, was.at + 1)

    /** The times of [ids] (all when null) as they are sent: negative for a deletion. Without [deletions], deleted ones are left out. */
    fun times(kind: String, deletions: Boolean, ids: Set<String>? = null): Map<String, Long> =
        kinds[kind].orEmpty().filter { (id, m) -> (ids == null || id in ids) && !m.bad && (deletions || !m.gone) }.mapValues { (_, m) -> if (m.gone) -m.at else m.at }

    /**
     * Which of the other side's [times] to ask for: what is newer there, or not here at all as
     * long as there is room ([MAX_ITEMS]). With [settle], also what is from before on both sides,
     * for the kind's own rule.
     */
    fun wanted(kind: String, times: Map<String, Long>, now: Long, deletions: Boolean, settle: Boolean): List<String> {
        val marks = kinds[kind].orEmpty()
        var room = MAX_ITEMS - marks.size
        return times.filter { (id, signed) ->
            val gone = signed < 0
            val at = sane(if (gone) -signed else signed, now)
            val mine = marks[id]
            when {
                gone && !deletions -> false
                mine == null -> !gone && room-- > 0
                mine.bad -> !gone && at > mine.at
                at == 0L && mine.at == 0L -> settle
                else -> at > mine.at
            }
        }.keys.toList()
    }

    /**
     * Whether an item from the other side with the time [at] is (still) to be taken: one that is
     * [gone] there only if it ever was here, a new one only if there is room for it beside the
     * [coming] ones that are taken with it.
     */
    fun takes(kind: String, id: String, at: Long, now: Long, gone: Boolean, coming: Int = 0): Boolean {
        val marks = kinds[kind].orEmpty()
        val mine = marks[id] ?: return !gone && marks.size + coming < MAX_ITEMS
        if (gone && mine.bad) return false
        val theirs = sane(at, now)
        return theirs > mine.at || (theirs == 0L && mine.at == 0L && !mine.bad)
    }

    /** Whether both sides have [id] from before the ledgers: the kind's rule decides then. */
    fun unsettled(kind: String, id: String, at: Long): Boolean = at == 0L && kinds[kind]?.get(id)?.let { it.at == 0L && !it.gone } == true

    /** Item [id] is now [value] (null: deleted) as of [at]: a change taken in is not one made here. */
    fun put(kind: String, id: String, value: String?, at: Long, now: Long) {
        kinds.getOrPut(kind) { LinkedHashMap() }[id] = Mark(value?.let(::hash), sane(at, now), value == null)
    }

    /** The other side's [id] as of [at] can't be used here, where there is none. */
    fun bad(kind: String, id: String, at: Long, now: Long) {
        kinds.getOrPut(kind) { LinkedHashMap() }[id] = Mark(null, sane(at, now), gone = false, bad = true)
    }

    /** What to keep of [kind], or of all but [without]. */
    fun save(kind: String): JsonObject = marks(kinds[kind].orEmpty())

    fun save(without: Set<String>): JsonObject = JsonObject(
        kinds.filterKeys { it !in without }.mapValues { marks(it.value) } +
            (STAMPS to JsonObject(stamps.filterKeys { it !in without }.mapValues { JsonPrimitive(it.value) })),
    )

    private fun marks(m: Map<String, Mark>) = JsonObject(
        m.mapValues { (_, x) ->
            buildJsonObject {
                x.hash?.let { put("h", it) }
                put("at", x.at)
                if (x.gone) put("del", true)
                if (x.bad) put("bad", true)
            }
        },
    )

    companion object {
        /** What [stamps] are saved as, beside the kinds. */
        private const val STAMPS = "stamps"

        /** A deletion is remembered for 180 days. */
        const val FORGET_MS = 180L * 24 * 60 * 60 * 1000

        /** No more items of one kind are taken from a computer than make this many. The computer has the same limit. */
        const val MAX_ITEMS = 20_000

        /** A clock may be this far ahead; a later time counts as now. */
        const val AHEAD_MS = 10L * 60 * 1000

        internal fun sane(at: Long, now: Long): Long = if (at > now + AHEAD_MS) now else at.coerceAtLeast(0)

        /** The first 16 hex characters of [text]'s SHA-256. */
        fun hash(text: String): String =
            LinkCrypto.hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).copyOf(8))
    }
}
