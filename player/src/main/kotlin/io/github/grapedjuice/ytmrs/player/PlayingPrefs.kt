package io.github.grapedjuice.ytmrs.player

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Settings of how songs are played, in a file of their own. Read from disk once, off the main
 * thread; until then each is at its default.
 */
class PlayingPrefs(context: Context) {
    private val app = context.applicationContext
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + disk)
    private val prefs by lazy { app.getSharedPreferences("playing", Context.MODE_PRIVATE) }

    /** Done once the saved settings are read. */
    val loaded = kotlinx.coroutines.CompletableDeferred<Unit>()

    private val _songCacheMb = MutableStateFlow(SongCacheSize.DEFAULT_MB)

    /** The most space played songs are kept in, in MB: one of [SongCacheSize.CHOICES], 0 to keep none. */
    val songCacheMb: StateFlow<Int> = _songCacheMb.asStateFlow()

    private val _skipParts = MutableStateFlow(false)

    /** Skip the parts of music videos that aren't music ([PartSkips]). */
    val skipParts: StateFlow<Boolean> = _skipParts.asStateFlow()

    init {
        scope.launch {
            try {
                _songCacheMb.value = SongCacheSize.nearest(prefs.getInt(SONG_CACHE_MB, SongCacheSize.DEFAULT_MB))
                _skipParts.value = prefs.getBoolean(SKIP_PARTS, false)
            } finally {
                loaded.complete(Unit)
            }
        }
    }

    fun setSongCacheMb(mb: Int) {
        _songCacheMb.value = mb
        scope.launch { prefs.edit { putInt(SONG_CACHE_MB, mb) } }
    }

    fun setSkipParts(on: Boolean) {
        _skipParts.value = on
        scope.launch { prefs.edit { putBoolean(SKIP_PARTS, on) } }
    }

    private companion object {
        const val SONG_CACHE_MB = "song_cache_mb"
        const val SKIP_PARTS = "skip_parts"
    }
}
