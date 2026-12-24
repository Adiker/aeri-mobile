package io.github.grapedjuice.ytmrs.player.themes

import io.github.grapedjuice.ytmrs.innertube.await
import io.github.grapedjuice.ytmrs.innertube.bool
import io.github.grapedjuice.ytmrs.innertube.get
import io.github.grapedjuice.ytmrs.innertube.items
import io.github.grapedjuice.ytmrs.innertube.long
import io.github.grapedjuice.ytmrs.innertube.shown as plain
import io.github.grapedjuice.ytmrs.innertube.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/** How the theme site's list is ordered. */
enum class ThemeSort(val key: String) { Popular("popular"), Trending("trending"), New("new"), Top("top"), Name("name") }

/** A theme in the site's list. */
data class ThemeCard(
    val slug: String,
    val name: String,
    /** Who made it. */
    val owner: String,
    val blurb: String,
    val downloads: Long,
    val version: Long?,
    /** The theme itself, for a preview, when what the site sent of it is one. */
    val theme: ThemeFile?,
    /** What [theme] was read from, to keep the list with. */
    internal val body: JsonElement? = null,
)

data class ThemeListPage(val cards: List<ThemeCard>, val more: Boolean)

/** A version of a theme that is out on the site. */
data class ThemeVersion(
    val slug: String,
    val version: Long,
    /** The first of the `creators` in its file. */
    val by: String,
    /** What's new in it. May be empty. */
    val changelog: String,
)

/**
 * Where themes are shared. Nothing it sends is trusted as it comes: a link gives a theme's id and
 * no more, every card is checked before it is shown, and a file goes through [ThemeFile.parse].
 * It is asked as the app and its version, with nothing of the account's, and never followed
 * anywhere else.
 */
