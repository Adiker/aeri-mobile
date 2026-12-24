package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The colors: the default look stays the design's own, and every other look can be read. */
class PaletteTest {
    /** Covers of every hue, dull and strong, dark and bright, and the two that have none. */
    private val covers: List<CoverColors?> = buildList {
        add(null)
        add(CoverColors(Color(0xFF4A4A4E), Color(0xFFECEAEE), neutral = true))
        for (h in 0 until 360 step 15) for (s in listOf(0.15f, 0.5f, 1f)) for (l in listOf(0.15f, 0.45f, 0.8f)) {
            add(CoverColors(Palette.hslColor(h.toFloat(), s, l), Palette.hslColor(h + 40f, 0.9f, 0.6f)))
        }
    }

    private val accents = listOf(null, Color(0xFFFF3048), Color(0xFFFFB347), Color(0xFF3FD49A), Color(0xFF4FA8FF), Color(0xFF9B6BFF), Color.White, Color.Black)

    private fun same(what: String, want: Color, got: Color) {
        val off = maxOf(abs(want.red - got.red), abs(want.green - got.green), abs(want.blue - got.blue), abs(want.alpha - got.alpha))
        assertTrue("$what: wanted $want, got $got", off < 0.005f)
    }

    /** What the app drew before there were looks to pick from, written out once more. */
    @Test
    fun theDefaultLookIsTheDesign() {
        for (cover in covers) {
            val t = Palette.tokens(cover)
            val seed = cover?.seed ?: Color(0xFF8A2433)
            val accent = cover?.accent ?: Color(0xFFFF3048)
            val (h, s0) = Palette.hsl(seed)
            val s = s0.coerceIn(0.22f, 0.62f)
            val gray = cover?.neutral == true
            val bg = if (cover == null) Color(0xFF0C0A0E) else if (gray) Palette.hslColor(0f, 0f, 0.075f) else Palette.hslColor(h, s * 0.55f, 0.085f)
            val menu = if (cover == null) Color(0xFF26222A) else if (gray) Palette.hslColor(0f, 0f, 0.14f) else Palette.hslColor(h, s * 0.42f, 0.145f)
            val text = if (cover == null) Color(0xFFF2F0F5) else if (gray) Palette.hslColor(0f, 0f, 0.965f) else Palette.hslColor(h, 0.4f, 0.965f)
            val dim = if (cover == null) Color(0xFFB2ACBA) else if (gray) Palette.hslColor(0f, 0f, 0.76f) else Palette.hslColor(h, 0.18f, 0.77f)
            val surface = if (cover == null) Color.White.copy(alpha = 0.07f) else (if (gray) Palette.hslColor(0f, 0f, 0.74f) else Palette.hslColor(h, 0.45f, 0.72f)).copy(alpha = 0.085f)
            val third = if (gray) Palette.hslColor(0f, 0f, 0.3f) else Palette.hslColor(h + 26f, 0.58f, 0.44f)
            same("bg", bg, t.bg)
            same("menu", menu, t.menu)
            same("text", text, t.text)
            same("dim", dim, t.dim)
            same("surface", surface, t.surface)
            same("navBg", Palette.mix(menu, bg, 0.3f), t.navBg)
            same("miniBg", Palette.mix(menu, t.accent, 0.1f), t.miniBg)
            same("glow1", (cover?.seed ?: accent).copy(alpha = 0.4f), t.glow1)
            same("glow2", (cover?.accent ?: seed).copy(alpha = 0.3f), t.glow2)
            same("npTop", Palette.mix(seed, Color(0xFF1A0F0C), 0.45f), t.npTop)
            same("npMid", Palette.mix(seed, bg, 0.8f), t.npMid)
            same("npLight1", seed.copy(alpha = 0.7f), t.npLight1)
            same("npLight2", accent.copy(alpha = 0.7f), t.npLight2)
            same("npLight3", third.copy(alpha = 0.7f), t.npLight3)
            same("tint1", seed.copy(alpha = 0.5f), t.tint1)
            same("tint2", accent.copy(alpha = 0.425f), t.tint2)
            same("tint3", third.copy(alpha = 0.3f), t.tint3)
            assertEquals(0f, t.wash.alpha, 0f)
            same("own1", seed.copy(alpha = 0.7f), t.own1)
            same("own2", accent.copy(alpha = 0.32f), t.own2)
            same("own3", third.copy(alpha = 0.18f), t.own3)
            same("npText", Color.White, t.npText)
            same("npDim", Color.White.copy(alpha = 0.78f), t.npDim)
            same("press", Color.White.copy(alpha = 0.08f), t.press)
            assertEquals(1f, t.shadow, 0f)
            assertFalse(t.light)
        }
        assertEquals(Corners(), ThemeSpec().corners)
        assertEquals(12f, 12f * ThemeSpec().corners.thumb, 0f)
        assertEquals(null, ThemeSpec().font)
    }

