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

    init {
        scope.launch {
            try {
                _songCacheMb.value = SongCacheSize.nearest(prefs.getInt(SONG_CACHE_MB, SongCacheSize.DEFAULT_MB))
            } finally {
                loaded.complete(Unit)
            }
        }
    }

    fun setSongCacheMb(mb: Int) {
        _songCacheMb.value = mb
        scope.launch { prefs.edit { putInt(SONG_CACHE_MB, mb) } }
    }

    private companion object {
        const val SONG_CACHE_MB = "song_cache_mb"
    }
}
