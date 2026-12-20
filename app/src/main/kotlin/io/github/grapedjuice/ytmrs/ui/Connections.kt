package io.github.grapedjuice.ytmrs.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.scrobble.ListenBrainz
import io.github.grapedjuice.ytmrs.innertube.scrobble.ScrobbleApiError
import io.github.grapedjuice.ytmrs.innertube.scrobble.ScrobbleError
import io.github.grapedjuice.ytmrs.player.ScrobbleState
import io.github.grapedjuice.ytmrs.player.Scrobbler
import io.github.grapedjuice.ytmrs.player.UpdateState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** No app on the phone opens web pages. */
private class NoBrowser : IOException("no browser")

/** Opens [url] in the person's browser. False when no app can. */
internal fun openInBrowser(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/**
 * Settings › Connections: signing in to and out of Last.fm and ListenBrainz. Kept for the
 * whole process, so a Last.fm sign-in goes on while the person is in their browser allowing it,
 * and finishes when they come back.
 */
class ConnectionsModel(context: Context, private val scrobbler: Scrobbler) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state: StateFlow<ScrobbleState> get() = scrobbler.state

    /** Waiting for the person to allow the app on the Last.fm page. */
    val lastFmWaiting = MutableStateFlow(false)
    val listenBrainzBusy = MutableStateFlow(false)

    /** What went wrong last, shown under the service until the next try. */
    val lastFmError = MutableStateFlow<String?>(null)
    val listenBrainzError = MutableStateFlow<String?>(null)

    /** The ListenBrainz fields, kept while the page is away. */
    val token = TextFieldState()
    val server = TextFieldState()

    private val _notes = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** Things to say in a toast, wherever the app is. */
    val notes: SharedFlow<String> = _notes.asSharedFlow()
    private var lastFmJob: Job? = null

    init {
        scope.launch { scrobbler.lastFmRevoked.collect { _notes.tryEmit(app.getString(R.string.lastfm_signed_out)) } }
    }

    fun connectLastFm() {
        if (lastFmJob?.isActive == true) return
        lastFmError.value = null
        lastFmWaiting.value = true
        lastFmJob = scope.launch {
            try {
                val name = scrobbler.connectLastFm { url ->
                    Log.i(TAG, "opening the Last.fm page to allow the app")
                    if (!openInBrowser(app, url)) throw NoBrowser()
                }
                _notes.tryEmit(app.getString(R.string.lastfm_connected, name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val text = errorText(e)
                lastFmError.value = text
                _notes.tryEmit(errorToast(app.getString(R.string.lastfm), text))
            } finally {
                lastFmWaiting.value = false
            }
        }
    }

    /** Stops waiting for the Last.fm page. */
    fun cancelLastFm() {
        lastFmJob?.cancel()
    }

    fun disconnectLastFm() {
        scope.launch { scrobbler.disconnectLastFm() }
    }

    fun connectListenBrainz() {
        if (listenBrainzBusy.value) return
        listenBrainzError.value = null
        listenBrainzBusy.value = true
        scope.launch {
            try {
                val name = scrobbler.connectListenBrainz(token.text.toString(), server.text.toString())
                token.clearText()
                _notes.tryEmit(app.getString(R.string.listenbrainz_connected, name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val text = errorText(e)
                Log.i(TAG, "ListenBrainz did not connect: ${e.javaClass.simpleName}")
                listenBrainzError.value = text
                _notes.tryEmit(errorToast(app.getString(R.string.listenbrainz), text))
            } finally {
                listenBrainzBusy.value = false
            }
        }
    }

    fun disconnectListenBrainz() {
        scope.launch { scrobbler.disconnectListenBrainz() }
    }

    /** [text] with the service it is about before it, unless it names it itself. */
    private fun errorToast(service: String, text: String): String =
        if (service in text) text.replaceFirstChar { it.uppercase() } else app.getString(R.string.connection_error, service, text)

    private fun errorText(e: Exception): String = when (e) {
        is ScrobbleError.Unavailable -> app.getString(R.string.lastfm_unavailable)
        is ScrobbleError.NotAllowed -> app.getString(R.string.lastfm_not_allowed)
        is ScrobbleError.TokenMissing -> app.getString(R.string.listenbrainz_token_missing)
        is ScrobbleError.TokenRefused -> app.getString(R.string.listenbrainz_token_refused)
        is ScrobbleError.ServerInvalid -> app.getString(R.string.listenbrainz_server_invalid)
        is ScrobbleError.NotAServer -> app.getString(R.string.listenbrainz_not_a_server)
        is ScrobbleError.NotSaved -> app.getString(R.string.connection_not_saved)
        is NoBrowser -> app.getString(R.string.lastfm_no_browser)
        is ScrobbleApiError -> e.detail.ifBlank { e.code.toString() }
        is IOException -> app.getString(R.string.connection_no_network)
        // Nothing expected: its own words are for a log, not a person.
        else -> app.getString(R.string.connection_failed)
    }

    private companion object {
        const val TAG = "aeri"
    }
}

/** Settings › Connections. */
@Composable
internal fun ConnectionsPage(model: AppModel) {
    val c = model.connections
    val context = LocalContext.current
    val state by c.state.collectAsState()
    val waiting by c.lastFmWaiting.collectAsState()
    val lastFmError by c.lastFmError.collectAsState()
    val busy by c.listenBrainzBusy.collectAsState()
    val lbError by c.listenBrainzError.collectAsState()
    Column {
        Group(stringResource(R.string.lastfm)) {
            val user = state.lastFmUser
            val detail = when {
                user != null -> stringResource(R.string.lastfm_connected, user)
                !state.lastFmAvailable -> stringResource(R.string.lastfm_unavailable)
                waiting -> stringResource(R.string.lastfm_allow)
                else -> stringResource(R.string.lastfm_detail)
            }
            Service(stringResource(R.string.lastfm), detail) {
                when {
                    user != null -> SheetButton(stringResource(R.string.disconnect), filled = false, enabled = true) { c.disconnectLastFm() }
                    !state.lastFmAvailable -> {}
                    waiting -> SheetButton(stringResource(R.string.cancel), filled = false, enabled = true) { c.cancelLastFm() }
                    else -> SheetButton(stringResource(R.string.connect), filled = true, enabled = true) { c.connectLastFm() }
                }
            }
            if (user == null && !waiting) lastFmError?.let { Trouble(it) }
        }
        Group(stringResource(R.string.listenbrainz)) {
            val user = state.listenBrainzUser
            val host = state.listenBrainzServer?.toUri()?.host
            val detail = when {
                user != null && host != null -> stringResource(R.string.listenbrainz_connected_server, user, host)
                user != null -> stringResource(R.string.listenbrainz_connected, user)
                else -> stringResource(R.string.listenbrainz_detail)
            }
            Service(stringResource(R.string.listenbrainz), detail) {
                if (user != null) SheetButton(stringResource(R.string.disconnect), filled = false, enabled = true) { c.disconnectListenBrainz() }
            }
            if (user == null) {
                Field(c.token, stringResource(R.string.user_token), stringResource(R.string.listenbrainz_token_hint), secret = true, last = false) {}
                Field(c.server, stringResource(R.string.listenbrainz_server), stringResource(R.string.listenbrainz_server_hint), secret = false, last = true) {
                    if (c.token.text.isNotBlank()) c.connectListenBrainz()
                }
                lbError?.let { Trouble(it) }
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
                    SheetButton(stringResource(R.string.connect), filled = true, enabled = c.token.text.isNotBlank() && !busy) { c.connectListenBrainz() }
                }
                Divider()
                NavRow(Icons.Link, stringResource(R.string.listenbrainz_token_link), null, trailing = Icons.External) {
                    openInBrowser(context, ListenBrainz.SETTINGS_URL)
                }
            }
        }
        Note(stringResource(R.string.connections_note))
    }
}

/** A service's name and what it does or who it is connected as, with its button beside them. */
@Composable
private fun Service(title: String, detail: String, button: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold))
            Text(detail, color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em)
        }
        button()
    }
}

