package io.github.grapedjuice.ytmrs.player.sources

import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.grapedjuice.ytmrs.innertube.scrobble.Credentials
import io.github.grapedjuice.ytmrs.innertube.sources.SourceClient
import io.github.grapedjuice.ytmrs.innertube.sources.SourceFinder
import io.github.grapedjuice.ytmrs.innertube.sources.UserSource
import okhttp3.OkHttpClient

/**
 * The user's own audio sources: small web services at addresses they gave, asked for a song's
 * audio before YouTube is. The app comes with none and names none.
 */
class Sources internal constructor(context: Context, http: OkHttpClient, version: String, vault: Credentials) {
    val list = SourceList(vault)
    val prefs = SourcePrefs(context)
    internal val client = SourceClient(http, version, now = SystemClock::elapsedRealtime)
    internal val finder = SourceFinder(client) { Log.w(TAG, it) }

    /**
     * Asks the address the user pasted whether a source is there, by its manifest and one search: the
     * source to add to [list], once they agree. Throws
     * [SourceNotAdded][io.github.grapedjuice.ytmrs.innertube.sources.SourceNotAdded].
     */
    suspend fun check(pasted: String): UserSource = finder.check(pasted, list.list.value)

    /** Asks a source of the list the same. One that answers is asked for songs again at once, if it was left out for a while. */
    suspend fun test(source: UserSource) = finder.test(source)

    private companion object {
        const val TAG = "aeri"
    }
}
