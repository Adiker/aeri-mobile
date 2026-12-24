package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The background behind the pages: one for all of them, as strong whatever the cover, with no line in it. */
class PageFadeTest {
    private val covers: List<CoverColors?> = buildList {
        add(null)
        add(CoverColors(Color(0xFF4A4A4E), Color(0xFFECEAEE), neutral = true))
        for (h in 0 until 360 step 30) for (s in listOf(0.15f, 0.6f, 1f)) for (l in listOf(0.12f, 0.45f, 0.85f)) {
            add(CoverColors(Palette.hslColor(h.toFloat(), s, l), Palette.hslColor(h + 40f, 0.9f, 0.6f)))
        }
    }

    /** Relative luminance, 0 to 1. */
    private fun light(c: Color): Double = Palette.contrast(c, Color.Black) * 0.05 - 0.05

    private fun off(a: Color, b: Color): Float = maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    @Test
    fun everyCoverTintsAsMuch() {
        for (cover in covers) {
            val t = Palette.tokens(cover)
            assertEquals("the pages, $cover", 0.0215, light(t.bgTop), 0.0008)
            assertEquals("Now Playing, $cover", 0.049, light(t.npTop), 0.0015)
            // In the cover's own hue; a black and white one in none.
            if (cover == null) continue
            if (cover.neutral) {
                assertEquals(0f, Palette.hsl(t.bgTop).second, 0f)
            } else {
                val turn = abs((Palette.hsl(t.bgTop).first - Palette.hsl(cover.seed).first + 540f) % 360f - 180f)
                assertTrue("$cover: $turn", turn < 8f)
            }
        }
    }

    /** An album, an artist and a mood have their own accent, and stand on what is behind every other page. */
    @Test
    fun everyPageStandsOnTheSameBackground() {
        for (tone in Tone.entries) for (kind in BackdropKind.entries) for (playing in covers.filterIndexed { i, _ -> i < 2 || i % 9 == 0 }) {
            val spec = ThemeSpec(tone = tone, pages = kind, player = kind)
            val app = Palette.tokens(playing, spec)
            for (own in covers.filterIndexed { i, _ -> i < 2 || i % 7 == 0 }) {
                val colors = Palette.tokens(own, spec)
                val page = Palette.onPage(colors, app, spec)
                assertEquals(app.bg, page.bg)
                assertEquals(app.bgTop, page.bgTop)
                assertEquals(app.fade, page.fade)
                assertEquals(listOf(app.tint1, app.tint2, app.tint3), listOf(page.tint1, page.tint2, page.tint3))
                assertEquals(colors.accent, page.accent)
                // Its text reads there, on the page and on a raised box.
                val top = when {
                    kind != BackdropKind.Cover || tone == Tone.Black -> app.bgTop
                    tone == Tone.Light -> CoverBlur.gray(CoverBlur.LIGHT_LEAST)
                    else -> CoverBlur.gray(CoverBlur.PAGE_MOST)
                }
                for (on in listOf(top, app.bg, page.surface.compositeOver(top))) {
                    reads("text", page.text, on, 7.0)
                    reads("dim", page.dim, on)
                    reads("faint", page.faint, on)
                    reads("accent text", page.accentText, on)
                }
            }
        }
    }

    @Test
    fun textReadsAtTheTopOfThePagesAndOfNowPlaying() {
        for (tone in Tone.entries) for (cover in covers) {
            val t = Palette.tokens(cover, ThemeSpec(tone = tone))
            for (page in listOf(t.bgTop, t.bg)) for (on in listOf(page, t.surface.compositeOver(page))) {
                reads("text", t.text, on, 7.0)
                reads("dim", t.dim, on)
                reads("faint", t.faint, on)
                reads("accent text", t.accentText, on)
            }
            for (on in listOf(t.npTop, t.npMid, t.npLow)) {
                reads("np text", t.npText, on, 7.0)
                reads("np dim", t.npDim, on)
            }
        }
    }

    private fun reads(what: String, text: Color, on: Color, min: Double = 4.5) {
        val c = Palette.contrast(text.compositeOver(on), on)
        assertTrue("$what: $c to 1, $text on $on", c >= min - 0.02)
    }

