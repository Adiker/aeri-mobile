package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the choices in Settings turn into. */
class LookTest {
    private val material = Look(style = LookStyle.Material)
    private val glass = Look(style = LookStyle.Glass)

    /** Aeri down to its numbers: whoever changes one of them means to change how the app looks. */
    @Test
    fun aeriIsBlackWithARedAccent() {
        val aeri = ThemeSpec(
            style = LookStyle.Aeri,
            tone = Tone.Black,
            accent = Color(0xFFFF3048),
            colors = FixedColors(),
            corners = Corners(card = 0.6f, cover = 1f, thumb = 0.625f, panel = 0.875f, sheet = 0.75f, bar = 0.75f, button = 1f),
            pages = BackdropKind.Accent,
            player = BackdropKind.Accent,
            pagesCover = CoverLook(warp = 0f, speed = 1f, zoom = 1.2f, saturation = 1.5f, contrast = 1f, level = 0.5f),
            playerCover = CoverLook(warp = 1f, speed = 1f, zoom = 1.2f, saturation = 1.5f, contrast = 1f, level = 0.25f),
            shade = 0.18f to 0.42f,
            wash = 0.18f,
            nowPlaying = PlayerLook(),
        )
        assertEquals(LookStyle.Aeri, Look().style)
        // Whatever the phone is, and whatever mode was picked for another look.
        for (mode in LookMode.entries) for (dark in listOf(true, false)) assertEquals(aeri, specOf(Look(mode = mode), dark))
        val cover = CoverColors(Color(0xFF2040A0), Color(0xFF4FA8FF), brightness = 0.5f)
        val t = Palette.tokens(cover, aeri)
        assertEquals(Color.Black, t.bg)
        assertEquals(Color.Black, t.bgTop)
        assertEquals(Color(0xFFFF3048), t.accent)
        // Nothing of the cover's color in what shows.
        val none = Palette.tokens(null, aeri)
        for (part in listOf(Tokens::menu, Tokens::miniBg, Tokens::navBg, Tokens::text, Tokens::dim, Tokens::accentText, Tokens::npTop, Tokens::npMid, Tokens::npLow)) assertEquals(part.name, part.get(none), part.get(t))
        for (light in listOf(t.tint1, t.tint2, t.tint3, t.npLight1, t.npLight2, t.npLight3)) assertEquals(0f, light.alpha, 0f)
    }

    @Test
    fun modes() {
        for (look in listOf(material, glass)) {
            fun tone(mode: LookMode, systemDark: Boolean) = specOf(look.copy(mode = mode), systemDark).tone
            assertEquals(Tone.Light, tone(LookMode.System, false))
            assertEquals(Tone.Dark, tone(LookMode.System, true))
            assertEquals(Tone.Light, tone(LookMode.Light, true))
            assertEquals(Tone.Dark, tone(LookMode.Dark, false))
            assertEquals(Tone.Black, tone(LookMode.Black, false))
        }
    }

    @Test
    fun whatIsDrawnKnowsItsLook() {
        for (style in LookStyle.entries) assertEquals(style, specOf(Look(style = style), true).style)
    }

    @Test
    fun aSavedLookIsFoundAgain() {
        for (style in LookStyle.entries) assertEquals(style, LookStyle.of(style.id))
        assertEquals(listOf("aeri", "material", "glass"), LookStyle.entries.map { it.id })
        for (other in listOf(null, "", "classic", "Material")) assertEquals(LookStyle.Aeri, LookStyle.of(other))
    }

    @Test
    fun theAccentIsTheLooksUntilOneIsPicked() {
        assertEquals(Color(0xFFFF3048), specOf(Look(), true).accent)
        for (style in LookStyle.entries) {
            assertNull(specOf(Look(style = style, accent = AccentChoice.Cover), true).accent)
            assertEquals(Color(0xFF4FA8FF), specOf(Look(style = style, accent = AccentChoice.Fixed(0x4FA8FF)), true).accent)
        }
    }

    @Test
    fun cornersAreTheLooksTimesTheChoice() {
        val own = specOf(Look(), true).corners
        assertEquals(own * 0.5f, specOf(Look(rounding = Rounding.Small), true).corners)
        assertEquals(0.6f * Rounding.Round.times, specOf(Look(rounding = Rounding.Round), true).corners.card, 0.001f)
        assertEquals(Corners(0f, 0f, 0f, 0f, 0f, 0f, 0f), specOf(Look(rounding = Rounding.Square), true).corners)
    }

    @Test
    fun aPickedBackgroundWinsOverTheLooks() {
        for (style in LookStyle.entries) {
            val lights = specOf(Look(style = style, background = LookBackground.Drifting), true)
            assertEquals(BackdropKind.Lights, lights.pages)
            assertEquals(BackdropKind.Lights, lights.player)
            val plain = specOf(Look(style = style, background = LookBackground.Plain), true)
            assertEquals(BackdropKind.Plain, plain.pages)
            assertEquals(BackdropKind.Plain, plain.player)
        }
    }

    /** What is saved by its name still means what it did, but for the lights: those were the design's own background, which is the fade now. */
    @Test
    fun aSavedBackgroundIsFoundAgain() {
        for (b in LookBackground.entries) assertEquals(b, LookBackground.saved(b.name))
        assertEquals(LookBackground.Fade, LookBackground.saved("Lights"))
        assertEquals(LookBackground.Theme, LookBackground.saved(null))
        assertEquals(LookBackground.Theme, LookBackground.saved("Something else"))
    }

    /** Nothing new moves until "Theme motion" is on. */
    @Test
    fun nothingMovesUntilItIsPicked() {
        for (style in LookStyle.entries) {
            assertEquals(false, specOf(Look(style = style, background = LookBackground.Cover), true).moves)
            assertEquals(true, specOf(Look(style = style, moves = true), true).moves)
        }
    }

    @Test
    fun aRecordComesBackUprightTheShortWay() {
        assertEquals(90f, turnAt(90f, 1f), 0.001f)
        assertEquals(-90f, turnAt(270f + 3 * 360f, 1f), 0.001f)
        assertEquals(-45f, turnAt(270f, 0.5f), 0.001f)
        assertEquals(0f, turnAt(200f, 0f), 0.001f)
        // Round, its corners are cut off anyway; square, a turned one has to be larger to fill its place.
        assertEquals(1f, turnedScale(45f, 1f), 0.001f)
        assertEquals(1.4142f, turnedScale(45f, 0f), 0.001f)
        assertEquals(1f, turnedScale(-90f, 0f), 0.001f)
    }

    @Test
    fun sungLyricsInAThemesColor() {
        assertEquals(Color(0xFFFFD070), Palette.tokens(null, ThemeSpec(colors = FixedColors(sung = Color(0xFFFFD070)))).lit)
        assertEquals(Color.White, Palette.tokens(null).lit)
        // A dark one is lightened until it reads.
        val dark = Palette.tokens(null, ThemeSpec(colors = FixedColors(sung = Color(0xFF200000)))).lit
        assertTrue(Palette.contrast(dark, CoverBlur.gray(CoverBlur.PLAYER_MOST)) >= 4.48)
    }

    @Test
    fun colorsAreWrittenAsTheyAreRead() {
        for (rgb in FixedAccents + 0 + 0x00000F + 0xFFFFFF) assertEquals(rgb, rgbOf(hex(rgb)))
        assertEquals("#00000f", hex(0x0F))
        for (other in listOf("", "cover", "#fff", "#gggggg", "ff3048")) assertNull(other, rgbOf(other))
        assertEquals(Color(0xFF00000F), opaque(0x0F))
    }
}
