package io.github.grapedjuice.ytmrs.player.themes

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the theme site sends, and links to it. */
class ThemeSiteTest {
    @Test
    fun linksToATheme() {
        for ((link, id) in listOf(
            "aeri://theme/midnight-drive" to "midnight-drive",
            "Aeri://Theme/midnight-drive/?from=site#top" to "midnight-drive",
            "ytm-rs://theme/midnight-drive/" to "midnight-drive",
            "YTM-RS://Theme/abc" to "abc",
            "https://themes.aerimusic.app/theme/midnight-drive" to "midnight-drive",
            "https://themes.aerimusic.app/theme/midnight-drive/" to "midnight-drive",
            "HTTPS://Themes.AeriMusic.App/theme/midnight-drive?ref=x&y=1#comments" to "midnight-drive",
        )) assertEquals(id, ThemeSite.themeLink(link), link)
        assertEquals("a".repeat(40), ThemeSite.themeLink("aeri://theme/${"a".repeat(40)}"))
    }

    @Test
    fun linksThatAreNot() {
        for (link in listOf(
            "", "midnight-drive", "aeri://theme", "aeri://theme/", "aeri://theme/..", "aeri://theme/../midnight-drive", "aeri://theme/..%2Fmidnight-drive",
            "aeri://theme/Midnight-Drive", "aeri://theme/ab", "aeri://theme/${"a".repeat(41)}", "aeri://theme/-abc", "aeri://theme/abc-", "aeri://theme/a_b_c", "aeri://theme/a.b.c",
            "aeri://theme/con", "aeri://theme/midnight-drive/download", "aeri://theme//midnight-drive", "aeri://theme/midnight-drive//", "aeri://theme/a\\b",
            "aeri://themes/midnight-drive", "aeri://show", "aeri://jam/ABC234", "aeri://room/ABC234", "://theme/midnight-drive",
            // Only the theme's own page, and only on the site.
            "https://themes.aerimusic.app/", "https://themes.aerimusic.app/theme/", "https://themes.aerimusic.app/theme/midnight-drive/edit",
            "https://themes.aerimusic.app/api/themes/midnight-drive/download", "https://themes.aerimusic.app/x/theme/midnight-drive",
            "http://themes.aerimusic.app/theme/midnight-drive", "https://themes.aerimusic.app:444/theme/midnight-drive", "https://aerimusic.app/theme/midnight-drive",
            "https://themes.aerimusic.app.evil.example/theme/midnight-drive", "https://evil.example/theme/midnight-drive", "https://me@themes.aerimusic.app/theme/midnight-drive",
            "https://evil.example/https://themes.aerimusic.app/theme/midnight-drive", "javascript://theme/midnight-drive", "file://theme/midnight-drive",
        )) assertNull(ThemeSite.themeLink(link), link)
    }

    @Test
    fun cardsAreChecked() {
        val page = assertNotNull(
            ThemeSite.cards(
                """{ "items": [
                    { "slug": "midnight-drive", "name": "  Midnight\n Drive ", "blurb": "x", "body": { "accent": "#00ff00" }, "official": false,
                      "owner": { "login": "someone", "name": "Some One" }, "downloads": 1234, "version": 4 },
                    { "slug": "no-body", "name": "", "owner": { "login": "someone", "name": "" }, "downloads": -3 },
                    { "slug": "odd", "name": 7, "owner": "nobody", "downloads": "many", "body": { "accent": 7 } },
                    { "slug": "midnight-drive", "name": "Twice" },
                    { "slug": "../../evil", "name": "Bad id" }, { "slug": "Upper", "name": "Bad id" },
                    { "slug": "classic", "name": "A built-in theme's id" }, { "slug": "ytm-rs", "name": "The id the app's own theme had" }, { "name": "No id" },
                    { "slug": "official", "name": "Official", "official": true, "body": { "__creators": ["one", "two"] }, "owner": { "login": "Aeri", "name": "Aeri" } },
                    { "slug": "not-official", "body": { "__creators": ["someone else"] }, "owner": { "login": "who" } },
                    "not a card", null ], "more": true, "page": 0, "extra": 1 }""",
            ),
        )
        assertTrue(page.more)
        assertEquals(listOf("midnight-drive", "no-body", "odd", "official", "not-official"), page.cards.map { it.slug })
        assertEquals(listOf("Midnight Drive", "no-body", "odd", "Official", "not-official"), page.cards.map { it.name })
        assertEquals(listOf("Some One", "someone", "", "one, two", "who"), page.cards.map { it.owner })
        assertEquals(listOf(1234L, 0L, 0L, 0L, 0L), page.cards.map { it.downloads })
        assertEquals(ThemeAccent.Fixed(0x00FF00), page.cards[0].theme?.accent)
        assertEquals("midnight-drive" to "Midnight Drive", page.cards[0].theme?.let { it.id to it.name })
        // One whose theme can't be read has no preview, and is still listed.
        assertNull(page.cards[2].theme)
        // Kept and read again, it's the same list.
        assertEquals(page.cards.map { it.copy(body = null) }, ThemeSite.cards(ThemeSite.kept(page.cards))?.cards?.map { it.copy(body = null) })
        for (none in listOf("", "<html>404</html>", "null", "[]", """{ "error": "Not found" }""", """{ "items": 3 }""")) assertNull(ThemeSite.cards(none), none)
    }

