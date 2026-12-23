package io.github.grapedjuice.ytmrs.player.themes

import android.content.Context
import androidx.core.content.edit
import io.github.grapedjuice.ytmrs.innertube.long
import io.github.grapedjuice.ytmrs.player.UpdateRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException

/** What the theme site is asked: [ThemeSite], or a stand-in in a test. */
interface ThemeSource {
    suspend fun list(sort: ThemeSort = ThemeSort.Popular, query: String = "", page: Int = 0): ThemeListPage
    suspend fun versions(): List<ThemeVersion>
    suspend fun download(slug: String, has: Boolean): String
}

/** What is kept from one run of the app to the next. Read and written off the main thread. */
interface ThemeNotes {
    /** The last list of the most downloaded themes, as [ThemeSite.kept] writes it. */
    var gallery: String?

    /** When the versions were last asked for, in ms since 1970. */
    var checkedAt: Long

    /** The version of each theme the person was last asked about. */
    var seen: Map<String, Long>
}

/** A newer version, out on the site, of an installed theme. */
data class ThemeUpdate(val theme: ThemeFile, val version: ThemeVersion)

/** The site's list as far as it is loaded. */
data class ThemeGallery(
    /** What was searched for, or nothing for the most downloaded. */
    val query: String = "",
    val cards: List<ThemeCard> = emptyList(),
    val more: Boolean = false,
    val loading: Boolean = false,
    /** Why the last request came to nothing; [cards] are what was known before it. */
    val failed: ThemeProblem? = null,
    val page: Int = 0,
)

/**
 * The theme site's list, and installing and updating themes from it. The site is asked for
 * nothing until its list is opened or a theme is asked for; only with themes from there
 * installed, their versions are asked for once a day ([check]).
 */
