package io.github.grapedjuice.ytmrs.player.themes

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reading theme files: real ones, odd ones and hostile ones. */
class ThemeFileTest {
    private fun problem(json: String) = assertFailsWith<ThemeException> { ThemeFile.parse(json) }.problem

    /** The word for word file of a theme that is out on the site. */
    private fun real(id: String) = ThemeFile.parse(assertNotNull(javaClass.getResource("/themes/$id.json"), id).readText())

    @Test
    fun realThemesAreRead() {
        for (id in listOf("clarity-theme", "dynamic-background", "material3", "minimal", "recover-theme", "spinning-record")) {
            val t = real(id)
            assertEquals(id, t.id)
            assertEquals(1L, t.siteVersion, id)
            assertTrue(t.creators.isNotEmpty() && t.blurb.isNotEmpty(), id)
        }
        val material = real("material3")
        assertEquals(ThemeAccent.Fixed(0xFFB4A9), material.accent)
        assertEquals(0x1A1110, material.background.solid)
        assertEquals("Google Sans Flex", material.app.font)
        assertEquals(20f, material.app.cardRadius)
        assertEquals(ThemePaint.Rgb(0x271D1C), material.app.menuColor)

        val record = real("spinning-record")
        assertEquals(ThemeShape.Record, record.cover.shape)
        assertEquals(60f, record.cover.spinSecs)
        assertTrue(record.cover.spinWhenPaused && !record.cover.recordDetails)
        assertEquals(ThemePaint.Rgb(0xC4C4C4), record.bar.progressColor)

        assertEquals(ThemeLayout.LyricsOnly, real("recover-theme").cover.layout)
        assertEquals(1f, real("recover-theme").background.fullscreenFullBleed)
        assertEquals(ThemeLayout.Corner, real("dynamic-background").cover.layout)
        assertEquals(ThemeMode.Warped, real("dynamic-background").background.mode)
        assertEquals(ThemeMode.FullBleed, real("minimal").background.mode)
        assertEquals(0.08f, real("minimal").cover.radiusShare)
        // Its Figtree is for the lyrics alone; the pages keep the app's type.
        assertNull(real("clarity-theme").app.font)
    }

    @Test
    fun theBuiltInOnesAreRead() {
        val classic = BuiltInThemes.classic
        assertEquals("Classic" to ThemeAccent.Fixed(0xFF3048), classic.name to classic.accent)
        assertEquals(ThemeMode.AccentGradient to 0x0C0A0E, classic.background.mode to classic.background.solid)
        assertEquals(ThemePages.Accent, classic.app.pages)
        assertTrue(BuiltInThemes.has("aeri") && BuiltInThemes.has("classic") && BuiltInThemes.has("ytm-rs") && !BuiltInThemes.has("lucid"))
        assertEquals("aeri", BuiltInThemes.current("ytm-rs"))
    }

    @Test
    fun aFieldLeftOutHasItsDefault() {
        val t = ThemeFile.parse("""{"id": "plain"}""")
        assertEquals(ThemeFile("plain", "plain"), t)
        assertEquals(ThemeAccent.Fixed(0xFF0033), t.accent)
        assertNull(t.cover.radius)
        assertNull(t.app.pages)
    }

    /** What a phone doesn't draw, and what this version has never heard of, is passed over. */
    @Test
    fun whatIsNotKnownIsIgnored() {
        val t = ThemeFile.parse(
            """{"id": "test-newer", "from_the_future": 1, "lyrics": {"fill": "from_the_future", "new": [1, {"a": null}]},
                "cover": {"shape": "hexagon", "radius": 7}, "background": {"mode": "video", "new": true}, "app": {"sidebar": "glass", "page_bg": "sky"},
                "now_playing": {"title_align": "middle"}, "accent": "rainbow"}""",
        )
        assertEquals(ThemeFile("test-newer", "test-newer", cover = ThemeCover(radius = 7f)), t)
    }

