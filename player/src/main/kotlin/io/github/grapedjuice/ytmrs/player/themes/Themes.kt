package io.github.grapedjuice.ytmrs.player.themes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** A theme was installed, replaced or [removed], [by] whoever asked for it (the `by` of [Themes.put]). */
data class ThemeChange(val id: String, val removed: Boolean, val by: String)

/**
 * The installed themes: one `<id>.json` each in [dir], exactly as they came, so the same file can
 * go back to a computer. The two built-in ones are not among them, and none can take their ids.
 *
 * For syncing: [list], [get], [put] and [changes]. Installing a theme never puts it to use.
 */
class Themes(private val dir: () -> File) {
    private val lock = Mutex()
    private val _installed = MutableStateFlow<List<ThemeFile>?>(null)

    /** The installed themes by name, or null until the folder is read ([load]). */
    val installed: StateFlow<List<ThemeFile>?> = _installed

    private val _changes = MutableSharedFlow<ThemeChange>(extraBufferCapacity = 64)

    /** Every install, replacement and removal from here on. */
    val changes: SharedFlow<ThemeChange> = _changes

    /** Reads the folder, once. A file that can't be used is left where it is and passed over. */
    suspend fun load(): List<ThemeFile> = onDisk { read() }

    /** The installed themes, by name. */
    suspend fun list(): List<ThemeFile> = load()

    /** The file of the theme [id], word for word, or null when it isn't installed. */
    suspend fun get(id: String): String? = onDisk {
        if (read().none { it.id == id }) return@onDisk null
        try {
            file(id).readText()
        } catch (_: IOException) {
            null
        }
    }

    /** When the theme [id] was installed or last replaced, in ms since 1970; 0 when it isn't installed. */
    suspend fun changedAt(id: String): Long = onDisk { if (read().any { it.id == id }) file(id).lastModified() else 0L }

    /**
     * Installs the theme in [text], checked as any other; one with its id is replaced, and stays
     * in use if it was. [by] is handed on in [changes]. Throws [ThemeException].
     */
    suspend fun put(text: String, by: String = ""): ThemeFile = onDisk {
        val theme = ThemeFile.parse(text)
        if (BuiltInThemes.has(theme.id)) throw ThemeException(ThemeProblem.BuiltIn, theme.id)
        val before = read()
        // Written beside it and moved over it, so a crash half way leaves the old file or none.
        // Not `.json`, so [read] never takes a half-written one.
        val part = File(dir(), "${theme.id}.json.part")
        try {
            dir().mkdirs()
            part.writeText(text)
            Files.move(part.toPath(), file(theme.id).toPath(), StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            part.delete()
            throw ThemeException(ThemeProblem.Disk, e.message.orEmpty())
        }
        _installed.value = sorted(before.filter { it.id != theme.id } + theme)
        _changes.tryEmit(ThemeChange(theme.id, removed = false, by))
        theme
    }

    /** Removes the theme [id] and its file. False when it isn't installed or the file would not go. */
    suspend fun remove(id: String, by: String = ""): Boolean = onDisk {
        val before = read()
        if (before.none { it.id == id }) return@onDisk false
        val f = file(id)
        if (!f.delete() && f.exists()) return@onDisk false
        _installed.value = before.filter { it.id != id }
        _changes.tryEmit(ThemeChange(id, removed = true, by))
        true
    }

    private suspend fun <T> onDisk(block: () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

    /** Only ever asked for with an id that passed [ThemeFile.validId]. */
    private fun file(id: String) = File(dir(), "$id.json")

    private fun read(): List<ThemeFile> = _installed.value ?: sorted(
        dir().listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            try {
                if (f.length() > ThemeFile.MAX_BYTES) return@mapNotNull null
                // The file is named after the id, so no other name is taken.
                ThemeFile.parse(f.readText()).takeIf { "${it.id}.json" == f.name && !BuiltInThemes.has(it.id) }
            } catch (_: ThemeException) {
                null
            } catch (_: IOException) {
                null
            }
        },
    ).also { _installed.value = it }

    private fun sorted(all: List<ThemeFile>) = all.sortedWith(compareBy({ it.name.lowercase() }, { it.id }))
}
