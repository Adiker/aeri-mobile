package io.github.grapedjuice.ytmrs.player.sources

import io.github.grapedjuice.ytmrs.innertube.scrobble.Credentials
import io.github.grapedjuice.ytmrs.innertube.scrobble.Stored
import io.github.grapedjuice.ytmrs.innertube.sources.UserSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceListTest {
    /** Secrets in memory. [unreadable] reads fail before one works, and nothing is saved while [full]. */
    private class Vault(@Volatile var unreadable: Int = 0, @Volatile var full: Boolean = false) : Credentials {
        val kept = ConcurrentHashMap<String, ByteArray>()

        override fun get(name: String): Stored<ByteArray> {
            if (unreadable > 0) return Stored.Unreadable.also { unreadable-- }
            return kept[name]?.let { Stored.Found(it) } ?: Stored.None
        }

        override fun set(name: String, secret: ByteArray): Boolean = !full && kept.put(name, secret).let { true }

        override fun delete(name: String) {
            kept.remove(name)
        }
    }

    private fun source(n: Int, enabled: Boolean = true) = UserSource("https://example.com/$n", "S$n", "s$n", enabled)

    private suspend fun SourceList.ready() = apply { withTimeout(5000) { ready.first { it } } }

    @Test fun theListIsSavedAndReadAgain() = runBlocking<Unit> {
        val vault = Vault()
        val list = SourceList(vault).ready()
        assertTrue(list.list.value.isEmpty())
        assertTrue(list.change { it.with(source(1)).with(source(2)) })
        assertTrue(list.change { it.edited(source(1).url) { s -> s.copy(enabled = false, allowDownloads = true) } })
        val again = SourceList(vault).ready()
        assertEquals(listOf(source(1).copy(enabled = false, allowDownloads = true), source(2)), again.list.value)
        assertTrue(again.change { emptyList() })
        assertEquals("[]", String(vault.kept.getValue("sources")))
    }

    @Test fun aListThatIsntSavedStaysAsItWas() = runBlocking<Unit> {
        val vault = Vault()
        val list = SourceList(vault).ready()
        assertTrue(list.change { it.with(source(1)) })
        vault.full = true
        assertFalse(list.change { it.with(source(2)) })
        assertEquals(listOf(source(1)), list.list.value)
    }

    @Test fun oneThatCantBeReadYetIsntWrittenOver() = runBlocking<Unit> {
        val vault = Vault()
        SourceList(vault).ready().change { it.with(source(1)) }
        // The Keystore isn't up as the app starts, and is by the time a source is added.
        vault.unreadable = 2
        val list = SourceList(vault, waits = listOf(1L))
        assertTrue(list.change { it.with(source(2)) })
        assertEquals(listOf(source(1), source(2)), list.list.value)
        assertEquals(listOf(source(1), source(2)), SourceList(vault).ready().list.value)
        // One that's damaged counts as empty.
        vault.kept["sources"] = "not a list".toByteArray()
        assertTrue(SourceList(vault).ready().list.value.isEmpty())
    }

    @Test fun oneAddressIsInTheListOnce() = runBlocking<Unit> {
        val list = SourceList(Vault()).ready()
        list.change { listOf(source(1), source(2), source(1).copy(name = "Again")) }
        assertEquals(listOf("S1", "S2"), list.list.value.map { it.name })
        assertEquals(list.list.value, list.list.value.with(source(2, enabled = false)))
    }

    @Test fun sourcesMoveAndComeBack() {
        val list = listOf(source(1), source(2), source(3))
        fun order(l: List<UserSource>) = l.joinToString("") { it.name.drop(1) }
        assertEquals("213", order(list.moved(source(1).url, 1)))
        assertEquals("231", order(list.moved(source(1).url, 9)))
        assertEquals("132", order(list.moved(source(3).url, -1)))
        assertEquals("123", order(list.moved(source(1).url, -1)))
        assertEquals("123", order(list.moved("https://example.com/other", 1)))
        // Undo puts one back where it was, or at the end of a list that got shorter.
        assertEquals("123", order(list.without(source(2).url).with(source(2), 1)))
        assertEquals("13", order(listOf(source(1)).with(source(3), 2)))
    }
}
