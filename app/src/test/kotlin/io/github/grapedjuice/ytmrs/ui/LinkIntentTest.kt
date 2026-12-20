package io.github.grapedjuice.ytmrs.ui

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkIntentTest {
    @Test
    fun aNewIntentIsActedOn() {
        assertTrue(AppLinks.fresh(restored = false, flags = 0))
        assertTrue(AppLinks.fresh(restored = false, flags = Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Test
    fun jamLinksOldAndNewAreReadInAText() {
        for (text in listOf(
            "aeri://jam/ABC234",
            "join me: https://aerimusic.app/jam/?c=abc234.",
            "ytm-rs://jam/ABC234",
            "https://grapedjuice.github.io/ytm-rs/jam/?c=abc234",
        )) {
            assertEquals(text, AppLink.Jam("ABC234"), AppLinks.parse(text))
        }
    }

    @Test
    fun anActivityMadeAgainDoesNotReplayItsLink() {
        assertFalse(AppLinks.fresh(restored = true, flags = 0))
        assertFalse(AppLinks.fresh(restored = true, flags = Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Test
    fun reopeningFromRecentsDoesNotReplayTheLink() {
        val flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY
        assertFalse(AppLinks.fresh(restored = false, flags = flags))
        assertFalse(AppLinks.fresh(restored = true, flags = flags))
    }
}
