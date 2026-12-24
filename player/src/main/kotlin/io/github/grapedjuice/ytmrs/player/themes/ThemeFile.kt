package io.github.grapedjuice.ytmrs.player.themes

import io.github.grapedjuice.ytmrs.innertube.shown
import io.github.grapedjuice.ytmrs.innertube.str
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Why a theme can't be taken. */
enum class ThemeProblem {
    /** Over [ThemeFile.MAX_BYTES]. */
    TooLarge,

    /** Not JSON, a value of the wrong kind or far out of range, or an id that can't be a theme's. */
    Invalid,

    /** Its id is a built-in theme's. */
    BuiltIn,

    /** The file could not be written. */
    Disk,

    /** The theme site has none by that id. */
    NotFound,

    /** The theme site could not be reached, or answered with an error. */
    Unreachable,

    /** The site handed out another theme than the one asked for. */
    NotTheOne,
}

class ThemeException(val problem: ThemeProblem, val detail: String = "") : Exception("$problem $detail".trim())

/** A color in a theme: the accent, or one of its own (0xRRGGBB, opaque). */
sealed interface ThemePaint {
    data object Accent : ThemePaint
    data class Rgb(val rgb: Int) : ThemePaint
}

/** Where a theme's accent comes from. */
sealed interface ThemeAccent {
    /** The playing cover. */
    data object Cover : ThemeAccent

    /** The phone's own accent color. */
    data object System : ThemeAccent
    data class Fixed(val rgb: Int) : ThemeAccent
}

enum class ThemeMode(val key: String) {
    Warped("kawarp"), StillCover("cover_static"), AccentGradient("accent_gradient"), Solid("solid"), FullBleed("cover_fullbleed")
}

enum class ThemePages(val key: String) { Same("same"), StillCover("static"), Accent("accent"), Solid("solid") }

enum class ThemeAlign(val key: String) { Left("left"), Center("center"), Right("right") }

enum class ThemeShape(val key: String) { Rounded("rounded"), Circle("circle"), Record("record") }

enum class ThemeLayout(val key: String) { Split("split"), LyricsOnly("lyrics_only"), CoverHero("cover_hero"), Corner("corner") }

/** A second, still cover drawn under a theme's background. */
data class ThemeLayer(val opacity: Float, val brightness: Float?, val saturate: Float?)

/** What is behind the player, and calmer behind the pages. A field left out has the format's own default. */
data class ThemeBackground(
    val mode: ThemeMode = ThemeMode.StillCover,
    /** The flat color, when the file has one. */
    val solid: Int? = null,
    val intensity: Float = 1f,
    val saturation: Float = 1.5f,
    val speed: Float = 1f,
    val scale: Float = 1.2f,
    /** How bright the cover is behind the player; with a [layer], how strongly it covers it. */
    val playerDim: Float = 0.25f,
    val pageDim: Float = 0.5f,
    val scrim: Float = 0f,
    /** Black from the first alpha at the top to the second at the bottom, in place of [scrim]. */
    val scrimGradient: Pair<Float, Float>? = null,
    val layer: ThemeLayer? = null,
    val crossfadeSecs: Float = 1.4f,
    val autoDim: Float = 0f,
    val autoDimFrom: Float = 0f,
    val blurPasses: Int = 6,
    val contrast: Float = 1f,
    /** In full screen, which a phone's player always is, the cover fills it at this brightness. */
    val fullscreenFullBleed: Float? = null,
)

/** The cover in the player. Null is "not in the file": the phone's own stays. */
data class ThemeCover(
    val layout: ThemeLayout? = null,
    val shape: ThemeShape? = null,
    val radius: Float? = null,
    /** The corners as a share of its side, in place of [radius]. */
    val radiusShare: Float? = null,
    val spinSecs: Float = 60f,
    val spinWhenPaused: Boolean = false,
    val recordDetails: Boolean = false,
    val size: Float? = null,
)

/** The song's name and artist in the player, in the computer's pixels. */
data class ThemeTitle(val align: ThemeAlign? = null, val titlePx: Float? = null, val artistPx: Float? = null)

/** The bar with the player's controls: on the phone, the mini player and the seek bar. */
data class ThemeBar(
    val radius: Float? = null,
    val color: ThemePaint? = null,
    val progressPx: Float? = null,
    val progressRadius: Float? = null,
    val progressColor: ThemePaint? = null,
    val progressTrack: Float? = null,
    /** Whether the bar has a knob. */
    val progressThumb: Boolean? = null,
    val thumbRadius: Float? = null,
)