    @Test
    fun aValueOfTheWrongKindIsNoTheme() {
        for (json in listOf(
            "", "[]", "null", "7", "\"x\"", "{ not json", """{"id": "test-x"""", """{"name": "No id"}""", """{"id": 7}""", """{"id": null}""",
            """{"id": "test-x", "cover": {"radius": "ten"}}""", """{"id": "test-x", "cover": {"radius": null}}""", """{"id": "test-x", "cover": 3}""",
            """{"id": "test-x", "cover": {"shape": 3}}""", """{"id": "test-x", "cover": {"spin_when_paused": "true"}}""", """{"id": "test-x", "creators": "me"}""",
            """{"id": "test-x", "creators": [1]}""", """{"id": "test-x", "background": []}""", """{"id": "test-x", "background": {"scrim_gradient": [1]}}""",
            """{"id": "test-x", "background": {"scrim": NaN}}""", """{"id": "test-x", "background": {"scrim": Infinity}}""", """{"id": "test-x", "app": {"x": word}}""",
        )) assertEquals(ThemeProblem.Invalid, problem(json), json)
        // Null is a value where the format lets it be one.
        assertNull(ThemeFile.parse("""{"id": "test-x", "background": {"layer": null, "fullscreen_fullbleed": null}, "app": {"page_dim": null}}""").background.layer)
    }

    @Test
    fun tooMuchIsRefused() {
        assertEquals(ThemeProblem.TooLarge, problem("""{"id": "test-large", "blurb": "${"a".repeat(ThemeFile.MAX_BYTES)}"}"""))
        // Counted in bytes: fewer letters than the limit, but three bytes each.
        assertEquals(ThemeProblem.TooLarge, problem("""{"id": "test-large", "blurb": "${"\u20AC".repeat(ThemeFile.MAX_BYTES / 3)}"}"""))
        for (json in listOf(
            """{"id": "test-large", "lyrics": {"rem": 1e39}}""", """{"id": "test-large", "lyrics": {"rem": 1e999}}""", """{"id": "test-large", "lyrics": {"rem": 1000001}}""",
            """{"id": "test-large", "lyrics": {"dim_alpha": -1e7}}""", """{"id": "test-large", "lyrics": {"agent_colors": [${List(65) { "\"white\"" }.joinToString(",")}]}}""",
            """{"id": "test-large", "app": {"icons": {"play": {"d": "${"M".repeat(20_001)}"}}}}""",
            """{"id": "test-large", "app": ${"{\"a\":".repeat(500)}1${"}".repeat(500)}}""",
        )) assertEquals(ThemeProblem.Invalid, problem(json), json.take(80))
    }

    @Test
    fun hostileNumbersComeOutSafe() {
        for (v in listOf("0", "-1000000", "1000000", "-0.0", "1e-300")) {
            val t = ThemeFile.parse(
                """{"id": "test-hostile", "background": {"intensity": $v, "saturation": $v, "speed": $v, "scale": $v, "np_dim": $v, "page_dim": $v, "scrim": $v,
                    "scrim_gradient": [$v, $v], "layer": {"opacity": $v, "brightness": $v, "saturate": $v}, "crossfade_secs": $v, "auto_dim": $v, "auto_dim_from": $v,
                    "blur_passes": $v, "np_contrast": $v, "fullscreen_fullbleed": $v},
                    "cover": {"radius": $v, "radius_pct": $v, "spin_secs": $v, "size": $v}, "chrome": {"bar_radius": $v, "progress_px": $v, "progress_radius": $v, "progress_track": $v, "thumb_radius": $v},
                    "app": {"page_dim": $v, "page_saturation": $v, "page_contrast": $v, "page_scale": $v, "card_radius": $v, "thumb_radius": $v, "panel_radius": $v, "search_radius": $v}}""",
            )
            val b = t.background
            assertTrue(b.scale in 0.5f..4f && b.speed in 0f..10f && b.saturation in 0f..4f && b.scrim in 0f..1f && b.playerDim in 0f..2f && b.autoDimFrom < 1f && b.blurPasses in 0..12, v)
            assertTrue(t.cover.spinSecs in 1f..3600f && t.cover.size!! in 0.1f..4f && t.cover.radiusShare!! in 0f..0.5f, v)
            assertTrue(listOf(t.cover.radius, t.bar.radius, t.bar.progressPx, t.app.cardRadius, t.app.panelRadius).all { it!! in 0f..1000f }, v)
            assertTrue(t.app.pageScale!! in 0.5f..4f, v)
        }
    }

    @Test
    fun textIsCutToSize() {
        val t = ThemeFile.parse("""{"id": "test-hostile", "name": " ", "blurb": "${"b".repeat(700)}", "creators": ["a\tb", "${"c".repeat(300)}"], "accent": "${"x".repeat(20_000)}", "app": {"font": "${"x".repeat(20_000)}"}}""")
        assertEquals("test-hostile", t.name)
        assertEquals(600, t.blurb.length)
        assertEquals("ab" to 200, t.creators[0] to t.creators[1].length)
        assertEquals(200, t.app.font?.length)
        // Never half of a letter.
        val faces = ThemeFile.parse("""{"id": "test-hostile", "name": "${"\uD83D\uDE00".repeat(300)}"}""").name
        assertEquals("\uD83D\uDE00".repeat(200), faces)
        // Out of the start of a file saved by an editor that marks it.
        assertEquals("test-mark", ThemeFile.parse("\uFEFF{\"id\": \"test-mark\"}").id)
    }

    @Test
    fun aNameCantTurnTheTextAroundIt() {
        val t = ThemeFile.parse("""{"id": "test-hostile", "name": "\u202eDusk\u2069 ", "creators": ["\u2067me", "\u200f\u05d3\u05e0\u05d4"], "blurb": "Quiet \u202eand dark"}""")
        assertEquals("Dusk", t.name)
        // A name that reads from right to left stays as it is.
        assertEquals(listOf("me", "\u05d3\u05e0\u05d4"), t.creators)
        assertEquals("Quiet and dark", t.blurb)
        assertEquals("test-hostile", ThemeFile.parse("""{"id": "test-hostile", "name": "\u202e \u202c"}""").name)
    }

    @Test
    fun idsThatAreNotFileNamesAreRefused() {
        for (id in listOf("", "ab", "../x", "..", "a/b", "a\\b", "a.b", "CON", "con", "nul", "com1", "lpt9", "Abc", "-abc", "abc-", "a b c", "abc\u00E9", "abc\u0000", "a".repeat(41))) {
            assertEquals(ThemeProblem.Invalid, problem("""{"id": ${JsonPrimitive(id)}}"""), id)
            assertFalse(ThemeFile.validId(id), id)
        }
        for (id in listOf("abc", "a-b", "my-theme-2", "com10", "console", "a".repeat(40))) assertTrue(ThemeFile.validId(id), id)
    }

    @Test
    fun colorsByNameAndByNumber() {
        assertEquals(listOf(0xFFFFFF, 0, 0xFF, 0xABCDEF), listOf("white", "black", "#0000ff", "#AbCdEf").map { ThemeFile.rgb(it) })
        for (bad in listOf(null, "", "#fff", "#12345g", "123456", "#1234567", "red", "accent", "#\u0661\u0661\u0661\u0661\u0661\u0661")) assertNull(ThemeFile.rgb(bad), bad)
        fun accent(name: String) = ThemeFile.parse("""{"id": "test-accent", "accent": "$name"}""").accent
        assertEquals(listOf(ThemeAccent.Cover, ThemeAccent.System, ThemeAccent.Fixed(0x67D9FF), ThemeAccent.Fixed(0xFF0033)), listOf("cover", "system", "#67d9ff", "no").map(::accent))
    }

    @Test
    fun aFilesVersionIsAtTheEndOfItsSource() {
        for ((source, version) in listOf(
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v3" to 3L,
            "ytm-rs themes: https://old.example/theme/midnight-drive v12" to 12L,
            "Aeri themes: http://localhost:8787/theme/midnight-drive v1" to 1L,
            "Elsewhere: someone/midnight 1.4.2 | Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v2" to 2L,
        )) assertEquals(version, ThemeFile.versionOf(source, "midnight-drive"), source)
        for (source in listOf(
            "", "Aeri", "Elsewhere: someone/midnight-drive 1.4.2",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v0",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v+3",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v3.1",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v3 ",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v3 | mine now",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive v99999999999999999999",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive/ v3",
            "Aeri themes: https://themes.aerimusic.app/x/theme/midnight-drive v3",
            "Aeri themes: https:///theme/midnight-drive v3",
            "Aeri themes: themes.aerimusic.app/theme/midnight-drive v3",
            "https://themes.aerimusic.app/theme/midnight-drive v3",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight v3",
            "Aeri themes: https://themes.aerimusic.app/theme/midnight-drive-2 v3",
        )) assertNull(ThemeFile.versionOf(source, "midnight-drive"), source)
    }
}