    @Test
    fun theFadeHasNoStepInIt() {
        assertEquals(1f, PageFade.at(0f), 0f)
        assertEquals(1f, PageFade.at(-200f), 0f)
        assertEquals(0f, PageFade.at(PageFade.HEIGHT), 0f)
        assertEquals(0f, PageFade.at(5000f), 0f)
        // Always less of it further down, never by much, and next to nothing at both ends.
        for (y in 1..PageFade.HEIGHT.toInt()) {
            val step = PageFade.at(y - 1f) - PageFade.at(y.toFloat())
            assertTrue("$y: $step", step >= 0f && step < 0.004f)
        }
        assertTrue(1f - PageFade.at(4f) < 0.001f)
        assertTrue(PageFade.at(PageFade.HEIGHT - 4f) < 0.001f)
    }

    /** What is drawn, a gradient through a few colors, is the curve to within one step of a screen's colors, and ends in the base exactly. */
    @Test
    fun theGradientFollowsTheCurve() {
        for (tone in listOf(Tone.Dark, Tone.Light)) for (cover in covers) {
            val t = Palette.tokens(cover, ThemeSpec(tone = tone))
            val stops = PageFade.stops(t.bgTop, t.bg)
            assertEquals(0f to t.bgTop, stops.first())
            assertEquals(1f to t.bg, stops.last())
            for (y in 0..PageFade.HEIGHT.toInt() step 3) {
                val at = y / PageFade.HEIGHT
                val i = stops.indexOfLast { it.first <= at }.coerceAtMost(stops.size - 2)
                val (a, from) = stops[i]
                val (b, to) = stops[i + 1]
                val k = (at - a) / (b - a)
                fun drawn(pick: (Color) -> Float) = pick(from) + (pick(to) - pick(from)) * k
                fun wanted(pick: (Color) -> Float) = pick(t.bg) + (pick(t.bgTop) - pick(t.bg)) * PageFade.at(y.toFloat())
                for (pick in listOf<(Color) -> Float>({ it.red }, { it.green }, { it.blue })) assertEquals("$y dp, $cover", wanted(pick), drawn(pick), 1f / 255f)
            }
        }
    }

    /** The bands that hide what scrolls under the status bar are the background itself, wherever on the screen they are. */
    @Test
    fun aVeilCantBeSeenOnTheBackground() {
        val t = Palette.tokens(covers[40])
        for ((y, tall) in listOf(0f to 50f, 0f to 76f, 92f to 118f, 300f to 200f, -250f to 420f)) {
            val stops = PageFade.veil(t.bgTop, t.bg, y, tall, listOf(0f to 1f, 0.52f to 1f, 0.72f to 0.7f, 1f to 0f))
            assertEquals(0f, stops.first().first, 0f)
            assertEquals(1f, stops.last().first, 0f)
            assertEquals(0f, stops.last().second.alpha, 0f)
            for (i in 1 until stops.size) {
                assertTrue(stops[i].first > stops[i - 1].first)
                assertTrue((stops[i].first - stops[i - 1].first) * tall <= PageFade.HEIGHT / 14 + 0.01f)
            }
            for ((at, color) in stops) {
                assertTrue("$y $at", off(PageFade.color(t.bgTop, t.bg, y + at * tall), color) < 0.001f)
                if (at <= 0.52f) assertEquals(1f, color.alpha, 0f)
            }
        }
        // On one flat color it is that color, in as few pieces as it takes.
        assertEquals(listOf(0f to Color.Black, 1f to Color.Black.copy(alpha = 0f)), PageFade.veil(Color.Black, Color.Black, 0f, 900f, listOf(0f to 1f, 1f to 0f)))
    }

    /** What a theme or the setting has in the fade's place is all there is: no fade under it. */
    @Test
    fun otherBackgroundsHaveNoFade() {
        val cover = covers[20]
        fun of(kind: BackdropKind, tone: Tone = Tone.Dark) = Palette.tokens(cover, ThemeSpec(tone = tone, pages = kind, player = kind))
        for (kind in listOf(BackdropKind.Plain, BackdropKind.Cover, BackdropKind.Lights)) for (tone in Tone.entries) assertEquals(of(kind, tone).bg, of(kind, tone).bgTop)
        for (kind in BackdropKind.entries) assertEquals(Color.Black, of(kind, Tone.Black).bgTop)
        assertTrue(of(BackdropKind.Lights).tint1.alpha > 0f && of(BackdropKind.Lights).npLight1.alpha > 0f)
        assertTrue(light(of(BackdropKind.Accent).bgTop) > light(of(BackdropKind.Accent).bg))
    }
}
