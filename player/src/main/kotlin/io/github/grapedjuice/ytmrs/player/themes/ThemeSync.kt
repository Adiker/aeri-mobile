package io.github.grapedjuice.ytmrs.player.themes

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter

/** An installed theme as it goes to a computer: its [file] word for word, and when it was last put here (ms since 1970). */
data class SyncedTheme(val id: String, val file: String, val changedAt: Long)

/**
 * The installed themes, for keeping them the same as a computer's. A theme that arrives goes
 * through every check a picked file does, and is never put to use by arriving. The built-in ones
 * are not among them: both apps have those.
 */
class ThemeSync(private val themes: Themes) {
    /** What was installed, replaced or removed here by the person, not by [put] and [remove]. */
    val changes: Flow<ThemeChange> = themes.changes.filter { it.by != BY }

    suspend fun list(): List<SyncedTheme> = themes.list().mapNotNull { get(it.id) }

    /** Null when it isn't installed. */
    suspend fun get(id: String): SyncedTheme? = themes.get(id)?.let { SyncedTheme(id, it, themes.changedAt(id)) }

    /**
     * Installs [file], which came as the theme [id], in the place of the one there is. False when
     * it was not taken, and the one there is stays: no theme, another one's id, a built-in one's,
     * or an older version from the theme site than what is here.
     */
    suspend fun put(id: String, file: String): Boolean = try {
        val theme = ThemeFile.parse(file)
        val had = themes.list().firstOrNull { it.id == id }
        when {
            theme.id != id -> false
            // The same file again changes nothing, and is no news to anyone.
            had != null && themes.get(id) == file -> true
            had != null && (theme.siteVersion ?: Long.MAX_VALUE) < (had.siteVersion ?: 0L) -> false
            else -> {
                themes.put(file, BY)
                true
            }
        }
    } catch (_: ThemeException) {
        false
    }

    /** Removes the theme [id]; the app goes back to its own look if it was in use. */
    suspend fun remove(id: String): Boolean = themes.remove(id, BY)

    companion object {
        /** The `by` of what arrived this way, in [Themes.changes]. */
        const val BY = "sync"
    }
}
