package io.github.grapedjuice.ytmrs.player.themes

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The folder of installed themes. */
class ThemesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val dir get() = File(temp.root, "themes")
    private fun themes() = Themes { dir }
    private fun json(id: String, name: String) = """{ "id": "$id",  "name": "$name", "for_the_computer": [1, 2] }"""

    @Test
    fun aThemeIsInstalledReplacedAndRemoved() = runBlocking {
        val t = themes()
        assertEquals(emptyList(), t.list())
        assertEquals("Zebra", t.put(json("test-one", "Zebra")).name)
        assertTrue(File(dir, "test-one.json").isFile && !File(dir, "test-one.json.part").exists())
        // Word for word, with what this app has no use for still in it.
        assertEquals(json("test-one", "Zebra"), t.get("test-one"))
        t.put(json("test-two", "Moth"))
        t.put(json("test-one", "aardvark"))
        assertEquals(listOf("aardvark", "Moth"), t.list().map { it.name })
        // Another start finds the same.
        assertEquals(t.list(), themes().list())
        assertTrue(t.changedAt("test-one") > 0 && t.changedAt("nope") == 0L)
        assertTrue(t.remove("test-one"))
        assertFalse(t.remove("test-one") || t.remove("../x") || t.remove(""))
        assertNull(t.get("test-one"))
        assertEquals(listOf("Moth"), themes().list().map { it.name })
    }

    @Test
    fun builtInThemesWin() = runBlocking {
        val t = themes()
        for (id in listOf("aeri", "classic", "ytm-rs")) {
            assertEquals(ThemeProblem.BuiltIn, assertFailsWith<ThemeException> { t.put(json(id, "Mine")) }.problem, id)
            assertFalse(t.remove(id))
        }
        assertEquals(ThemeProblem.Invalid, assertFailsWith<ThemeException> { t.put(json("../../evil", "Out")) }.problem)
        assertFalse(dir.exists(), "something was written")
    }

    @Test
    fun brokenFilesArePassedOver() = runBlocking {
        dir.mkdirs()
        File(dir, "test-good.json").writeText(json("test-good", "Good"))
        File(dir, "test-broken.json").writeText("{ not json")
        File(dir, "test-renamed.json").writeText(json("test-other", "Renamed"))
        File(dir, "classic.json").writeText(json("classic", "Mine"))
        File(dir, "test-part.json.part").writeText(json("test-part", "Half"))
        File(dir, "test-big.json").writeText("""{"id": "test-big", "blurb": "${"a".repeat(ThemeFile.MAX_BYTES)}"}""")
        File(dir, "test-folder.json").mkdirs()
        assertEquals(listOf("Good"), themes().list().map { it.name })
        // Still there to be looked at.
        assertTrue(File(dir, "test-broken.json").isFile)
    }

    @Test
    fun changesSayWhoMadeThem() = runBlocking {
        val t = themes()
        val seen = async { t.changes.take(3).toList() }
        yield()
        t.put(json("test-one", "One"))
        t.put(json("test-one", "One again"), by = "computer")
        t.remove("test-one")
        assertEquals(
            listOf(ThemeChange("test-one", false, ""), ThemeChange("test-one", false, "computer"), ThemeChange("test-one", true, "")),
            seen.await(),
        )
    }
}
