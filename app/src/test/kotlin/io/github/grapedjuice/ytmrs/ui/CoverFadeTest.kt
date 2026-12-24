package io.github.grapedjuice.ytmrs.ui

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
    fun theBlurredCopyEndsClear() {
        assertEquals(0.8f, CoverFade.mist(0f), 0.001f)
        assertEquals(0.8f, CoverFade.mist(0.6f), 0.001f)
        assertEquals(0.4f, CoverFade.mist(0.8f), 0.001f)
        assertEquals(0f, CoverFade.mist(1f), 0.001f)
    }
}