    private fun reads(what: String, text: Color, on: Color, min: Double = 4.5) {
        val c = Palette.contrast(text.compositeOver(on), on)
        assertTrue("$what: $c to 1, $text on $on", c >= min - 0.02)
    }

    @Test
    fun lightPagesCanBeRead() {
        for (cover in covers) for (accent in accents) {
            val t = Palette.tokens(cover, ThemeSpec(tone = Tone.Light, accent = accent))
            assertTrue(t.light)
            // Under text: the bare page, the page where a light is strongest, the page's own tint with a light on it, a menu.
            val pages = listOf(t.bg, t.glow1.compositeOver(t.bg), t.tint1.compositeOver(t.bg), t.tint1.compositeOver(t.own1.compositeOver(t.bg)), t.menu, t.miniBg, t.navBg)
            for (page in pages) for (on in listOf(page, t.surface.compositeOver(page), t.surface2.compositeOver(page))) {
                reads("text", t.text, on, 7.0)
                reads("dim", t.dim, on)
                reads("faint", t.faint, on)
                reads("accent", t.accent, on)
                reads("accent text", t.accentText, on)
                reads("error", t.error, on)
            }
            reads("onAccent", t.onAccent, t.accent)
            reads("chosen chip", t.chipSelFg, t.chipSelBg, 7.0)
            reads("undo", t.accentOnDark, t.toastBg)
            // Now Playing, where its lights are strongest, under its pale scrim.
            for (base in listOf(t.npTop, t.npMid)) for (light in listOf(t.npLight1, t.npLight2, t.npLight3)) {
                val on = t.npShade1.compositeOver(light.compositeOver(base))
                reads("np text", t.npText, on, 7.0)
                reads("np dim", t.npDim, on)
                reads("np accent", t.accent, on, 3.0)
            }
        }
    }

    /** The blurred cover and the accent behind the pages and Now Playing, as bright (or, on light pages, as dark) as they get. */
    @Test
    fun everyBackdropCanBeReadOn() {
        for (kind in listOf(BackdropKind.Cover, BackdropKind.Accent)) for (tone in listOf(Tone.Dark, Tone.Light)) for (cover in covers) for (accent in accents) {
            val t = Palette.tokens(cover, ThemeSpec(tone = tone, accent = accent, pages = kind, player = kind))
            // Without a cover there is nothing to blur, and the lights are back.
            if (kind == BackdropKind.Cover && cover == null) {
                assertEquals(Palette.tokens(null, ThemeSpec(tone = tone, accent = accent)), t)
                continue
            }
            assertEquals(0f, t.tint1.alpha + t.tint2.alpha + t.tint3.alpha + t.glow1.alpha + t.npLight1.alpha + t.npEdge.alpha, 0f)
            val light = tone == Tone.Light
            val page = when {
                kind == BackdropKind.Accent -> t.wash.compositeOver(t.bg)
                light -> CoverBlur.gray(CoverBlur.LIGHT_LEAST)
                else -> CoverBlur.gray(CoverBlur.PAGE_MOST)
            }
            for (on in listOf(page, t.surface.compositeOver(page))) {
                reads("text", t.text, on, 7.0)
                reads("dim", t.dim, on)
                reads("faint", t.faint, on)
                if (light || kind == BackdropKind.Cover) reads("accent", t.accent, on)
            }
            val np = if (kind == BackdropKind.Accent) t.npTop else if (light) page else CoverBlur.gray(CoverBlur.PLAYER_MOST)
            reads("np text", t.npText, np, 7.0)
            reads("np dim", t.npDim, np)
        }
    }

