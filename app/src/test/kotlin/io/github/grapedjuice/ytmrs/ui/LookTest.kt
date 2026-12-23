package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.graphics.Color
import io.github.grapedjuice.ytmrs.player.themes.BuiltInThemes
import io.github.grapedjuice.ytmrs.player.themes.ThemeFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the choices in Settings, and a theme's file, turn into. */
class LookTest {
    private fun theme(rest: String) = ThemeFile.parse("""{ "id": "test-one", "name": "Test"$rest }""")

    @Test
    fun untouchedItIsTheDesign() {
        assertEquals(ThemeSpec(), specOf(Look(), systemDark = true))
        assertEquals(ThemeSpec(), specOf(Look(), systemDark = false))
    }

    @Test
    fun modes() {
        fun tone(mode: LookMode, systemDark: Boolean) = specOf(Look(mode = mode), systemDark).tone
        assertEquals(Tone.Light, tone(LookMode.System, false))
        assertEquals(Tone.Dark, tone(LookMode.System, true))
        assertEquals(Tone.Light, tone(LookMode.Light, true))
        assertEquals(Tone.Dark, tone(LookMode.Dark, false))
        assertEquals(Tone.Black, tone(LookMode.Black, false))
    }

    @Test
    fun theAccentIsTheThemesUntilOneIsPicked() {
        val red = theme(""", "accent": "#112233"""")
        assertEquals(Color(0xFF112233), specOf(Look(theme = red), true).accent)
        assertNull(specOf(Look(theme = red, accent = AccentChoice.Cover), true).accent)
        assertEquals(Color(0xFF4FA8FF), specOf(Look(theme = red, accent = AccentChoice.Fixed(0x4FA8FF)), true).accent)
        // The phone has no accent of its own that the app uses, so the cover's stands in.
        assertNull(specOf(Look(theme = theme(""", "accent": "system"""")), true).accent)
    }

    @Test
    fun cornersAreTheThemesTimesTheChoice() {
        assertEquals(Corners() * 0.5f, specOf(Look(rounding = Rounding.Small), true).corners)
        val square = theme(""", "app": { "card_radius": 0, "thumb_radius": 0 }""")
        val c = specOf(Look(theme = square, rounding = Rounding.Round), true).corners
        assertEquals(0f, c.card, 0f)
        assertEquals(0f, c.thumb, 0f)
        // Left out of the file: the design's own.
        assertEquals(Rounding.Round.times, c.panel, 0f)
        // However round a theme asks, a card stays a card.
        val round = specOf(Look(theme = theme(""", "app": { "card_radius": 900 }, "cover": { "radius_pct": 0.5 }""")), true).corners
        assertEquals(24f, 20 * round.card, 0.01f)
        assertEquals(40f, 24 * round.cover, 0.01f)
    }

    @Test
    fun aThemesColorsAreForDarkPagesOnly() {
        val t = theme(""", "background": { "mode": "solid", "solid": "#101418" }, "app": { "text_color": "#eeeeee", "page_bg": "solid" }""")
        val dark = specOf(Look(theme = t), true)
        assertEquals(Color(0xFF101418), dark.colors.bg)
        assertEquals(Color(0xFFEEEEEE), dark.colors.text)
        assertEquals(BackdropKind.Plain, dark.pages)
        assertEquals(BackdropKind.Plain, dark.player)
        assertEquals(FixedColors(), specOf(Look(theme = t, mode = LookMode.Light), true).colors)
        assertEquals(FixedColors(), specOf(Look(theme = t, mode = LookMode.Black), true).colors)
        // What the computer's file says only for a computer changes nothing here.
        assertEquals(specOf(Look(theme = theme("")), true), specOf(Look(theme = theme(""", "app": { "sidebar": "glass", "hover": 0.4 }""")), true))
    }

    @Test
    fun aPickedBackgroundWinsOverTheThemes() {
        val solid = theme(""", "background": { "mode": "solid" }""")
        val lights = specOf(Look(theme = solid, background = LookBackground.Lights), true)
        assertEquals(BackdropKind.Lights, lights.pages)
        assertEquals(BackdropKind.Lights, lights.player)
        val plain = specOf(Look(background = LookBackground.Plain), true)
        assertEquals(BackdropKind.Plain, plain.pages)
        assertEquals(BackdropKind.Plain, plain.player)
    }

    @Test
    fun whatAThemeHasBehindThePages() {
        fun spec(background: String, app: String) = specOf(Look(theme = theme(""", "background": { $background }, "app": { $app }""")), true)
        val warped = spec(
            """"mode": "kawarp", "intensity": 1, "saturation": 2, "scale": 1.25, "speed": 9, "np_dim": 0.6, "page_dim": 0.4, "blur_passes": 8""",
            """"page_bg": "same"""",
        )
        assertEquals(BackdropKind.Cover, warped.pages)
        assertEquals(BackdropKind.Cover, warped.player)
        assertEquals(CoverLook(warp = 1f, speed = 4f, zoom = 1.25f, saturation = 2f, level = 0.6f, moreBlur = 2), warped.playerCover)
        assertEquals(0.9f, warped.pagesCover.warp, 0.001f)
        assertEquals(1.17f, warped.pagesCover.zoom, 0.001f)
        assertEquals(0.4f, warped.pagesCover.level, 0f)
        // Still behind the pages, or not said: the design's lights there.
        assertEquals(0f, spec(""""mode": "kawarp"""", """"page_bg": "static"""").pagesCover.warp, 0f)
        assertEquals(BackdropKind.Lights, spec(""""mode": "kawarp"""", "").pages)
        assertEquals(0f, spec(""""mode": "cover_static"""", """"page_bg": "same"""").playerCover.warp, 0f)
        // One color, and the accent over one.
        assertEquals(BackdropKind.Plain, spec(""""mode": "kawarp"""", """"page_bg": "solid"""").pages)
        assertEquals(BackdropKind.Accent, spec(""""mode": "accent_gradient"""", """"page_bg": "same"""").pages)
        // The shade over Now Playing, from either way of saying it.
        assertEquals(0.1f to 0.5f, spec(""""scrim": 0.3, "scrim_gradient": [0.1, 0.5]""", "").shade)
        val (top, low) = spec(""""scrim": 0.5""", "").shade
        assertEquals(0.3f, top, 0.001f)
        assertEquals(0.7f, low, 0.001f)
    }

    /** Whatever a theme asks for, nothing new moves until "Moving background" is on. */
    @Test
    fun nothingFlowsUntilItIsPicked() {
        val warped = theme(""", "background": { "mode": "kawarp" }, "app": { "page_bg": "same" }""")
        assertEquals(false, specOf(Look(), true).flows)
        assertEquals(false, specOf(Look(theme = warped), true).flows)
        assertEquals(false, specOf(Look(background = LookBackground.Cover), true).flows)
        assertEquals(true, specOf(Look(theme = warped, flows = true), true).flows)
    }

    @Test
    fun theBuiltInOnes() {
        val classic = specOf(Look(theme = BuiltInThemes.classic), true)
        assertEquals(Color(0xFFFF3048), classic.accent)
        assertEquals(Color(0xFF0C0A0E), classic.colors.bg)
        assertEquals(BackdropKind.Accent, classic.pages)
        assertEquals(BackdropKind.Accent, classic.player)
        assertTrue(BuiltInThemes.all.map { it.id }.let { it == it.distinct() })
    }

    @Test
    fun colorsAreWrittenAsTheyAreRead() {
        for (rgb in FixedAccents + 0 + 0x00000F + 0xFFFFFF) assertEquals(rgb, ThemeFile.rgb(hex(rgb)))
        assertEquals("#00000f", hex(0x0F))
        assertEquals(Color(0xFF00000F), opaque(0x0F))
    }
}
