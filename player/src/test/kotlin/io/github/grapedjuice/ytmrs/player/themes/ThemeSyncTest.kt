package io.github.grapedjuice.ytmrs.player.themes

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Themes going to a computer and coming from one. */
class ThemeSyncTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val themes by lazy { Themes { File(temp.root, "themes") } }
    private val sync by lazy { ThemeSync(themes) }

    private fun json(id: String, name: String, version: Int? = null) =
        """{ "id": "$id", "name": "$name"${if (version == null) "" else ", \"source\": \"Aeri themes: https://themes.aerimusic.app/theme/$id v$version\""} }"""

    @Test
    fun whatIsHereIsHandedOutWordForWord() = runBlocking {
        themes.put(json("test-one", "One"))
        themes.put(json("test-two", "Two"))
        assertEquals(listOf("test-one", "test-two"), sync.list().map { it.id })
        assertEquals(json("test-one", "One"), sync.get("test-one")?.file)
        assertTrue(sync.list().all { it.changedAt > 0 })
        assertNull(sync.get("aeri"))
    }

    @Test
    fun whatArrivesIsChecked() = runBlocking {
        assertTrue(sync.put("test-one", json("test-one", "One")))
        assertFalse(sync.put("test-two", json("test-one", "Another one's id")))
        assertFalse(sync.put("test-one", "no theme"))
        assertFalse(sync.put("classic", json("classic", "Mine")))
        assertFalse(sync.put("../evil", json("../evil", "Out")))
        assertEquals(listOf("One"), themes.list().map { it.name })
    }

    @Test
    fun anOlderVersionStaysAway() = runBlocking {
        themes.put(json("test-one", "Three", 3))
        assertFalse(sync.put("test-one", json("test-one", "Two", 2)))
        assertTrue(sync.put("test-one", json("test-one", "Four", 4)))
        assertTrue(sync.put("test-one", json("test-one", "My own")))
        assertEquals("My own", themes.list().single().name)
    }

    @Test
    fun onlyThePersonsChangesAreNews() = runBlocking {
        val news = async { sync.changes.first() }
        yield()
        sync.put("test-one", json("test-one", "One"))
        sync.remove("test-one")
        themes.put(json("test-two", "Two"))
        assertEquals(ThemeChange("test-two", removed = false, by = ""), news.await())
    }
}
