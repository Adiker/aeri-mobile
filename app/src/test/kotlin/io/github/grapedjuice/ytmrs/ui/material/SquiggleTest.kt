package io.github.grapedjuice.ytmrs.ui.material

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class SquiggleTest {
    /** The wave is cut where the line starts, however far along it that is. */
    @Test
    fun theStartOfTheLineIsFoundOnTheWave() {
        assertEquals(30f, alongTo(30f, 100f) { it }, 0.01f)
        assertEquals(0f, alongTo(-5f, 100f) { it }, 0.01f)
        assertEquals(100f, alongTo(500f, 100f) { it }, 0.01f)
        // A place on a wave: x goes up all the way, but not evenly.
        val x = { d: Float -> d + 0.5f * sin(d / 10f * 2f * PI.toFloat()) }
        val d = alongTo(20f, 100f, x)
        assertEquals(20f, x(d), 0.01f)
    }
}
