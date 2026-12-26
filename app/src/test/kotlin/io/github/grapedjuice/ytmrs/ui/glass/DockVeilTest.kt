package io.github.grapedjuice.ytmrs.ui.glass

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the page fades behind the Liquid Glass look's dock. */
class DockVeilTest {
    /** The tab bar's lower edge at the normal text size, and with large text. */
    private val lows = listOf(152.dp, 170.dp)

    private fun List<Pair<Dp, Float>>.between(from: Dp, to: Dp) = filter { it.first >= from && it.first <= to }.map { it.second }

    @Test
    fun `on a dark page it only gets stronger on the way down, wherever the mini player is`() {
        for (low in lows) for (step in 0..10) {
            val stops = dockVeil(step / 10f, light = false, low)
            for ((a, b) in stops.zipWithNext()) assertTrue("$low $step: $a then $b", b.first > a.first && b.second >= a.second - 1e-4f)
        }
    }

    @Test
    fun `on a light page it gets weaker only behind the tab bar, and little`() {
        for (low in lows) for (step in 0..10) {
            val stops = dockVeil(step / 10f, light = true, low)
            for ((a, b) in stops.zipWithNext()) {
                val behindTabs = a.first >= low - 56.dp && b.first <= low
                assertTrue("$low $step: $a then $b", b.first > a.first && b.second >= a.second - if (behindTabs) 0.14f else 1e-4f)
            }
        }
    }

    @Test
    fun `on a light page no text is left between the bars, and the tab bar still shows some of the page`() {
        for (low in lows) {
            val stops = dockVeil(0f, light = true, low)
            val gap = stops.between(low - 64.dp, low - 56.dp)
            assertTrue(gap.isNotEmpty() && gap.all { it >= 0.92f })
            assertTrue(stops.between(low - 34.dp, low - 14.dp).let { it.isNotEmpty() && it.all { much -> much <= 0.81f } })
        }
    }

    @Test
    fun `a dark page shows through both bars down to the lower one's edge`() {
        for (low in lows) {
            val stops = dockVeil(0f, light = false, low)
            assertEquals(0.58f, stops.between(low - 64.dp, low - 64.dp).single(), 1e-3f)
            assertEquals(0.68f, stops.between(low, low).single(), 1e-3f)
        }
    }

    @Test
    fun `the page is gone right under the lower bar`() {
        for (light in listOf(false, true)) for (low in lows) for (dropped in listOf(0f, 1f)) {
            val edge = low - 64.dp * dropped
            val under = dockVeil(dropped, light, low).filter { it.first > edge + 4.dp }
            assertTrue("$light $low $dropped", under.first().first <= edge + 8.dp && under.all { it.second >= 0.98f })
            if (light) assertTrue(dockVeil(dropped, true, low).between(edge, edge + 8.dp).all { it >= 0.92f })
        }
    }
}