class ThemeSite(http: OkHttpClient, private val agent: String, private val base: String = SITE) : ThemeSource {
    private val client = http.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES).cache(null)
        .followRedirects(false).followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .build()

    /** A page of the list: the most downloaded, or what matches [query]. */
    override suspend fun list(sort: ThemeSort, query: String, page: Int): ThemeListPage {
        val url = "$base/api/themes".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort.key).addQueryParameter("page", page.toString()).addQueryParameter("limit", PAGE.toString())
        // The site reads 60 letters of it.
        query.trim().take(60).let { if (it.isNotEmpty()) url.addQueryParameter("q", it) }
        val json = get(url.build().toString(), 10, MAX_LIST_BYTES)
        return withContext(Dispatchers.Default) { cards(json) } ?: throw ThemeException(ThemeProblem.Unreachable, "no list")
    }

    /** The version of every theme there. All of them, so the site isn't told which ones are here. */
    override suspend fun versions(): List<ThemeVersion> =
        get("$base/api/versions", 10, MAX_LIST_BYTES).let { json -> withContext(Dispatchers.Default) { versionsIn(json) } } ?: throw ThemeException(ThemeProblem.Unreachable, "no versions")

    /** A theme's file. Asking counts as a download there, unless it's one the phone [has] already. */
    override suspend fun download(slug: String, has: Boolean): String {
        // The id was checked where it came from; again here, as it goes into an address.
        if (!ThemeFile.validId(slug)) throw ThemeException(ThemeProblem.NotFound)
        return get("$base/api/themes/$slug/download" + if (has) "?update=1" else "", 20, ThemeFile.MAX_BYTES)
    }

    /** The text at [url], read no further than [max] bytes. */
    private suspend fun get(url: String, secs: Long, max: Int): String = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).header("User-Agent", agent).build()).await(secs * 1000).use { r ->
                if (r.code == 404) throw ThemeException(ThemeProblem.NotFound)
                if (!r.isSuccessful) throw ThemeException(ThemeProblem.Unreachable, "${r.code}")
                if (r.body.contentLength() > max) throw ThemeException(ThemeProblem.TooLarge)
                val out = Buffer()
                val from = r.body.source()
                while (from.read(out, 64 * 1024L) != -1L) if (out.size > max) throw ThemeException(ThemeProblem.TooLarge)
                out.readUtf8()
            }
        } catch (e: IOException) {
            throw ThemeException(ThemeProblem.Unreachable, e.javaClass.simpleName)
        }
    }

    companion object {
        const val SITE = "https://themes.aerimusic.app"
        private const val HOST = "themes.aerimusic.app"
        /** The page of every theme, for the browser. */
        const val GALLERY = "$SITE/"

        /** How many themes a page of the list has. */
        const val PAGE = 32
        private const val MAX_LIST_BYTES = 8 * 1024 * 1024
        private const val MAX_NAME = 60
        private const val MAX_OWNER = 40
        private const val MAX_CHANGELOG = 200

        /** The largest list kept on the phone. */
        const val MAX_KEPT = 256 * 1024

        /**
         * The theme a link is to: `aeri://theme/<id>` (or by the old scheme), or the theme's page on
         * the site. Only the id is taken, and only one that can be a theme's: where it is downloaded
         * from is the app's to say, never the link's.
         */
        fun themeLink(link: String): String? {
            val word = link.trim()
            val scheme = word.substringBefore("://", "").lowercase(Locale.ROOT)
            val rest = word.substringAfter("://", "").substringBefore('?').substringBefore('#')
            if ('/' !in rest) return null
            val host = rest.substringBefore('/').lowercase(Locale.ROOT)
            val path = rest.substringAfter('/')
            val id = when {
                (scheme == "aeri" || scheme == "ytm-rs") && host == "theme" -> path
                scheme == "https" && host == HOST && path.startsWith("theme/") -> path.removePrefix("theme/")
                else -> return null
            }.removeSuffix("/")
            return id.takeIf { ThemeFile.validId(it) }
        }

        /**
         * The themes in a list's answer that can be shown: an id a theme may have that isn't a
         * built-in theme's, once each, with the other fields cut to size. Null when it is no list.
         */
        fun cards(json: String): ThemeListPage? {
            val root = tree(json) ?: return null
            if (root["items"] !is JsonArray) return null
            val out = LinkedHashMap<String, ThemeCard>()
            for (item in root["items"].items) {
                val slug = item["slug"].str?.takeIf { ThemeFile.validId(it) && !BuiltInThemes.has(it) } ?: continue
                if (slug in out) continue
                val body = item["body"] as? JsonObject
                // The official themes are all published by the app: who made one is in the theme.
                val makers = body?.get("__creators").items.takeIf { item["official"].bool == true }?.mapNotNull { it.str }?.joinToString(", ")
                val owner = listOf(makers, item["owner"]["name"].str, item["owner"]["login"].str)
                    .firstNotNullOfOrNull { s -> s?.let { shown(it, MAX_OWNER) }?.ifEmpty { null } }.orEmpty()
                val name = shown(item["name"].str.orEmpty(), MAX_NAME).ifEmpty { slug }
                out[slug] = ThemeCard(
                    slug, name, owner, shown(item["blurb"].str.orEmpty(), 200), (item["downloads"].long ?: 0L).coerceAtLeast(0), item["version"].long,
                    theme = body?.let { preview(slug, name, it) }, body = body,
                )
            }
            return ThemeListPage(out.values.toList(), root["more"].bool == true)
        }

        /** The theme the list sent whole, under its id and name there; null when it isn't one. */
        private fun preview(slug: String, name: String, body: JsonObject): ThemeFile? = try {
            ThemeFile.of(JsonObject(body - "__creators" + mapOf("id" to JsonPrimitive(slug), "name" to JsonPrimitive(name))))
        } catch (_: ThemeException) {
            null
        }

        /** [cards] as text for [cards] to read and check again: the list kept on the phone. Previews go first when it gets too long. */
        fun kept(cards: List<ThemeCard>): String {
            fun text(withBody: Int) = buildJsonObject {
                put("items", buildJsonArray {
                    cards.forEachIndexed { i, c ->
                        add(buildJsonObject {
                            put("slug", c.slug); put("name", c.name); put("blurb", c.blurb); put("downloads", c.downloads); put("version", c.version)
                            put("owner", buildJsonObject { put("name", c.owner) })
                            if (i < withBody && c.body != null) put("body", c.body)
                        })
                    }
                })
            }.toString()
            var n = cards.size
            while (true) {
                val s = text(n)
                if (n == 0 || s.length <= MAX_KEPT) return s
                n /= 2
            }
        }

        /** The versions in the site's answer; null if it isn't one. */
        fun versionsIn(json: String): List<ThemeVersion>? {
            val root = tree(json) ?: return null
            if (root["items"] !is JsonArray) return null
            return root["items"].items.mapNotNull { item ->
                ThemeVersion(
                    slug = item["slug"].str?.takeIf { ThemeFile.validId(it) } ?: return@mapNotNull null,
                    version = item["version"].long?.takeIf { it > 0 } ?: return@mapNotNull null,
                    by = item["by"].str ?: return@mapNotNull null,
                    changelog = shown(item["changelog"].str.orEmpty(), MAX_CHANGELOG),
                )
            }
        }

        private fun tree(json: String): JsonElement? = try {
            Json.parseToJsonElement(json)
        } catch (_: SerializationException) {
            null
        }

        /** Text from the site as it is shown: one line, no longer than [max] letters, with nothing in it that turns the text around it. */
        fun shown(text: String, max: Int): String {
            val line = plain(text.map { if (it.isISOControl()) ' ' else it }.joinToString(""), Int.MAX_VALUE).split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            if (line.codePointCount(0, line.length) <= max) return line
            return line.substring(0, line.offsetByCodePoints(0, max - 1)) + "…"
        }
    }
}

/** Which installed themes have a newer version out on the site. */
object ThemeUpdateRules {
    /**
     * The versions newer than the installed ones. One is only offered by the same maker: an id let
     * go of and taken by someone else is another theme.
     */
    fun newer(installed: List<ThemeFile>, out: List<ThemeVersion>): List<Pair<ThemeFile, ThemeVersion>> {
        val bySlug = out.associateBy { it.slug }
        return installed.mapNotNull { t ->
            val has = t.siteVersion ?: return@mapNotNull null
            val v = bySlug[t.id] ?: return@mapNotNull null
            if (v.version > has && t.creators.firstOrNull() == v.by) t to v else null
        }
    }

    /** Whether [file] is the update [v] of [had] that was asked for, before it replaces it. */
    fun isUpdate(file: ThemeFile, had: ThemeFile, v: ThemeVersion): Boolean =
        file.id == had.id && (file.siteVersion ?: 0) >= v.version && file.creators.firstOrNull() == had.creators.firstOrNull()
}