class ThemeStore(
    private val site: ThemeSource,
    private val themes: Themes,
    private val notes: ThemeNotes,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _gallery = MutableStateFlow(ThemeGallery())
    val gallery: StateFlow<ThemeGallery> = _gallery

    /** The most downloaded, for when a search is cleared, and when it was last asked for. */
    private var top: ThemeGallery? = null
    private var askedAt = 0L

    private val versions = MutableStateFlow<List<ThemeVersion>>(emptyList())

    /** The newer versions known of, as long as they are newer than what is installed. */
    val updates: Flow<List<ThemeUpdate>> = combine(themes.installed, versions) { all, out -> newer(all.orEmpty(), out) }

    /**
     * Shows what matches [query], or the most downloaded for an empty one: those at once as they
     * were last seen, and asked for again when that is a while ago (or [again]).
     */
    suspend fun show(query: String, again: Boolean = false) {
        val q = query.trim()
        if (q.isNotEmpty()) return ask(ThemeGallery(query = q))
        val known = top ?: ThemeGallery(cards = withContext(Dispatchers.IO) { notes.gallery?.let(ThemeSite::cards) }?.cards.orEmpty())
        top = known
        _gallery.value = known
        if (again || due(askedAt, now(), known.failed != null)) ask(known)
    }

    /** The next page of what is shown. */
    suspend fun more() {
        val shown = _gallery.value
        if (shown.more && !shown.loading) ask(shown, shown.page + 1)
    }

    /** Asks for [page] of the list [shown] is from, and shows it after what there is (the first page in place of it). */
    private suspend fun ask(shown: ThemeGallery, page: Int = 0) {
        val isTop = shown.query.isEmpty()
        var end = shown
        _gallery.value = shown.copy(loading = true, failed = null)
        try {
            val got = site.list(query = shown.query, page = page)
            end = ThemeGallery(shown.query, if (page == 0) got.cards else (shown.cards + got.cards).distinctBy { it.slug }, got.more, page = page)
            if (isTop) askedAt = now()
            if (isTop && page == 0) withContext(Dispatchers.IO) { notes.gallery = ThemeSite.kept(got.cards) }
        } catch (e: ThemeException) {
            end = shown.copy(failed = e.problem)
            if (isTop) askedAt = now()
        } finally {
            if (isTop) top = end
            // Something else may have been searched for by now.
            _gallery.update { if (it.query == shown.query) end else it }
        }
    }

    /** Downloads the theme [slug] and installs it. Only a file with that very id is taken. Throws [ThemeException]. */
    suspend fun install(slug: String): ThemeFile {
        if (BuiltInThemes.has(slug)) throw ThemeException(ThemeProblem.BuiltIn, slug)
        val text = site.download(slug, has = themes.list().any { it.id == slug })
        val file = withContext(Dispatchers.Default) { ThemeFile.parse(text) }
        if (file.id != slug) throw ThemeException(ThemeProblem.NotTheOne, slug)
        return themes.put(text, BY)
    }

    /** Puts the version [u] is about in the place of the installed one, if that is what the site hands out. Throws [ThemeException]. */
    suspend fun update(u: ThemeUpdate): ThemeFile {
        val text = site.download(u.theme.id, has = true)
        val file = withContext(Dispatchers.Default) { ThemeFile.parse(text) }
        if (!ThemeUpdateRules.isUpdate(file, u.theme, u.version)) throw ThemeException(ThemeProblem.NotTheOne, u.theme.id)
        return themes.put(text, BY)
    }

    /**
     * Asks which versions are out, when a theme from the site is installed and [every] ms have
     * gone by, and hands back the updates the person wasn't asked about yet. No answer is no
     * update: the next time asks again.
     */
    suspend fun check(every: Long = UpdateRules.DAY_MS): List<ThemeUpdate> {
        val installed = themes.list()
        if (installed.none { it.siteVersion != null }) return emptyList()
        val at = now()
        if (!UpdateRules.due(withContext(Dispatchers.IO) { notes.checkedAt }, at, every)) return emptyList()
        val out = try {
            site.versions()
        } catch (_: ThemeException) {
            return emptyList()
        }
        versions.value = out
        return withContext(Dispatchers.IO) {
            notes.checkedAt = at
            val seen = notes.seen
            newer(installed, out).filter { it.version.version > (seen[it.theme.id] ?: 0) }
        }
    }

    /** The person was asked about [updates], whatever the answer: these versions aren't asked about again. */
    suspend fun saw(updates: List<ThemeUpdate>) {
        val installed = themes.list().mapTo(HashSet()) { it.id }
        withContext(Dispatchers.IO) {
            notes.seen = (notes.seen + updates.associate { it.theme.id to it.version.version }).filterKeys { it in installed }
        }
    }

    private fun newer(installed: List<ThemeFile>, out: List<ThemeVersion>) = ThemeUpdateRules.newer(installed, out).map { (t, v) -> ThemeUpdate(t, v) }

    companion object {
        /** The `by` of what is installed from the site, in [Themes.changes]. */
        const val BY = "site"

        private const val AGAIN_MS = 10 * 60 * 1000L
        private const val AFTER_FAILURE_MS = 60 * 1000L

        /** Whether the list last asked for at [askedAt] is to be asked for again: after 10 minutes, a minute when it [failed]. */
        fun due(askedAt: Long, now: Long, failed: Boolean): Boolean = UpdateRules.due(askedAt, now, if (failed) AFTER_FAILURE_MS else AGAIN_MS)
    }
}

/** [ThemeNotes] on the phone: the list in the cache folder, the rest in the settings. */
internal class ThemeNotesOnDisk(context: Context) : ThemeNotes {
    private val file by lazy { File(context.cacheDir, "theme-gallery.json") }
    private val prefs by lazy { context.getSharedPreferences("theme_site", Context.MODE_PRIVATE) }

    override var gallery: String?
        get() = try {
            file.takeIf { it.length() in 1..ThemeSite.MAX_KEPT * 4L }?.readText()
        } catch (_: IOException) {
            null
        }
        set(value) {
            try {
                if (value == null) file.delete() else file.writeText(value)
            } catch (_: IOException) {
                // The next time asks the site.
            }
        }

    override var checkedAt: Long
        get() = prefs.getLong(CHECKED_AT, 0L)
        set(value) = prefs.edit { putLong(CHECKED_AT, value) }

    override var seen: Map<String, Long>
        get() = try {
            (Json.parseToJsonElement(prefs.getString(SEEN, null) ?: "{}") as? JsonObject).orEmpty()
                .mapNotNull { (id, v) -> v.long?.let { id to it } }.toMap()
        } catch (_: SerializationException) {
            emptyMap()
        }
        set(value) = prefs.edit { putString(SEEN, JsonObject(value.mapValues { JsonPrimitive(it.value) }).toString()) }

    private companion object {
        const val CHECKED_AT = "checked_at"
        const val SEEN = "seen"
    }
}