/** The pages. */
data class ThemeApp(
    val font: String? = null,
    val pages: ThemePages? = null,
    val pageDim: Float? = null,
    val pageSaturation: Float? = null,
    val pageContrast: Float = 1f,
    val pageScale: Float? = null,
    val cardRadius: Float? = null,
    val thumbRadius: Float? = null,
    val panelRadius: Float? = null,
    val searchRadius: Float? = null,
    val menuColor: ThemePaint? = null,
    val textColor: ThemePaint? = null,
    val textDim: ThemePaint? = null,
    val playerSolid: Int? = null,
)

/**
 * A theme, as the computer's app and the theme site write it: `<id>.json`. Only what a phone
 * draws is read; the rest of the file (sidebar, hover, window) is passed over, and so are fields
 * and choices this version doesn't know. A value of the wrong kind still makes it no theme.
 */
data class ThemeFile(
    val id: String,
    val name: String,
    val creators: List<String> = emptyList(),
    val blurb: String = "",
    val source: String = "",
    val accent: ThemeAccent = ThemeAccent.Fixed(0xFF0033),
    val background: ThemeBackground = ThemeBackground(),
    /** Sung words' color. */
    val sung: ThemePaint? = null,
    val cover: ThemeCover = ThemeCover(),
    val title: ThemeTitle = ThemeTitle(),
    val bar: ThemeBar = ThemeBar(),
    val app: ThemeApp = ThemeApp(),
) {
    /** The version the theme site gave this file, or null when it isn't from there. */
    val siteVersion: Long? get() = versionOf(source, id)

    companion object {
        /** The largest theme file taken. */
        const val MAX_BYTES = 512 * 1024
        private const val MAX_NUMBER = 1e6
        private const val MAX_LIST = 64
        private const val MAX_TEXT = 20_000
        private const val MAX_DEPTH = 64

        /** JSON's own numbers; the parser hands any other bare word through as it is. */
        private val number = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

        /** The theme in [text], checked and with its values brought into range. Throws [ThemeException]. */
        fun parse(text: String): ThemeFile {
            if (text.length > MAX_BYTES || text.encodeToByteArray().size > MAX_BYTES) throw ThemeException(ThemeProblem.TooLarge)
            val root = try {
                Json.parseToJsonElement(text.removePrefix("\uFEFF"))
            } catch (e: SerializationException) {
                throw ThemeException(ThemeProblem.Invalid, "not JSON")
            }
            return of(root)
        }

        /** The theme in [root], which the site also sends inside its list. */
        fun of(root: JsonElement): ThemeFile {
            within(root, 0)
            val top = Fields(root as? JsonObject ?: bad("not an object"), "")
            val id = top.word("id") ?: bad("no id")
            if (!validId(id)) bad("id")
            val bg = top.part("background")
            val app = top.part("app")
            val cover = top.part("cover")
            val full = cover.part("fullscreen")
            val bar = top.part("chrome")
            return ThemeFile(
                id = id,
                name = top.said("name", 200)?.ifEmpty { null } ?: id,
                creators = top.saidAll("creators", 200),
                blurb = top.said("blurb", 600).orEmpty(),
                source = top.text("source", 200).orEmpty(),
                accent = when (val a = top.text("accent", 40)) {
                    "cover" -> ThemeAccent.Cover
                    "system" -> ThemeAccent.System
                    else -> ThemeAccent.Fixed(rgb(a) ?: 0xFF0033)
                },
                background = ThemeBackground().let { d ->
                    ThemeBackground(
                        mode = bg.choice("mode", ThemeMode.entries, ThemeMode::key) ?: d.mode,
                        solid = rgb(bg.text("solid", 40)),
                        intensity = bg.num("intensity", 0f, 4f) ?: d.intensity,
                        saturation = bg.num("saturation", 0f, 4f) ?: d.saturation,
                        speed = bg.num("speed", 0f, 10f) ?: d.speed,
                        scale = bg.num("scale", 0.5f, 4f) ?: d.scale,
                        playerDim = bg.num("np_dim", 0f, 2f) ?: d.playerDim,
                        pageDim = bg.num("page_dim", 0f, 2f) ?: d.pageDim,
                        scrim = bg.num("scrim", 0f, 1f) ?: d.scrim,
                        scrimGradient = bg.pair("scrim_gradient", 0f, 1f),
                        layer = bg.partOrNull("layer")?.let {
                            ThemeLayer(it.num("opacity", 0f, 1f) ?: 0f, it.num("brightness", 0f, 4f, orNull = true), it.num("saturate", 0f, 4f, orNull = true))
                        }?.takeIf { it.opacity > 0f },
                        crossfadeSecs = bg.num("crossfade_secs", 0f, 10f) ?: d.crossfadeSecs,
                        autoDim = bg.num("auto_dim", 0f, 1f) ?: d.autoDim,
                        autoDimFrom = bg.num("auto_dim_from", 0f, 0.99f) ?: d.autoDimFrom,
                        blurPasses = bg.num("blur_passes", 0f, 12f)?.toInt() ?: d.blurPasses,
                        contrast = bg.num("np_contrast", 0f, 4f) ?: d.contrast,
                        fullscreenFullBleed = bg.num("fullscreen_fullbleed", 0f, 2f, orNull = true),
                    )
                },
                sung = paint(top.part("lyrics").text("sung_color", 40)),
                cover = ThemeCover(
                    layout = full.choice("layout", ThemeLayout.entries, ThemeLayout::key, orNull = true)
                        ?: ThemeLayout.Corner.takeIf { full.flag("corner_layout") == true }
                        ?: cover.choice("layout", ThemeLayout.entries, ThemeLayout::key),
                    shape = cover.choice("shape", ThemeShape.entries, ThemeShape::key),
                    radius = cover.num("radius", 0f, 1000f),
                    radiusShare = cover.num("radius_pct", 0f, 0.5f, orNull = true),
                    spinSecs = cover.num("spin_secs", 1f, 3600f) ?: 60f,
                    spinWhenPaused = cover.flag("spin_when_paused") ?: false,
                    recordDetails = cover.flag("record_details") ?: false,
                    size = cover.num("size", 0.1f, 4f),
                ),
                title = top.part("now_playing").let {
                    ThemeTitle(it.choice("title_align", ThemeAlign.entries, ThemeAlign::key), it.num("title_px", 1f, 400f), it.num("artist_px", 1f, 400f))
                },
                bar = ThemeBar(
                    radius = bar.num("bar_radius", 0f, 1000f),
                    color = paint(bar.text("bar_color", 40)),
                    progressPx = bar.num("progress_px", 0f, 100f),
                    progressRadius = bar.num("progress_radius", 0f, 1000f),
                    progressColor = paint(bar.text("progress_color", 40)),
                    progressTrack = bar.num("progress_track", 0f, 1f),
                    progressThumb = bar.flag("progress_thumb"),
                    thumbRadius = bar.num("thumb_radius", 0f, 1000f, orNull = true),
                ),
                app = ThemeApp(
                    font = app.text("font", 200)?.trim()?.ifEmpty { null },
                    pages = app.choice("page_bg", ThemePages.entries, ThemePages::key),
                    pageDim = app.num("page_dim", 0f, 2f, orNull = true),
                    pageSaturation = app.num("page_saturation", 0f, 4f, orNull = true),
                    pageContrast = app.num("page_contrast", 0f, 4f) ?: 1f,
                    pageScale = app.num("page_scale", 0.5f, 4f, orNull = true),
                    cardRadius = app.num("card_radius", 0f, 1000f),
                    thumbRadius = app.num("thumb_radius", 0f, 1000f),
                    panelRadius = app.num("panel_radius", 0f, 1000f),
                    searchRadius = app.num("search_radius", 0f, 1000f),
                    menuColor = paint(app.text("menu_color", 40)),
                    textColor = paint(app.text("text_color", 40)),
                    textDim = paint(app.text("text_dim", 40)),
                    playerSolid = rgb(app.text("np_solid", 40)),
                ),
            )
        }

        /**
         * An id as themes are published under: 3 to 40 of a-z, 0-9 and "-", not starting or ending
         * with the "-", and none of the names Windows keeps for devices. Also what makes
         * `<id>.json` a safe file name: no separators and no dots.
         */
        fun validId(id: String): Boolean {
            fun plain(c: Char) = c in 'a'..'z' || c in '0'..'9'
            if (id.length !in 3..40 || !plain(id.first()) || !plain(id.last()) || !id.all { plain(it) || it == '-' }) return false
            val device = id in setOf("con", "prn", "aux", "nul") || (id.length == 4 && (id.startsWith("com") || id.startsWith("lpt")) && id[3] in '0'..'9')
            return !device
        }

        /** The version the site wrote at the end of a file's [source]: the theme's page there, then "v" and a number. */
        fun versionOf(source: String, id: String): Long? {
            val page = source.substringAfterLast(" | ")
            val url = listOf("Aeri themes: ", "ytm-rs themes: ").firstOrNull { page.startsWith(it) }?.let { page.removePrefix(it) } ?: return null
            val rest = listOf("https://", "http://").firstOrNull { url.startsWith(it) }?.let { url.removePrefix(it) } ?: return null
            val host = rest.substringBefore('/', "")
            if (host.isEmpty() || host.any { it.isWhitespace() }) return null
            val path = rest.substringAfter('/')
            val start = "theme/$id v"
            if (!path.startsWith(start)) return null
            val n = path.removePrefix(start)
            if (n.isEmpty() || n.startsWith("0") || !n.all { it in '0'..'9' }) return null
            return n.toLongOrNull()
        }

        /** "#rrggbb", "white" or "black" as 0xRRGGBB; null for anything else. */
        fun rgb(name: String?): Int? = when {
            name == "white" -> 0xFFFFFF
            name == "black" -> 0x000000
            name != null && name.length == 7 && name[0] == '#' && name.drop(1).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' } -> name.drop(1).toInt(16)
            else -> null
        }

        private fun paint(name: String?): ThemePaint? =
            if (name == "accent" || name == "cover") ThemePaint.Accent else rgb(name)?.let { ThemePaint.Rgb(it) }

        private fun bad(what: String): Nothing = throw ThemeException(ThemeProblem.Invalid, what)

        /** What every value keeps to, drawn by the phone or not: numbers within a million, short lists, no endless text. */
        private fun within(v: JsonElement, depth: Int) {
            if (depth > MAX_DEPTH) bad("too deep")
            when (v) {
                is JsonObject -> v.values.forEach { within(it, depth + 1) }
                is JsonArray -> {
                    if (v.size > MAX_LIST) bad("a list is too long")
                    v.forEach { within(it, depth + 1) }
                }
                JsonNull -> {}
                is JsonPrimitive -> when {
                    v.isString -> if (v.content.length > MAX_TEXT || v.content.encodeToByteArray().size > MAX_TEXT) bad("a text is too long")
                    v.content == "true" || v.content == "false" -> {}
                    !number.matches(v.content) || v.content.toDouble().let { it !in -MAX_NUMBER..MAX_NUMBER } -> bad("a number")
                }
            }
        }
    }

    /** One object of the file, read field by field: null for a field left out, and no theme at all for one of the wrong kind. */
    private class Fields(private val o: JsonObject, private val path: String) {
        private fun wrong(key: String): Nothing = throw ThemeException(ThemeProblem.Invalid, "$path$key")

        /** The field, or null when it isn't there ([orNull]: or says null, where the format lets it). */
        private fun value(key: String, orNull: Boolean): JsonElement? {
            val v = o[key] ?: return null
            if (v is JsonNull) return if (orNull) null else wrong(key)
            return v
        }

        private fun number(v: JsonElement): Float? = (v as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toFloatOrNull()

        fun num(key: String, lo: Float, hi: Float, orNull: Boolean = false): Float? =
            value(key, orNull)?.let { (number(it) ?: wrong(key)).coerceIn(lo, hi) }

        fun pair(key: String, lo: Float, hi: Float): Pair<Float, Float>? {
            val v = value(key, orNull = true) ?: return null
            val n = (v as? JsonArray)?.map { number(it) ?: wrong(key) } ?: wrong(key)
            if (n.size != 2) wrong(key)
            return n[0].coerceIn(lo, hi) to n[1].coerceIn(lo, hi)
        }

        fun flag(key: String): Boolean? = value(key, orNull = false)?.let {
            when ((it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.content) {
                "true" -> true
                "false" -> false
                else -> wrong(key)
            }
        }

        /** Text as it is in the file. */
        fun word(key: String): String? = value(key, orNull = false)?.let { it.str ?: wrong(key) }

        /** One line of text, at most [max] letters. */
        fun text(key: String, max: Int): String? = word(key)?.let { line(it, max) }

        /** [text] its maker wrote to be read: with nothing in it that turns the text around it. */
        fun said(key: String, max: Int): String? = word(key)?.let { shown(it, max) }

        fun saidAll(key: String, max: Int): List<String> =
            value(key, orNull = false)?.let { v -> (v as? JsonArray)?.map { shown(it.str ?: wrong(key), max) } ?: wrong(key) }.orEmpty()

        /** One of [all]; a choice this version doesn't know reads as left out. */
        fun <T> choice(key: String, all: List<T>, name: (T) -> String, orNull: Boolean = false): T? {
            val v = value(key, orNull) ?: return null
            val s = v.str ?: wrong(key)
            return all.firstOrNull { name(it) == s }
        }

        fun partOrNull(key: String): Fields? = value(key, orNull = true)?.let { Fields(it as? JsonObject ?: wrong(key), "$path$key.") }

        fun part(key: String): Fields = partOrNull(key) ?: Fields(JsonObject(emptyMap()), "$path$key.")

        private fun line(s: String, max: Int): String {
            val clean = if (s.any(Char::isISOControl)) s.filterNot(Char::isISOControl) else s
            // Cut between characters, never inside one.
            return if (clean.codePointCount(0, clean.length) <= max) clean else clean.substring(0, clean.offsetByCodePoints(0, max))
        }
    }
}