    @Test
    fun aNameCantTurnTheTextAroundIt() {
        val got = assertNotNull(
            ThemeSite.cards(
                """{ "items": [
                    { "slug": "midnight-drive", "name": "\u202eMidnight \u2066 Drive\u2069", "blurb": "Quiet\n\u202eand dark", "owner": { "login": "someone", "name": "\u202e" } },
                    { "slug": "from-right", "name": "\u200f\u05d3\u05e0\u05d4", "owner": { "login": "someone", "name": "\u2067Some One" } } ] }""",
            ),
        ).cards
        assertEquals(listOf("Midnight Drive", "\u05d3\u05e0\u05d4"), got.map { it.name })
        assertEquals(listOf("someone", "Some One"), got.map { it.owner })
        assertEquals("Quiet and dark", got[0].blurb)
        val versions = assertNotNull(ThemeSite.versionsIn("""{ "items": [{ "slug": "midnight-drive", "version": 3, "by": "someone", "changelog": "\u202eSofter glow" }] }"""))
        assertEquals("Softer glow", versions.single().changelog)
    }

    @Test
    fun aLongListIsCutToSize() {
        val items = (0 until 50).joinToString(",") { """{ "slug": "theme-$it", "name": "${"n".repeat(500)}", "owner": { "login": "${"o".repeat(500)}" }, "body": { "font": "${"x".repeat(15_000)}" } }""" }
        val got = assertNotNull(ThemeSite.cards("""{ "items": [$items] }""")).cards
        assertTrue(got.all { it.name.length == 60 && it.owner.length == 40 && it.name.endsWith('…') })
        val kept = ThemeSite.kept(got)
        assertTrue(kept.length <= ThemeSite.MAX_KEPT)
        assertEquals(got.map { it.slug }, ThemeSite.cards(kept)?.cards?.map { it.slug })
    }

    @Test
    fun versionsAreChecked() {
        val got = assertNotNull(
            ThemeSite.versionsIn(
                """{ "items": [
                    { "slug": "midnight-drive", "version": 3, "name": "Midnight Drive", "by": "someone", "changelog": "Softer\n glow " },
                    { "slug": "quiet", "version": 1, "by": "someone", "changelog": null },
                    { "slug": "../evil", "version": 9, "by": "someone" }, { "slug": "minus", "version": -1, "by": "someone" }, { "slug": "nobodys", "version": 9 }, null ] }""",
            ),
        )
        assertEquals(listOf(ThemeVersion("midnight-drive", 3, "someone", "Softer glow"), ThemeVersion("quiet", 1, "someone", "")), got)
        assertEquals(emptyList(), ThemeSite.versionsIn("""{ "items": [] }"""))
        for (none in listOf("", "<html>404</html>", "null", "[]", """{ "items": 3 }""")) assertNull(ThemeSite.versionsIn(none), none)
    }

    @Test
    fun anUpdateIsANewerVersionByTheSameMaker() {
        fun theme(id: String, version: Int?, by: String) =
            ThemeFile(id, id, creators = listOf(by), source = if (version == null) "Aeri" else "Aeri themes: https://themes.aerimusic.app/theme/$id v$version")
        val installed = listOf(theme("old-one", 2, "me"), theme("same", 3, "me"), theme("taken-over", 1, "me"), theme("by-hand", null, "me"), theme("gone", 1, "me"))
        val out = listOf("old-one", "same", "taken-over", "by-hand", "not-here").map { ThemeVersion(it, 3, if (it == "taken-over") "someone" else "me", "") }
        val newer = ThemeUpdateRules.newer(installed, out)
        assertEquals(listOf("old-one"), newer.map { it.first.id })
        val (had, v) = newer.single()
        assertTrue(ThemeUpdateRules.isUpdate(theme("old-one", 3, "me"), had, v) && ThemeUpdateRules.isUpdate(theme("old-one", 4, "me"), had, v))
        for (other in listOf(theme("old-one", 2, "me"), theme("old-one", 3, "someone"), theme("same", 3, "me"), theme("old-one", null, "me")))
            assertTrue(!ThemeUpdateRules.isUpdate(other, had, v), "$other")
    }
}
