package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsTest {
    private fun rhythm(cue: Cue) = cue.beats.map { it.strike to it.strength }

    @Test
    fun everyCueIsShortAndWithinTheMotorsRange() {
        for (cue in Cue.entries) {
            assertTrue("$cue has beats", cue.beats.isNotEmpty())
            assertEquals("$cue starts at once", 0, cue.beats.first().gapMs)
            assertTrue("$cue is brief", cue.beats.sumOf { it.gapMs + it.strike.ms } <= 80)
            assertTrue("$cue's strengths", cue.beats.all { it.strength > 0f && it.strength <= 1f })
            assertTrue("$cue's stand-in", cue.plain.ms in 1..40 && cue.plain.amplitude in 1..255)
        }
    }

    @Test
    fun previousIsNextBackwards() {
        assertEquals(rhythm(Cue.Next).reversed(), rhythm(Cue.Previous))
    }

    @Test
    fun aRepeatedTickIsTheLightestCue() {
        val strongest = { c: Cue -> c.beats.maxOf { it.strength } }
        assertTrue(Cue.entries.filter { it != Cue.ScrubTick }.all { strongest(it) > strongest(Cue.ScrubTick) })
    }

    @Test
    fun composeFeedbackUsesTheSameCues() {
        assertEquals(Cue.LongPress, cueFor(HapticFeedbackType.LongPress))
        assertEquals(Cue.ScrubTick, cueFor(HapticFeedbackType.TextHandleMove))
        assertEquals(Cue.Refused, cueFor(HapticFeedbackType.Reject))
        assertNull(cueFor(HapticFeedbackType.GestureThresholdActivate))
    }

    @Test
    fun aScrubTicksOncePerStep() {
        val t = ScrubTicks(0.5f, steps = 10)
        assertFalse("where it started", t.passed(0.55f))
        assertTrue(t.passed(0.61f))
        assertFalse(t.passed(0.69f))
        assertTrue("back again", t.passed(0.58f))
        assertTrue("several steps at once is one tick", t.passed(0f))
        assertFalse("past the end", t.passed(-0.4f))
    }
}