    /** Accents on a phone's screen that small text could not be read in, and how much each stood out from what was behind it. */
    private val measured = listOf(
        Color(0xFF5A4DA1) to listOf(2.65, 2.52),
        Color(0xFF276AA2) to listOf(3.19, 2.70),
        Color(0xFF206EA0) to listOf(3.30, 3.27, 2.60, 2.78),
        Color(0xFFE0241D) to listOf(3.94, 3.54),
        Color(0xFF865325) to listOf(2.82),
        // And two that could.
        Color(0xFFDFEBFB) to listOf(15.2, 13.3),
        Color(0xFFFFC9CD) to listOf(12.9, 7.7),
    )

    @Test
    fun textInTheAccentReadsWhereItDidNot() {
        for ((accent, stoodOut) in measured) for (seed in listOf(accent, Palette.mix(accent, Color.Black, 0.3f))) {
            val t = Palette.tokens(CoverColors(seed, accent))
            // What is filled with it stays as it was.
            assertEquals(accent, t.accent)
            val light = Palette.contrast(accent, Color.Black) * 0.05
            for (was in stoodOut) reads("accent text", t.accentText, CoverBlur.gray((light / was - 0.05).toFloat()))
        }
    }

    @Test
    fun textInTheAccentReadsOnPagesCardsAndSheets() {
        for (tone in Tone.entries) for (kind in BackdropKind.entries) for (cover in covers + measured.map { CoverColors(it.first, it.first) }) for (accent in accents) {
            val t = Palette.tokens(cover, ThemeSpec(tone = tone, accent = accent, pages = kind, player = kind))
            val page = when {
                kind != BackdropKind.Cover || cover == null || tone == Tone.Black -> t.wash.compositeOver(t.bg)
                tone == Tone.Light -> CoverBlur.gray(CoverBlur.LIGHT_LEAST)
                else -> CoverBlur.gray(CoverBlur.PAGE_MOST)
            }
            val under = listOf(t.tint1, t.tint2, t.tint3, t.glow1, t.glow2).map { it.compositeOver(page) } + page + t.menu + t.miniBg
            val box = if (t.light) t.surface2 else t.surface
            for (on in under.flatMap { listOf(it, box.compositeOver(it)) } + t.accentSoft.compositeOver(page) + t.accentSoft.compositeOver(t.menu)) {
                // White is the lightest there is, for the few covers whose own lights are too bright for it.
                reads("accent text", t.accentText, on, if (t.light) 4.5 else minOf(4.5, Palette.contrast(Color.White, on)))
            }
            // Icons are on a square of the soft accent, too.
            for (on in listOf(t.surface.compositeOver(page), t.menu)) reads("icon", t.accentText, t.accentSoft.compositeOver(on), 3.0)
        }
    }

    @Test
    fun blackIsBlackAndCanBeRead() {
        for (cover in covers) for (accent in accents - Color.Black) {
            val t = Palette.tokens(cover, ThemeSpec(tone = Tone.Black, accent = accent))
            assertEquals(Color.Black, t.bg)
            assertEquals(0f, t.tint1.alpha + t.tint2.alpha + t.tint3.alpha + t.glow1.alpha + t.glow2.alpha, 0f)
            for (on in listOf(t.bg, t.menu, t.surface2.compositeOver(t.bg))) {
                reads("dim", t.dim, on)
                // The same rule as the default look: a luma of 90 at least, for icons and controls.
                reads("accent", t.accent, on, 2.7)
                reads("accent text", t.accentText, on)
            }
        }
    }

