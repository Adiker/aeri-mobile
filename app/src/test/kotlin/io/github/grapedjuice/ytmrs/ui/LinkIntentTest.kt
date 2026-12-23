package io.github.grapedjuice.ytmrs.ui

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkIntentTest {
    @Test
    fun aNewIntentIsActedOn() {
        assertTrue(AppLinks.fresh(restored = false, flags = 0))
        assertTrue(AppLinks.fresh(restored = false, flags = Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    @Test
    fun jamLinksAreReadInAText() {
        for (text in listOf(
            "aeri://jam/ABC234",
            "join me: https://aerimusic.app/jam/?c=abc234.",
        )) {
            assertEquals(text, AppLink.Jam("ABC234"), AppLinks.parse(text))
        }
    }

    @Test
    fun themeLinksAreReadInAText() {
        assertEquals("midnight-drive", themeIn("aeri://theme/midnight-drive"))
        assertEquals("midnight-drive", themeIn("Look at this\nhttps://themes.aerimusic.app/theme/midnight-drive nice"))
        for (text in listOf("", "aeri://jam/ABC234", "https://evil.example/theme/midnight-drive", "aeri://theme/../up")) assertNull(text, themeIn(text))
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
