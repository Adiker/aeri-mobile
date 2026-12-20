package io.github.grapedjuice.ytmrs.innertube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Translates lyric lines into a language, as the desktop app does: Unison's translate endpoint
 * first, then Google Translate's keyless endpoints for what is still missing. Pure parsing lives
 * in [TranslateParse] and is tested; this class only asks.
 */
class Translator(
    private val http: OkHttpClient,
    private val unisonUrl: String = UNISON_TRANSLATE,
    private val googleUrls: List<Pair<String, String>> = GOOGLE,
) {
    /**
     * [lines] translated into [target] (a language code), the same size and order; null where
     * nothing could be had or the translation is the line itself. [from] is the lyrics' language
     * when known. Songs in the target language are left alone (unless a line is not Latin).
     */
    suspend fun translate(lines: List<String>, target: String, from: String? = null): List<String?> {
        // Distinct sung lines only: choruses repeat.
        val uniq = LinkedHashMap<String, Int>()
        for (l in lines) {
            val t = l.trim()
            if (t.isNotEmpty() && t != "♪" && t !in uniq) uniq[t] = uniq.size
        }
        if (uniq.isEmpty()) return lines.map { null }
        val texts = uniq.keys.toList()
        val out = arrayOfNulls<String>(texts.size)
        try {
            val rows = unison(texts, from, target)
            for (i in texts.indices) out[i] = rows[i]?.takeIf { !it.equals(texts[i], ignoreCase = true) }
        } catch (_: IOException) {
        } catch (_: RuntimeException) {
            // Unison's answer was not what was asked for: Google gets all of it.
        }
        val need = texts.indices.filter { out[it] == null }
        val sameLanguage = from != null && TranslateParse.sameLanguage(from, target)
        if (need.isNotEmpty() && (!sameLanguage || need.any { TranslateParse.nonLatin(texts[it]) })) {
            // Non-Latin lines first, so one language leads the detection.
            val order = need.sortedBy { if (TranslateParse.nonLatin(texts[it])) 0 else 1 }
            try {
                val got = google(order.map { texts[it] }, target)
                for ((k, i) in order.withIndex()) out[i] = got.getOrNull(k)?.takeIf { !it.equals(texts[i], ignoreCase = true) }
            } catch (_: IOException) {
            } catch (_: RuntimeException) {
            }
        }
        return lines.map { l -> uniq[l.trim()]?.let { out[it] } }
    }

    private suspend fun unison(lines: List<String>, from: String?, target: String): List<String?> {
        val body = buildJsonObject {
            put("lines", buildJsonArray { lines.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            put("to", target)
            if (from != null) put("from", from)
        }
        val req = Request.Builder().url(unisonUrl)
            .post(InnerTube.json.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON))
            .build()
        http.newCall(req).await(15_000).use { resp ->
            if (!resp.isSuccessful) throw ApiError(resp.code, "")
            return TranslateParse.unison(InnerTube.json.parseToJsonElement(resp.body.string()), lines.size)
        }
    }

    private suspend fun google(lines: List<String>, target: String): List<String?> {
        var last: IOException? = null
        for ((base, client) in googleUrls) {
            val url = base.toHttpUrl().newBuilder()
                .addQueryParameter("client", client)
                .addQueryParameter("sl", "auto")
                .addQueryParameter("tl", target)
                .addQueryParameter("dt", "t")
                .build()
            val req = Request.Builder().url(url)
                .post(FormBody.Builder().add("q", lines.joinToString(TranslateParse.SEPARATOR)).build())
                .build()
            try {
                http.newCall(req).await(15_000).use { resp ->
                    if (!resp.isSuccessful) throw ApiError(resp.code, "")
                    return TranslateParse.google(InnerTube.json.parseToJsonElement(resp.body.string()), lines.size)
                }
            } catch (e: IOException) {
                last = e
            }
        }
        throw last ?: IOException("no translation endpoint")
    }

    companion object {
        const val UNISON_TRANSLATE = "https://unison.betterlyrics.org/translate"

        /** The same API under two client ids: when one is turned away for a while, the other still answers. */
        val GOOGLE = listOf(
            "https://translate.googleapis.com/translate_a/single" to "gtx",
            "https://clients5.google.com/translate_a/single" to "dict-chrome-ex",
        )
        private val JSON = "application/json".toMediaType()
    }
}

/** Reading the translation services' answers. */
object TranslateParse {
    /** Lines are joined with this for Google, which keeps it through translation. */
    const val SEPARATOR = "\n\n;\n\n"

    /** Unison's per-line translations, [n] of them; null where it says the line needs none or gave none. Throws when the answer has no [n] lines. */
    fun unison(v: JsonElement, n: Int): List<String?> {
        val rows = (v as? JsonObject)?.get("lines") as? JsonArray ?: throw IOException("unison: no lines")
        if (rows.size != n) throw IOException("unison answered ${rows.size} lines for $n")
        return rows.map { r ->
            val o = r as? JsonObject
            val needs = o?.get("needsTranslation")?.let { runCatching { it.jsonPrimitive.boolean }.getOrNull() } ?: true
            o?.get("translation")?.takeIf { needs }?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    /** Google's answer: the pieces' texts joined, then cut back into [n] lines at the separator (or, failing that, at ';' or at line breaks). */
    fun google(v: JsonElement, n: Int): List<String?> {
        val text = StringBuilder()
        for (part in (v as? JsonArray)?.getOrNull(0)?.jsonArray.orEmpty()) {
            part.jsonArray.getOrNull(0)?.jsonPrimitive?.contentOrNull?.let { text.append(it) }
        }
        val whole = text.toString()
        var out = whole.split(SEPARATOR)
        if (out.size < n) {
            val semi = whole.split(';').filter { it.isNotBlank() }
            val nl = whole.lines().filter { it.isNotBlank() }
            when {
                semi.size == n -> out = semi
                nl.size == n -> out = nl
                out.size == 1 && n > 1 -> throw IOException("translation failed to split: expected $n, got 1")
            }
        }
        return List(n) { i -> out.getOrNull(i)?.trim()?.takeIf { it.isNotEmpty() } }
    }

    private fun base(s: String) = s.split('-', '_').first().lowercase()

    /** Whether two language codes are the same language, regions aside. */
    fun sameLanguage(a: String, b: String) = base(a) == base(b)

    /** Whether a line has letters outside the Latin script (kana, hangul, Cyrillic, ...). */
    fun nonLatin(s: String): Boolean = s.any { c ->
        c.isLetter() && c.code !in 0..0x024F && c.code !in 0x1E00..0x1EFF && c.code !in 0x2C60..0x2C7F && c.code !in 0xA720..0xA7FF && c.code !in 0xFF21..0xFF5A
    }
}
