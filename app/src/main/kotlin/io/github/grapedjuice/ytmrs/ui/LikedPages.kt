package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.InnerTube
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.TrackPage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One account's LM read, kept across retries. Like the edits, page merges run on Main. */
internal class LikedPages {
    private var token: String? = null
    private var tracks = emptyList<Track>()
    // Count progress by the rows received, even if every new song was just unliked.
    private val seen = HashSet<String>()
    private val edited = HashSet<String>()
    private val consumed = HashSet<String>()

    fun edit(track: Track, on: Boolean): List<Track> {
        edited += track.id
        val rest = tracks.filterNot { it.id == track.id }
        tracks = if (on) listOf(track) + rest else rest
        return tracks
    }

    suspend fun read(
        fetch: suspend (String?) -> Load<TrackPage>,
        preview: (List<Track>) -> Unit,
    ): Load<List<Track>> {
        // The header can report just the first page's size. Follow the actual continuation.
        repeat(InnerTube.MAX_PLAYLIST_PAGES + 1) {
            val result = fetch(token)
            currentCoroutineContext().ensureActive()
            when (result) {
                is Load.Failed -> return result
                Load.Loading -> error("Expected a page")
                is Load.Ready -> {
                    val page = result.value
                    val next = page.continuation
                    // A broken or looping continuation must not replace the offline list.
                    if (next != null && (next.isBlank() || next == token || next in consumed)) return Load.Failed(R.string.error_generic)
                    val fresh = page.tracks.filter { seen.add(it.id) }
                    if (next == null && token != null && fresh.isEmpty()) return Load.Failed(R.string.error_generic)
                    tracks = tracks + fresh.filterNot { it.id in edited }
                    if (next == null) {
                        consumed.clear()
                        seen.clear()
                        edited.clear()
                        return Load.Ready(tracks)
                    }
                    if (tracks.isNotEmpty()) preview(tracks)
                    token?.let { consumed += it }
                    token = next
                }
            }
        }
        // Keep the cursor for a manual retry instead of declaring a capped list complete.
        return Load.Failed(R.string.error_generic)
    }
}
