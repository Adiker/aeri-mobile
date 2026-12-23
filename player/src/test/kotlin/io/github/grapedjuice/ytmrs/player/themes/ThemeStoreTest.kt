package io.github.grapedjuice.ytmrs.player.themes

import io.github.grapedjuice.ytmrs.player.UpdateRules
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The theme site's list, and what is installed from it. */
class ThemeStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private class Notes(override var gallery: String? = null, override var checkedAt: Long = 0, override var seen: Map<String, Long> = emptyMap()) : ThemeNotes

    /** The site, as each test has it. */
    private class Site : ThemeSource {
        val asked = ArrayList<String>()
        var pages: Map<String, ThemeListPage> = emptyMap()
        var out: List<ThemeVersion>? = emptyList()
        var files: Map<String, String> = emptyMap()

        override suspend fun list(sort: ThemeSort, query: String, page: Int): ThemeListPage {
            asked += "list:$query:$page"
            return pages["$query:$page"] ?: throw ThemeException(ThemeProblem.Unreachable)
        }

        override suspend fun versions(): List<ThemeVersion> {
            asked += "versions"
            return out ?: throw ThemeException(ThemeProblem.Unreachable)
        }

        override suspend fun download(slug: String, has: Boolean): String {
            asked += "download:$slug:$has"
            return files[slug] ?: throw ThemeException(ThemeProblem.NotFound)
        }
    }

    private val site = Site()
    private val notes = Notes()
    private var now = 1_000_000_000L
    private val themes by lazy { Themes { File(temp.root, "themes") } }
    private val store by lazy { ThemeStore(site, themes, notes) { now } }

    private fun card(slug: String) = ThemeCard(slug, slug, "someone", "", 1, 1, null)
    private fun file(id: String, version: Int, by: String = "someone") =
        """{ "id": "$id", "name": "$id $version", "creators": ["$by"], "source": "Aeri themes: https://themes.aerimusic.app/theme/$id v$version" }"""

    @Test
    fun theListIsAskedForAgainAfterAWhile() = runBlocking {
        site.pages = mapOf(":0" to ThemeListPage(listOf(card("one-one"), card("two-two")), more = true), ":1" to ThemeListPage(listOf(card("two-two"), card("three-three")), more = false))
        store.show("")
        assertEquals(listOf("one-one", "two-two"), store.gallery.value.cards.map { it.slug })
        store.more()
        assertEquals(listOf("one-one", "two-two", "three-three"), store.gallery.value.cards.map { it.slug })
        store.more()
        store.show("")
        assertEquals(listOf("list::0", "list::1"), site.asked)
        assertEquals(3, store.gallery.value.cards.size)
        now += 11 * 60 * 1000
        store.show("")
        assertEquals("list::0", site.asked.last())
        assertEquals(listOf("one-one", "two-two"), ThemeSite.cards(notes.gallery!!)!!.cards.map { it.slug })
    }

    @Test
    fun withoutAnAnswerWhatWasKeptIsShown() = runBlocking {
        notes.gallery = ThemeSite.kept(listOf(card("one-one")))
        store.show("")
        assertEquals(listOf("one-one"), store.gallery.value.cards.map { it.slug })
        assertEquals(ThemeProblem.Unreachable, store.gallery.value.failed)
        // Not again right away, unless asked to.
        store.show("")
        assertEquals(1, site.asked.size)
        store.show("", again = true)
        assertEquals(2, site.asked.size)
    }

    @Test
    fun aSearchLeavesTheTopListAlone() = runBlocking {
        site.pages = mapOf(":0" to ThemeListPage(listOf(card("one-one")), more = false), "blue:0" to ThemeListPage(listOf(card("deep-blue")), more = false))
        store.show("")
        store.show(" blue ")
        assertEquals(listOf("deep-blue"), store.gallery.value.cards.map { it.slug })
        store.show("")
        assertEquals(listOf("one-one"), store.gallery.value.cards.map { it.slug })
        assertEquals(listOf("list::0", "list:blue:0"), site.asked)
    }

    @Test
    fun onlyTheThemeAskedForIsTaken() = runBlocking {
        site.files = mapOf("one-one" to file("one-one", 1), "two-two" to file("one-one", 1), "bad-bad" to "{")
        assertEquals("one-one 1", store.install("one-one").name)
        assertEquals(ThemeProblem.NotTheOne, assertFailsWith<ThemeException> { store.install("two-two") }.problem)
        assertEquals(ThemeProblem.Invalid, assertFailsWith<ThemeException> { store.install("bad-bad") }.problem)
        assertEquals(ThemeProblem.NotFound, assertFailsWith<ThemeException> { store.install("not-there") }.problem)
        // A built-in one's isn't even asked for.
        assertEquals(ThemeProblem.BuiltIn, assertFailsWith<ThemeException> { store.install("classic") }.problem)
        store.install("one-one")
        assertEquals(listOf("download:one-one:false", "download:two-two:false", "download:bad-bad:false", "download:not-there:false", "download:one-one:true"), site.asked)
        assertEquals(1, themes.list().size)
    }

    @Test
    fun versionsAreAskedForOnlyWithThemesFromTheSiteAndOnceADay() = runBlocking {
        themes.put("""{ "id": "my-own", "name": "Mine" }""")
        assertTrue(store.check().isEmpty() && site.asked.isEmpty())
        themes.put(file("one-one", 1))
        themes.put(file("two-two", 1))
        site.out = listOf(ThemeVersion("one-one", 2, "someone", "Bluer"), ThemeVersion("two-two", 5, "someone else", ""))
        val found = store.check()
        assertEquals(listOf("one-one" to 2L), found.map { it.theme.id to it.version.version })
        assertEquals(found, store.updates.first())
        assertTrue(store.check().isEmpty())
        assertEquals(1, site.asked.size)
        // Asked about once: not the next day, but for the version after it.
        store.saw(found)
        now += UpdateRules.DAY_MS
        assertTrue(store.check().isEmpty())
        site.out = listOf(ThemeVersion("one-one", 3, "someone", ""))
        now += UpdateRules.DAY_MS
        assertEquals(1, store.check().size)
        // No answer: asked again the next time.
        site.out = null
        now += UpdateRules.DAY_MS
        assertTrue(store.check().isEmpty() && store.check().isEmpty())
        assertEquals(5, site.asked.size)
    }

    @Test
    fun anUpdateHasToBeTheOneOffered() = runBlocking {
        val had = themes.put(file("one-one", 1))
        val u = ThemeUpdate(had, ThemeVersion("one-one", 3, "someone", ""))
        for (wrong in listOf(file("one-one", 2), file("one-one", 3, by = "someone else"), file("two-two", 3))) {
            site.files = mapOf("one-one" to wrong)
            assertEquals(ThemeProblem.NotTheOne, assertFailsWith<ThemeException> { store.update(u) }.problem)
        }
        assertEquals("one-one 1", themes.list().single().name)
        site.files = mapOf("one-one" to file("one-one", 3))
        assertEquals("one-one 3", store.update(u).name)
        assertNull(store.updates.first().firstOrNull())
    }
}
