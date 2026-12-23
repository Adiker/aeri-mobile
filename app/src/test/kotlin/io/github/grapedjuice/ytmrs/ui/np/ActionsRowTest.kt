package io.github.grapedjuice.ytmrs.ui.np

import org.junit.Assert.assertEquals
import org.junit.Test

class ActionsRowTest {
    @Test
    fun asManyAsFitStandInTheRow() {
        assertEquals(1, actionsInRow(1))
        assertEquals(ROW_SLOTS, actionsInRow(ROW_SLOTS))
    }

    @Test
    fun pastThatTheLastPlaceIsForMore() {
        assertEquals(ROW_SLOTS - 1, actionsInRow(ROW_SLOTS + 1))
        assertEquals(ROW_SLOTS - 1, actionsInRow(ROW_SLOTS + 6))
    }
}
