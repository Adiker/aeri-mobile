package io.github.grapedjuice.ytmrs.ui.np

import org.junit.Assert.assertEquals
import org.junit.Test

class ActionsRowTest {
    private fun runs(sleep: Boolean = false, jam: Boolean = false, ownSound: Boolean = false, empty: Boolean = false, away: Boolean = false) =
        running(sleep, jam, ownSound, empty, away)

    @Test
    fun theRowHasLyricsUpNextAndPlayOn() {
        assertEquals(listOf(lyricsAction, upNextAction, outputAction), rowActions)
    }

    @Test
    fun theMenuHasTheRest() {
        assertEquals(listOf(sleepAction, jamAction, soundAction, commentsAction), menuActions)
    }

    @Test
    fun noDotWhileNothingIsOn() {
        assertEquals(emptyList<Running>(), runs())
    }

    @Test
    fun theDotStandsForWhatTheMenuHides() {
        assertEquals(listOf(Running.Sleep), runs(sleep = true))
        assertEquals(listOf(Running.Jam), runs(jam = true))
        assertEquals(listOf(Running.Sound), runs(ownSound = true))
        assertEquals(listOf(Running.Jam, Running.Sound), runs(jam = true, ownSound = true))
    }

    /** With nothing playing the menu doesn't open; a computer's player has no sleep timer, jam or sound in it. */
    @Test
    fun noDotForWhatTheMenuDoesNotHave() {
        assertEquals(emptyList<Running>(), runs(sleep = true, jam = true, ownSound = true, empty = true))
        assertEquals(emptyList<Running>(), runs(sleep = true, jam = true, ownSound = true, away = true))
    }
}
