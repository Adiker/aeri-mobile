package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cover at the top of a page: whole at rest, gone before the title is, and its blurred copy faded out by its end. */
class CoverFadeTest {
    @Test
    fun atRestAllOfItShows() {
        assertEquals(0f, CoverFade.travel(0f), 0f)
        assertEquals(1f, CoverFade.left(0f), 0f)
        // Pulled down past the top.
        assertEquals(1f, CoverFade.left(-40f), 0f)
        // The first bit of scrolling only moves it.
        assertEquals(1f, CoverFade.left(60f), 0.001f)
    }

    @Test
    fun itFadesOutAsThePageScrolls() {
        var last = 1f
        for (y in 0..400 step 10) {
            val now = CoverFade.left(y.toFloat())
            assertTrue(now <= last)
            last = now
        }
        assertEquals(0.538f, CoverFade.left(150f), 0.01f)
        assertEquals(0f, CoverFade.left(255f), 0.001f)
        // The header is off the screen.
        assertEquals(0f, CoverFade.left(1e7f), 0f)
    }

    @Test
    fun theClockReadsOnAnyCover() {
        val covers = listOf(null, CoverColors(Color(0xFF4A4A4E), Color(0xFFECEAEE), neutral = true)) +
            (0 until 360 step 15).flatMap { h -> listOf(0.15f, 0.5f, 1f).map { s -> CoverColors(Palette.hslColor(h.toFloat(), s, 0.45f), Palette.hslColor(h + 40f, 0.9f, 0.6f)) } }
        for (tone in Tone.entries) for (cover in covers) {
            val t = Palette.tokens(cover, ThemeSpec(tone = tone))
            // The status bar's icons, and the worst that can be under them.
            val icons = if (t.light) Color.Black else Color.White
            for (page in listOf(t.bgTop, t.bg)) for ((at, strength) in CoverFade.shade(40f)) {
                if (at > 40f / 104f + 0.001f) continue
                val c = Palette.contrast(icons, page.copy(alpha = strength).compositeOver(icons))
                assertTrue("$c to 1 on $page in $tone", c >= 4.5)
            }
        }
    }

    @Test
    fun theShadeOverTheCoverHasNoEdge() {
        for (bar in listOf(0f, 24f, 52f)) {
            val shade = CoverFade.shade(bar)
            assertEquals(0f, shade.first().first, 0f)
            assertEquals(1f, shade.last().first, 0.0001f)
            assertEquals(0f, shade.last().second, 0.0001f)
            assertTrue(shade.toList().zipWithNext().all { (a, b) -> a.first <= b.first && a.second >= b.second })
            // It leaves slowly, and arrives slowly at the end.
            assertTrue(shade[1].second - shade[2].second < 0.04f)
            assertTrue(shade[shade.size - 2].second < 0.04f)
        }
    }

    @Test
    fun theBlurredCopyEndsClear() {
        assertEquals(0.8f, CoverFade.mist(0f), 0.001f)
        assertEquals(0.8f, CoverFade.mist(0.6f), 0.001f)
        assertEquals(0.4f, CoverFade.mist(0.8f), 0.001f)
        assertEquals(0f, CoverFade.mist(1f), 0.001f)
    }
}
