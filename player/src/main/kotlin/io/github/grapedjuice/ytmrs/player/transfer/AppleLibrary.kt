package io.github.grapedjuice.ytmrs.player.transfer

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import kotlin.math.roundToInt

/**
 * Apple Music's File › Library › Export Library, and iTunes' before it: one XML list with every
 * song under "Tracks", and "Playlists" that name only the songs' numbers. It becomes the whole
 * library as one list and each playlist somebody made; the ones Apple makes for itself, podcasts,
 * films and audiobooks are left out.
 *
 * Read as it comes, not into a tree: a large library is tens of megabytes. The file names its
 * grammar by a web address, and nothing here ever fetches one.
 */
internal object AppleLibrary {
    /** [head] is the start of the file. */
    fun looksLike(head: String): Boolean = head.trimStart('\uFEFF', ' ', '\t', '\r', '\n').startsWith("<?xml") && "plist" in head

    fun read(input: InputStream, name: String): ReadLists {
        val found = Handler()
        try {
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = false; isValidating = false }
            val reader = factory.newSAXParser().xmlReader
            for (f in listOf("http://xml.org/sax/features/external-general-entities", "http://xml.org/sax/features/external-parameter-entities", "http://apache.org/xml/features/nonvalidating/load-external-dtd")) {
                // Not every parser knows them all; none of them gets past the resolver below either.
                runCatching { reader.setFeature(f, false) }
            }
            reader.contentHandler = found
            reader.setEntityResolver { _, _ -> InputSource(StringReader("")) }
            reader.parse(InputSource(input))
        } catch (e: SAXException) {
            throw ImportError(ImportProblem.NotText, e)
        }
        val music = found.tracks.filterValues(::isMusic)
        val library = music.values.map(::song)
        if (library.isEmpty()) throw ImportError(ImportProblem.NoSongs)
        val playlists = found.playlists.filter { it.own }.map { p -> WantedList(p.about["Name"] ?: name, p.songs.mapNotNull { id -> music[id]?.let(::song) }) }.filter { it.songs.isNotEmpty() }
        return ReadLists(listOf(WantedList(name, library, whole = true)) + playlists, skipped = found.tracks.size - music.size)
    }

    private fun isMusic(t: Map<String, String>): Boolean {
        if (t["Podcast"] == "true" || t["Movie"] == "true" || t["TV Show"] == "true") return false
        val kind = t["Kind"].orEmpty().lowercase()
        return "book" !in kind && !t["Name"].isNullOrBlank()
    }

    private fun song(t: Map<String, String>) = WantedSong(
        title = t["Name"].orEmpty().trim(),
        artists = ImportFile.splitArtists(t["Artist"], ImportFile.Joined.Guess),
        album = t["Album"]?.trim()?.ifEmpty { null },
        duration = t["Total Time"]?.toDoubleOrNull()?.takeIf { it > 0 }?.let { (it / 1000).roundToInt() },
    )

    private class Playlist {
        val about = HashMap<String, String>()
        val songs = ArrayList<String>()

        /** Made by the listener: not the library itself, Apple's own lists or a folder. */
        val own: Boolean get() = about["Master"] != "true" && about["Distinguished Kind"] == null && about["Folder"] != "true" && about["Visible"] != "false"
    }

    /**
     * The shape is fixed, so how deep a value is says what it belongs to: the top list's keys (1)
     * name the parts, 3 is one song or one playlist, 5 an entry of a playlist's.
     */
    private class Handler : DefaultHandler() {
        /** In the file's order. */
        val tracks = LinkedHashMap<String, Map<String, String>>()
        val playlists = ArrayList<Playlist>()

        private var depth = 0
        private var part: String? = null
        private var key: String? = null
        private val text = StringBuilder()
        private var track: HashMap<String, String>? = null
        private var playlist: Playlist? = null
        private var inItems = false

        override fun startElement(uri: String?, localName: String?, qName: String, attributes: Attributes?) {
            text.setLength(0)
            if (qName == "dict") {
                depth++
                if (depth == 3 && part == "Tracks") track = HashMap()
                if (depth == 3 && part == "Playlists") playlist = Playlist()
            } else if (qName == "array") {
                depth++
                if (depth == 4 && playlist != null && key == "Playlist Items") inItems = true
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.append(ch, start, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            when (qName) {
                "dict" -> {
                    if (depth == 3) {
                        track?.let { t -> t["Track ID"]?.let { id -> tracks[id] = t } }
                        playlist?.let { playlists.add(it) }
                        track = null
                        playlist = null
                    }
                    depth--
                }
                "array" -> {
                    if (depth == 4) inItems = false
                    depth--
                }
                "key" -> if (depth == 1) part = text.toString() else key = text.toString()
                "true", "false" -> value(qName)
                "string", "integer", "real", "date" -> value(text.toString())
            }
        }

        private fun value(v: String) {
            val k = key ?: return
            if (depth == 3) {
                track?.put(k, v)
                playlist?.about?.put(k, v)
            } else if (depth == 5 && inItems && k == "Track ID") {
                playlist?.songs?.add(v)
            }
        }
    }
}
