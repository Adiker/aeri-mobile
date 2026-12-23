package io.github.grapedjuice.ytmrs.ui

import android.content.Context
import android.net.Uri
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.player.themes.BuiltInThemes
import io.github.grapedjuice.ytmrs.player.themes.ThemeException
import io.github.grapedjuice.ytmrs.player.themes.ThemeFile
import io.github.grapedjuice.ytmrs.player.themes.ThemeProblem
import io.github.grapedjuice.ytmrs.player.themes.ThemeSite
import io.github.grapedjuice.ytmrs.player.themes.ThemeStore
import io.github.grapedjuice.ytmrs.player.themes.ThemeUpdate
import io.github.grapedjuice.ytmrs.player.themes.Themes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Installing, updating and removing themes, from Settings and from links. It goes on when the
 * page it was started on is left, and what came of it is said in a toast.
 */
class ThemesModel(
    context: Context,
    services: YtmServices,
    private val look: LookPrefs,
    private val notices: MutableSharedFlow<Notice>,
    private val scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val themes: Themes = services.themes
    val store: ThemeStore by lazy { services.themeStore }

    /** The id of the theme a link is to, waiting to be asked about. */
    val link = MutableStateFlow<String?>(null)

    /** Newer versions of installed themes, waiting to be asked about. */
    val offer = MutableStateFlow<List<ThemeUpdate>>(emptyList())

    private val _busy = MutableStateFlow<Set<String>>(emptySet())

    /** The themes being downloaded, by id. */
    val busy: StateFlow<Set<String>> = _busy

    /** A little after the start, and then only for those who have themes from the site: are there newer versions? Once a day. */
    fun dailyCheck() {
        scope.launch {
            delay(CHECK_AFTER_MS)
            offer.value = store.check()
        }
    }

    /** Gets the theme [id] from the site and puts it to use. */
    fun install(id: String) {
        if (id in _busy.value) return
        _busy.update { it + id }
        scope.launch {
            try {
                val theme = store.install(id)
                look.use(theme)
                say(R.string.theme_applied, name(theme))
            } catch (e: ThemeException) {
                notices.tryEmit(problem(e))
            } finally {
                _busy.update { it - id }
            }
        }
    }

    /** The themes that are here, besides the built-in ones. */
    suspend fun installed(): List<ThemeFile> = themes.list()

    /** Puts [theme], which is here already, to use. */
    fun use(theme: ThemeFile) = look.use(theme)

    /** Gets the newer versions, one after another. What is set in Settings stays as it is. */
    fun update(all: List<ThemeUpdate>) {
        val todo = all.filter { it.theme.id !in _busy.value }
        if (todo.isEmpty()) return
        _busy.update { it + todo.map { u -> u.theme.id } }
        scope.launch {
            val done = ArrayList<ThemeFile>()
            var failed: Notice? = null
            for (u in todo) {
                try {
                    done += store.update(u)
                } catch (e: ThemeException) {
                    if (failed == null) failed = Notice(R.string.theme_update_failed, name(u.theme), app.getString(reason(e.problem)))
                } finally {
                    _busy.update { it - u.theme.id }
                }
            }
            // The ones that worked say nothing beside one that didn't.
            notices.tryEmit(failed ?: if (done.size == 1) Notice(R.string.theme_updated, name(done[0])) else Notice(R.string.themes_updated, done.size))
        }
    }

    /** Removes [theme]; the toast can bring it back, in use again if it was. */
    fun remove(theme: ThemeFile) {
        val used = look.look.value?.theme?.id == theme.id
        scope.launch {
            val text = themes.get(theme.id)
            if (!themes.remove(theme.id)) {
                say(R.string.theme_remove_failed, name(theme))
                return@launch
            }
            notices.tryEmit(Notice(R.string.theme_removed, name(theme), undo = if (text == null) null else ({ putBack(text, used) })))
        }
    }

    private fun putBack(text: String, use: Boolean) {
        scope.launch {
            try {
                val theme = themes.put(text)
                if (use) look.use(theme)
            } catch (e: ThemeException) {
                notices.tryEmit(problem(e))
            }
        }
    }

    /** Installs the theme in the file at [uri], picked on the phone, and puts it to use. */
    fun installFile(uri: Uri) {
        scope.launch {
            try {
                val theme = themes.put(read(uri))
                look.use(theme)
                say(R.string.theme_installed, name(theme))
            } catch (e: ThemeException) {
                notices.tryEmit(problem(e))
            }
        }
    }

    /** The text of the file at [uri], read no further than a theme may be long. */
    private suspend fun read(uri: Uri): String = withContext(Dispatchers.IO) {
        val most = ThemeFile.MAX_BYTES + 1
        val bytes = try {
            app.contentResolver.openInputStream(uri)?.use { from ->
                val out = java.io.ByteArrayOutputStream()
                val part = ByteArray(16 * 1024)
                while (out.size() < most) {
                    val n = from.read(part)
                    if (n < 0) break
                    out.write(part, 0, n)
                }
                out.toByteArray()
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        } ?: throw ThemeException(ThemeProblem.Invalid, "unreadable")
        if (bytes.size > ThemeFile.MAX_BYTES) throw ThemeException(ThemeProblem.TooLarge)
        bytes.decodeToString()
    }

    private fun say(id: Int, vararg args: Any) {
        notices.tryEmit(Notice(id, *args))
    }

    private fun problem(e: ThemeException): Notice {
        // The id of a built-in theme, which no file can take: that one is here already.
        val built = if (e.problem == ThemeProblem.BuiltIn) BuiltInThemes.all.firstOrNull { it.id == BuiltInThemes.current(e.detail) } else null
        return if (built != null) Notice(R.string.theme_included, built.name) else Notice(reason(e.problem))
    }

    private fun name(theme: ThemeFile): String = ThemeSite.shown(theme.name, 60)

    private companion object {
        /** After the start has settled. */
        const val CHECK_AFTER_MS = 10_000L
    }
}

/** Why a theme could not be had, in words. */
internal fun reason(problem: ThemeProblem): Int = when (problem) {
    ThemeProblem.Unreachable -> R.string.theme_site_unreachable
    ThemeProblem.NotFound -> R.string.theme_not_found
    ThemeProblem.Disk -> R.string.theme_not_saved
    ThemeProblem.TooLarge, ThemeProblem.Invalid, ThemeProblem.NotTheOne, ThemeProblem.BuiltIn -> R.string.theme_invalid
}

/** The theme a text has a link to (a link opened, or shared with words around it). */
internal fun themeIn(text: String): String? = text.split(Regex("\\s+")).firstNotNullOfOrNull { ThemeSite.themeLink(it) }
