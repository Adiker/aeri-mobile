package io.github.grapedjuice.ytmrs.ui.glass

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the page fades behind the Liquid Glass look's dock. */
class DockVeilTest {
    /** The tab bar's lower edge at the normal text size, and with large text. */
    private val lows = listOf(152.dp, 170.dp)

    private fun List<Pair<Dp, Float>>.between(from: Dp, to: Dp) = filter { it.first >= from && it.first <= to }.map { it.second }

    @Test
    fun `it gets weaker only behind the tab bar, and little, wherever the mini player is`() {
        for (light in listOf(false, true)) for (low in lows) for (step in 0..10) {
            val stops = dockVeil(step / 10f, light, low)
            for ((a, b) in stops.zipWithNext()) {
                val behindTabs = a.first >= low - 56.dp && b.first <= low
                assertTrue("$light $low $step: $a then $b", b.first > a.first && b.second >= a.second - if (behindTabs) 0.17f else 1e-4f)
            }
        }
    }

    @Test
    fun `no text is left between the bars, light text on dark least of all`() {
        for (light in listOf(false, true)) for (low in lows) {
            val gap = dockVeil(0f, light, low).between(low - 64.dp, low - 56.dp)
            assertTrue("$light $low", gap.isNotEmpty() && gap.all { it >= if (light) 0.93f else 0.95f })
        }
    }

    @Test
    fun `some of the page still shows through both bars`() {
        for (light in listOf(false, true)) for (low in lows) {
            val stops = dockVeil(0f, light, low)
            assertTrue("$light $low", stops.between(28.dp, low - 80.dp).let { it.isNotEmpty() && it.all { much -> much < 0.7f } })
            assertTrue("$light $low", stops.between(low - 34.dp, low - 14.dp).let { it.isNotEmpty() && it.all { much -> much < 0.88f } })
        }
    }

    @Test
    fun `the page is gone right under the lower bar`() {
        for (light in listOf(false, true)) for (low in lows) for (dropped in listOf(0f, 1f)) {
            val edge = low - 64.dp * dropped
            val under = dockVeil(dropped, light, low).filter { it.first > edge + 4.dp }
            assertTrue("$light $low $dropped", under.first().first <= edge + 8.dp && under.all { it.second >= 0.98f })
            assertTrue("$light $low $dropped", dockVeil(dropped, light, low).between(edge, edge + 8.dp).all { it >= 0.95f })
        }
    }
}