    @Test
    fun aThemesOwnColorsAreKeptReadable() {
        val odd = listOf(Color.White, Color.Black, Color(0xFF00FF00), Color(0xFF1A1110), Color(0xFF0000FF), Color(0xFF808080))
        for (bg in odd) for (text in odd) for (menu in odd) {
            val t = Palette.tokens(covers[5], ThemeSpec(colors = FixedColors(bg = bg, text = text, dim = text, menu = menu, mini = menu)))
            reads("text", t.text, t.bg, 7.0)
            reads("dim", t.dim, t.bg)
            reads("faint", t.faint, t.bg)
        }
        // A dark one is taken as it is.
        val t = Palette.tokens(null, ThemeSpec(colors = FixedColors(bg = Color(0xFF1A1110), text = Color(0xFFF1DEDC), dim = Color(0xFFD8C2BF))))
        assertEquals(Color(0xFF1A1110), t.bg)
        assertEquals(Color(0xFFF1DEDC), t.text)
        assertEquals(Color(0xFFD8C2BF), t.dim)
    }

    @Test
    fun oneAccentForEveryCoverLeavesThePagesTinted() {
        val cover = covers.last()
        val t = Palette.tokens(cover, ThemeSpec(accent = Color(0xFF4FA8FF)))
        val own = Palette.tokens(cover)
        assertEquals(Color(0xFF4FA8FF), t.accent)
        assertEquals(own.bg, t.bg)
        assertEquals(own.tint2, t.tint2)
    }

    @Test
    fun cornersScale() {
        assertEquals(Corners(), Corners() * 1f)
        assertEquals(0f, (Corners(card = 1.2f) * 0f).card, 0f)
        assertEquals(10f, 20 * (Corners() * 0.5f).card, 0f)
    }

    /** "Plain" behind Now Playing: one color from top to bottom, with nothing drawn over it. */
    @Test
    fun aPlainPlayerIsOneColor() {
        for (tone in Tone.entries) for (cover in covers) {
            val t = Palette.tokens(cover, ThemeSpec(tone = tone, player = BackdropKind.Plain))
            assertEquals(t.bg, t.npTop)
            assertEquals(t.bg, t.npMid)
            assertEquals(t.bg, t.npLow)
            for (c in listOf(t.npLight1, t.npLight2, t.npLight3, t.npEdge, t.npShade1, t.npShade2, t.npShade3)) assertEquals(0f, c.alpha, 0f)
            reads("npText", t.npText, t.npTop)
        }
        val own = ThemeSpec(player = BackdropKind.Plain, colors = FixedColors(player = Color(0xFF101418)))
        assertEquals(Color(0xFF101418), Palette.tokens(null, own).npTop)
    }

    @Test
    fun brightCoversAreDimmedAndDarkOnesAreNot() {
        val spec = ThemeSpec(dimBright = true)
        fun cover(bright: Float) = CoverColors(Color(0xFF806040), Color(0xFFFFC080), brightness = bright)
        assertEquals(Palette.tokens(cover(0.3f)), Palette.tokens(cover(0.3f), spec))
        val was = Palette.tokens(cover(1f))
        val now = Palette.tokens(cover(1f), spec)
        assertTrue(now.tint1.alpha < was.tint1.alpha)
        assertTrue(now.npShade3.alpha > was.npShade3.alpha)
        assertEquals(was.text, now.text)
        assertEquals(Palette.tokens(null), Palette.tokens(null, spec))
    }

    @Test
    fun howBrightACoverIs() {
        assertEquals(1f, Palette.fromPixels(IntArray(16) { -1 })!!.brightness, 0.01f)
        assertEquals(0f, Palette.fromPixels(IntArray(16) { 0xFF shl 24 })!!.brightness, 0.01f)
        assertEquals(0.299f, Palette.fromPixels(IntArray(16) { 0xFFFF0000.toInt() })!!.brightness, 0.01f)
    }
}
