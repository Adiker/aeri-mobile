package io.github.grapedjuice.ytmrs.player

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import io.github.grapedjuice.ytmrs.innertube.update.RateLimited
import io.github.grapedjuice.ytmrs.innertube.update.Update
import io.github.grapedjuice.ytmrs.innertube.update.UpdateCheck
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Where the update check stands, for Settings › About. */
sealed interface UpdateState {
    /** Not asked yet. */
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val update: Update) : UpdateState

    /** GitHub is limiting checks from this network for about [minutes]. */
    data class Limited(val minutes: Int) : UpdateState

    /** The check did not work; [offline]: GitHub could not be reached. */
    data class Failed(val offline: Boolean) : UpdateState
}

/**
 * Looks for a newer release, as the desktop app does: when asked in Settings, and by itself
 * at most once a day while "Automatic updates" is on. The phone installs nothing by itself:
 * a newer release with a package is only offered as a download.
 */
class Updates(context: Context, private val http: OkHttpClient, val version: String) {
    private val prefs by lazy { context.applicationContext.getSharedPreferences("updates", Context.MODE_PRIVATE) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _auto = MutableStateFlow(true)

    /** Check for new versions by itself (on unless switched off, as on the desktop). */
    val auto: StateFlow<Boolean> = _auto.asStateFlow()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    init {
        scope.launch {
            _auto.value = prefs.getBoolean(AUTO, true)
            // What the last check found is shown until this version catches up with it.
            val found = prefs.getString(FOUND_VERSION, null)
            val url = prefs.getString(FOUND_URL, null)
            if (found != null && url != null && _state.value == UpdateState.Idle) {
                if (UpdateCheck.wanted(found, version)) _state.value = UpdateState.Available(Update(found, url))
                else prefs.edit { remove(FOUND_VERSION).remove(FOUND_URL) }
            }
        }
    }

    fun setAuto(on: Boolean) {
        _auto.value = on
        scope.launch { prefs.edit { putBoolean(AUTO, on) } }
    }

    /** Asks now. [found] hears of a newer version, on a background thread. */
    fun check(found: ((Update) -> Unit)? = null) {
        if (job?.isActive == true) return
        _state.value = UpdateState.Checking
        job = scope.launch {
            val result = try {
                val update = UpdateCheck.check(http, version)
                prefs.edit {
                    putLong(CHECKED_AT, System.currentTimeMillis())
                    if (update != null) putString(FOUND_VERSION, update.version).putString(FOUND_URL, update.url)
                    else remove(FOUND_VERSION).remove(FOUND_URL)
                }
                if (update != null) UpdateState.Available(update) else UpdateState.UpToDate
            } catch (e: CancellationException) {
                throw e
            } catch (e: RateLimited) {
                UpdateState.Limited(e.minutes)
            } catch (e: Exception) {
                Log.w(TAG, "the update check failed: ${e.javaClass.simpleName}")
                UpdateState.Failed(e is UnknownHostException || e is SocketException || e is SocketTimeoutException)
            }
            _state.value = result
            if (result is UpdateState.Available) found?.invoke(result.update)
        }
    }

    /**
     * The check the app makes by itself as it opens: only with "Automatic updates" on, and at
     * most once a day. A failure is quiet (the next day asks again); [found] hears of a newer version.
     */
    fun autoCheck(now: Long = System.currentTimeMillis(), found: (Update) -> Unit) {
        scope.launch {
            if (!prefs.getBoolean(AUTO, true)) return@launch
            if (!due(prefs.getLong(CHECKED_AT, 0L), now)) return@launch
            if (job?.isActive == true) return@launch
            job = launch {
                try {
                    // Marked first, so a failing check is not repeated at every launch.
                    prefs.edit { putLong(CHECKED_AT, now) }
                    val update = UpdateCheck.check(http, version)
                    prefs.edit {
                        if (update != null) putString(FOUND_VERSION, update.version).putString(FOUND_URL, update.url)
                        else remove(FOUND_VERSION).remove(FOUND_URL)
                    }
                    if (update != null) {
                        _state.value = UpdateState.Available(update)
                        found(update)
                    } else if (_state.value is UpdateState.Available) {
                        _state.value = UpdateState.Idle
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        private const val TAG = "aeri"
        private const val AUTO = "auto"
        private const val CHECKED_AT = "checkedAt"
        private const val FOUND_VERSION = "foundVersion"
        private const val FOUND_URL = "foundUrl"
        const val DAY_MS = 24 * 60 * 60 * 1000L

        /** Whether a day has gone by since the last check (or the clock went back past it). */
        fun due(checkedAt: Long, now: Long): Boolean = checkedAt <= 0L || now - checkedAt >= DAY_MS || now < checkedAt
    }
}