/** What went wrong, under the service it is about. */
@Composable
private fun Trouble(text: String) {
    Text(
        text.replaceFirstChar { it.uppercase() }, color = Palette.fallbackAccent, fontSize = 13.sp, lineHeight = 1.35.em,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
    )
}

/** A labeled one-line field: 48 high, round, on the overlay color. */
@Composable
private fun Field(state: TextFieldState, label: String, hint: String, secret: Boolean, last: Boolean, done: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
        Text(label, color = Ytm.dim, style = tight(12.5.sp, FontWeight.SemiBold), modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(Ytm.surface2).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (state.text.isEmpty()) Text(hint, color = Ytm.faint, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            val style = TextStyle(color = Ytm.text, fontSize = 14.5.sp)
            val field = Modifier.fillMaxWidth().semantics { contentDescription = label }
            if (secret) {
                // A token is as good as a password: dots, and nothing suggested or learned.
                BasicSecureTextField(
                    state = state,
                    textStyle = style,
                    cursorBrush = SolidColor(Ytm.accent),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = if (last) ImeAction.Done else ImeAction.Next),
                    onKeyboardAction = if (last) ({ done() }) else null,
                    modifier = field,
                )
            } else {
                BasicTextField(
                    state = state,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    textStyle = style,
                    cursorBrush = SolidColor(Ytm.accent),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = if (last) ImeAction.Done else ImeAction.Next),
                    onKeyboardAction = if (last) ({ done() }) else null,
                    modifier = field,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- updates

/** Settings › About's Updates group: where the check stands, Check now, and Automatic updates. */
@Composable
internal fun UpdatesGroup(model: AppModel) {
    val updates = model.services.updates
    val context = LocalContext.current
    val state by updates.state.collectAsState()
    val auto by updates.auto.collectAsState()
    Group(stringResource(R.string.grp_updates)) {
        val s = state
        val status = when (s) {
            UpdateState.Idle -> null
            UpdateState.Checking -> stringResource(R.string.checking_for_updates)
            UpdateState.UpToDate -> stringResource(R.string.up_to_date, updates.version)
            is UpdateState.Available -> stringResource(R.string.update_available, s.update.version)
            is UpdateState.Limited -> pluralString(R.plurals.update_rate_limited, s.minutes, s.minutes)
            is UpdateState.Failed -> stringResource(if (s.offline) R.string.update_failed_offline else R.string.update_failed)
        }
        Service(stringResource(R.string.check_for_updates), status ?: stringResource(R.string.version_is, updates.version)) {
            if (s is UpdateState.Available) {
                SheetButton(stringResource(R.string.download), filled = true, enabled = true) { openInBrowser(context, s.update.url) }
            } else {
                SheetButton(stringResource(R.string.check_now), filled = false, enabled = s != UpdateState.Checking) { updates.check() }
            }
        }
        Divider()
        Toggle(stringResource(R.string.automatic_updates), stringResource(R.string.automatic_updates_detail), auto) { updates.setAuto(it) }
    }
}
