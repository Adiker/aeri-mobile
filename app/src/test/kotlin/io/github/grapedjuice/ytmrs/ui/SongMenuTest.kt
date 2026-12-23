package io.github.grapedjuice.ytmrs.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SongMenuTest {
    /** Two rows with one number would come in the order they are listed, which a merge can change. */
    @Test
    fun everyRowHasAPlaceOfItsOwn() {
        val orders = songMenuItems.map { it.order }
        assertEquals(orders.distinct().sorted(), orders)
    }
}
