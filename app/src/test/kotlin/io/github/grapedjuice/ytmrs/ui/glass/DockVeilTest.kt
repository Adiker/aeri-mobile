package io.github.grapedjuice.ytmrs.ui.glass

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the page fades behind the Liquid Glass look's dock. */
class DockVeilTest {
    @Test
    fun `it only gets stronger on the way down, wherever the mini player is`() {
        for (light in listOf(false, true)) for (step in 0..10) {
            val stops = dockVeil(step / 10f, light)
            for ((a, b) in stops.zipWithNext()) assertTrue("$light $step: $a then $b", b.first >= a.first && b.second >= a.second - 1e-4f)
        }
    }

    @Test
    fun `on a light page the text between the bars fades further, and the tab bar still shows some`() {
        val light = dockVeil(0f, light = true).toMap()
        val dark = dockVeil(0f, light = false).toMap()
        for (at in listOf(88.dp, 152.dp)) {
            assertTrue(light.getValue(at) in 0.72f..0.78f)
            assertTrue(light.getValue(at) > dark.getValue(at))
        }
    }
}
