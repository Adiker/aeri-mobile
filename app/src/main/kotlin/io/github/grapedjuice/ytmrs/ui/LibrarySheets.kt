package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndSelectAll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Track

/**
 * "Add to playlist": New playlist first, then the playlists a song can go into (the
 * phone's, or the account's while signed in).
 */
@Composable
fun AddToPlaylistSheet(ui: Ui, track: Track) {
    val local by ui.library.playlists.all.collectAsState()
    val remote by ui.library.remote.collectAsState()
    val choices = remember(local, remote) { ui.library.choices() }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = sheetBottom())) {
        SheetTitle(stringResource(R.string.add_to_playlist))
        MenuItem(Icons.Plus, stringResource(R.string.new_playlist)) {
            ui.closeSheet()
            ui.newPlaylist(track)
        }
        Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Ytm.line))
        if (ui.library.signedIn && remote.playlists is Load.Loading) Loading()
        if (choices.isEmpty() && !(ui.library.signedIn && remote.playlists is Load.Loading)) {
            Text(
                stringResource(R.string.no_playlists_yet), color = Ytm.dim, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }
        for (p in choices) {
            MenuItem(Icons.ListMusic, p.name) {
                ui.closeSheet()
                ui.library.addTo(p, track) { ui.toast(it) }
            }
        }
    }
}

/** A sheet with one text field: a playlist's name. Done (or the keyboard's Done) saves it. */
@Composable
fun NameSheet(ui: Ui, ask: NameAsk) {
    val state = rememberTextFieldState(ask.initial)
    val focus = remember { FocusRequester() }
    LaunchedEffect(ask) {
        state.setTextAndSelectAll(ask.initial)
        focus.requestFocus()
    }
    val ok = PlaylistOps.cleanName(state.text.toString()).isNotEmpty()
    val done = {
        if (ok) {
            ui.closeSheet()
            ask.done(PlaylistOps.cleanName(state.text.toString()))
        }
    }
    Column(Modifier.imePadding().padding(bottom = sheetBottom())) {
        SheetTitle(ask.title)
        Box(
            Modifier.padding(horizontal = 16.dp).fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp))
                .background(Ytm.surface2).padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (state.text.isEmpty()) Text(stringResource(R.string.playlist_name), color = Ytm.dim, fontSize = 15.sp, maxLines = 1)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(color = Ytm.text, fontSize = 15.sp),
                cursorBrush = SolidColor(Ytm.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                onKeyboardAction = { done() },
                inputTransformation = { if (length > PlaylistOps.MAX_NAME) revertAllChanges() },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            SheetButton(stringResource(R.string.cancel), filled = false, enabled = true) { ui.closeSheet() }
            SheetButton(ask.confirm, filled = true, enabled = ok) { done() }
        }
    }
}

/** A sheet's pill button: the accent when [filled], else the surface. */
@Composable
fun SheetButton(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Box(
        // Not ready yet (a filled one): the plain button with its edge, so it is still seen.
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(22.dp))
            .background(if (filled && enabled) Ytm.accent else Ytm.surface2)
            .then(if (filled && !enabled) Modifier.border(1.dp, Ytm.line2, RoundedCornerShape(22.dp)) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (!enabled) Ytm.faint else if (filled) Ytm.onAccent else Ytm.text, style = tight(14.5.sp, FontWeight.Bold))
    }
}

/** A row in a sheet with a check on the chosen one (a language, a channel). */
@Composable
fun CheckRow(label: String, detail: String?, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Ytm.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, color = Ytm.dim, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (on) {
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Check, contentDescription = null, tint = Ytm.accent, modifier = Modifier.size(22.dp))
        }
    }
}

/** A list to pick one from; the chosen one has a check. Opens scrolled to it. */
@Composable
fun ChoiceSheet(ui: Ui, menu: ChoiceMenu) {
    val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (menu.options.indexOfFirst { it.on } - 2).coerceAtLeast(0))
    Column(Modifier.padding(bottom = sheetBottom())) {
        SheetTitle(menu.title)
        androidx.compose.foundation.lazy.LazyColumn(state = list) {
            items(menu.options.size) { i ->
                val o = menu.options[i]
                CheckRow(o.label, o.detail, o.on) {
                    ui.closeSheet()
                    menu.pick(i)
                }
            }
        }
    }
}

/** A question before something big or final: its title, what happens, Cancel and the action. */
@Composable
fun ConfirmSheet(ui: Ui, ask: ConfirmAsk) {
    Column(Modifier.padding(bottom = sheetBottom())) {
        SheetTitle(ask.title)
        Text(ask.body, color = Ytm.dim, fontSize = 14.5.sp, modifier = Modifier.padding(horizontal = 20.dp))
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            SheetButton(stringResource(R.string.cancel), filled = false, enabled = true) { ui.closeSheet() }
            SheetButton(ask.confirm, filled = true, enabled = true) {
                ui.closeSheet()
                ask.run()
            }
        }
    }
}
