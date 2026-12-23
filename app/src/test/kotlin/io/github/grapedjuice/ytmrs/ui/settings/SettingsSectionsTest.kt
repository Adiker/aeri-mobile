package io.github.grapedjuice.ytmrs.ui.settings

import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsSectionsTest {
    @Test
    fun everyPageIsListedOnce() {
        assertEquals(SettingsPage.entries.filter { it != SettingsPage.Root }.toSet(), sections.mapNotNull { it.page }.toSet())
        assertEquals(sections.mapNotNull { it.page }.distinct(), sections.mapNotNull { it.page })
    }

    /** A search looks for lowercase text in them. */
    @Test
    fun wordsAreLowercase() {
        for (s in sections) assertEquals(s.words.lowercase(), s.words)
    }

    @Test
    fun headingsComeInTheirOrder() {
        val headings = sections.mapNotNull { it.group }.distinct()
        assertEquals(listOf(R.string.grp_listening, R.string.grp_content, R.string.grp_look, R.string.grp_app), headings)
    }
}
