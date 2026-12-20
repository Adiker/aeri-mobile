package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.innertube.InnerTube
import io.github.grapedjuice.ytmrs.innertube.KeptLyrics
import io.github.grapedjuice.ytmrs.innertube.LyricsCache
import io.github.grapedjuice.ytmrs.innertube.LyricsSet
import io.github.grapedjuice.ytmrs.innertube.MemoryLyricsCache
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Fetched lyrics kept as small files in the app's cache folder, one per song, so a replay or a
 * restart asks nobody again: for as long as [KeptLyrics] says, "no lyrics" too. The least
 * recently used go when the folder passes [maxBytes]. A file that cannot be read is a miss.
 * Read and written only off the main thread (the lyrics client calls it from inside its fetch).
 */
class DiskLyricsCache(
    dir: () -> File,
    private val maxBytes: Long = 20L * 1024 * 1024,
    /** Now, in unix seconds. */
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
) : LyricsCache {
    private val folder by lazy { dir().also { it.mkdirs() } }
    private val memory = MemoryLyricsCache(16)

    // The first write looks over what earlier runs left.
    private var writes = 0

    /** A video id is letters, digits, `-` and `_`: anything else never names a file. */
    private fun file(videoId: String): File? =
        if (videoId.length in 1..32 && videoId.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }) File(folder, videoId + SUFFIX) else null

    private fun read(f: File): KeptLyrics? = runCatching {
        InnerTube.json.decodeFromString(KeptLyrics.serializer(), f.inputStream().use { GZIPInputStream(it).readBytes().decodeToString() })
    }.getOrNull()

    @Synchronized
    override fun get(videoId: String): LyricsSet? {
        memory.get(videoId)?.let { return it }
        val f = file(videoId)?.takeIf { it.isFile } ?: return null
        val kept = read(f)?.takeIf { it.videoId == videoId && it.good(now()) }
        if (kept == null) {
            f.delete()
            return null
        }
        // When it was last used, which is what the trimming goes by.
        f.setLastModified(now() * 1000)
        remember(videoId, kept.set)
        return kept.set
    }

    @Synchronized
    override fun put(videoId: String, set: LyricsSet) {
        remember(videoId, set)
        val f = file(videoId) ?: return
        val part = File(folder, "$videoId.part")
        try {
            val text = InnerTube.json.encodeToString(KeptLyrics.serializer(), KeptLyrics(videoId, now(), set, KeptLyrics.VERSION))
            GZIPOutputStream(part.outputStream()).use { it.write(text.encodeToByteArray()) }
            if (!part.renameTo(f)) part.delete()
            f.setLastModified(now() * 1000)
        } catch (_: java.io.IOException) {
            // A full disk only costs the cache.
            part.delete()
        }
        if (writes++ % TRIM_EVERY == 0) trim()
    }

    // "No lyrics" is only kept on disk, where it goes stale in days.
    private fun remember(videoId: String, set: LyricsSet) {
        if (set.sources.isNotEmpty()) memory.put(videoId, set)
    }

    /** Lets go of what is too old or cannot be read, then of the least recently used past [maxBytes]. */
    private fun trim() {
        val (good, gone) = folder.listFiles().orEmpty().partition { it.name.endsWith(SUFFIX) && read(it)?.good(now()) == true }
        gone.forEach { it.delete() }
        var left = good.sumOf { it.length() }
        for (f in good.sortedBy { it.lastModified() }) {
            if (left <= maxBytes) break
            left -= f.length()
            f.delete()
        }
    }

    /** What the saved lyrics take on disk, in bytes. Reads the disk. */
    fun bytes(): Long = folder.listFiles()?.sumOf { it.length() } ?: 0L

    /** Forgets every saved lyric. Writes the disk. */
    @Synchronized
    fun clear() {
        memory.clear()
        folder.listFiles()?.forEach { it.delete() }
    }

    private companion object {
        const val SUFFIX = ".json.gz"
        const val TRIM_EVERY = 25
    }
}
