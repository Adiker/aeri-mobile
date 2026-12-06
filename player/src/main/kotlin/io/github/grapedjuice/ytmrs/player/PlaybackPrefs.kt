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
import kotlin.math.pow

/** How loud songs play against each other. */
enum class Normalization {
    /** As loud as they were made. */
    Off,

    /** Loud songs turned down to YouTube's level. */
    Normal,

    /** All of them turned down a further 5 dB. */
    Quiet;

    /**
     * The player volume (0 to 1) for a song [loudnessDb] above YouTube's target. The player can
     * only turn songs down, so quieter ones play as they are.
     */
    fun gain(loudnessDb: Float?): Float {
        if (this == Off) return 1f
        val down = (loudnessDb ?: 0f).coerceAtLeast(0f) + if (this == Quiet) QUIET_DB else 0f
        return 10.0.pow(-down / 20.0).toFloat().coerceIn(0f, 1f)
    }

    private companion object {
        const val QUIET_DB = 5f
    }
}

/** The audio quality: what the stream is picked in. */
enum class Quality { Standard, Saver }

/** What downloads are kept as: AAC (in MP4), or Opus (in WebM) where the song has it. */
enum class DownloadFormat { Aac, Opus }

/**
 * Playback settings shared by the UI and the playback service (one process). Read from disk
 * once, off the main thread; until then the defaults hold.
 */
class PlaybackPrefs(context: Context) {
    private val app = context.applicationContext
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + disk)
    private val prefs by lazy { app.getSharedPreferences("playback", Context.MODE_PRIVATE) }

    private val _quality = MutableStateFlow(Quality.Standard)
    val quality: StateFlow<Quality> = _quality.asStateFlow()
    private val _skipSilence = MutableStateFlow(false)
    val skipSilence: StateFlow<Boolean> = _skipSilence.asStateFlow()
    private val _normalization = MutableStateFlow(Normalization.Normal)
    val normalization: StateFlow<Normalization> = _normalization.asStateFlow()
    private val _hideExplicit = MutableStateFlow(false)
    val hideExplicit: StateFlow<Boolean> = _hideExplicit.asStateFlow()
    private val _downloadFormat = MutableStateFlow(DownloadFormat.Aac)
    val downloadFormat: StateFlow<DownloadFormat> = _downloadFormat.asStateFlow()
    private val _wifiOnly = MutableStateFlow(true)

    /** Downloads wait for Wi-Fi (an unmetered network). */
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    init {
        scope.launch {
            _quality.value = Quality.entries.getOrNull(prefs.getInt(QUALITY, 0)) ?: Quality.Standard
            _skipSilence.value = prefs.getBoolean(SKIP_SILENCE, false)
            _normalization.value = Normalization.entries.getOrNull(prefs.getInt(NORMALIZE, 1)) ?: Normalization.Normal
            _hideExplicit.value = prefs.getBoolean(HIDE_EXPLICIT, false)
            _downloadFormat.value = DownloadFormat.entries.getOrNull(prefs.getInt(DOWNLOAD_FORMAT, 0)) ?: DownloadFormat.Aac
            _wifiOnly.value = prefs.getBoolean(WIFI_ONLY, true)
        }
    }

    fun setQuality(q: Quality) {
        _quality.value = q
        scope.launch { prefs.edit { putInt(QUALITY, q.ordinal) } }
    }

    fun setSkipSilence(on: Boolean) {
        _skipSilence.value = on
        scope.launch { prefs.edit { putBoolean(SKIP_SILENCE, on) } }
    }

    fun setNormalization(n: Normalization) {
        _normalization.value = n
        scope.launch { prefs.edit { putInt(NORMALIZE, n.ordinal) } }
    }

    fun setHideExplicit(on: Boolean) {
        _hideExplicit.value = on
        scope.launch { prefs.edit { putBoolean(HIDE_EXPLICIT, on) } }
    }

    fun setDownloadFormat(f: DownloadFormat) {
        _downloadFormat.value = f
        scope.launch { prefs.edit { putInt(DOWNLOAD_FORMAT, f.ordinal) } }
    }

    fun setWifiOnly(on: Boolean) {
        _wifiOnly.value = on
        scope.launch { prefs.edit { putBoolean(WIFI_ONLY, on) } }
    }

    private companion object {
        const val QUALITY = "quality"
        const val SKIP_SILENCE = "skipSilence"
        const val NORMALIZE = "normalize"
        const val HIDE_EXPLICIT = "hideExplicit"
        const val DOWNLOAD_FORMAT = "downloadFormat"
        const val WIFI_ONLY = "downloadWifiOnly"
    }
}
