package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.sources.onThisPhone
import io.github.grapedjuice.ytmrs.link.LinkCaps
import io.github.grapedjuice.ytmrs.link.LinkCode
import io.github.grapedjuice.ytmrs.link.LinkException
import io.github.grapedjuice.ytmrs.link.LinkFail
import io.github.grapedjuice.ytmrs.player.link.ComputerState
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.ConfirmAsk
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.PlaceIcons
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.SheetButton
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.computerLine
import io.github.grapedjuice.ytmrs.ui.computerTrouble
import io.github.grapedjuice.ytmrs.ui.openPlayOn
import io.github.grapedjuice.ytmrs.ui.pluralString
import io.github.grapedjuice.ytmrs.ui.tight
import io.github.grapedjuice.ytmrs.ui.uiFont
import kotlinx.coroutines.launch

/** Settings › Connections › Computer. The computer's own window sends people here by that name. */
internal val computerSection = SettingsSection(
    page = SettingsPage.Computer,
    group = null,
    icon = PlaceIcons.Computer,
    title = R.string.link_page,
) { ComputerPage(it) }

/** The row that opens the page, with the names of the paired computers. Not there on an Android that can't do it. */
@Composable
internal fun ComputerRow(model: AppModel) {
    val link = model.services.link
    if (!link.available) return
    val ui = LocalUi.current
    val now by link.now.collectAsState()
    Group(stringResource(R.string.link_name)) {
        val names = now.computers.joinToString { it.computer.name }
        NavRow(PlaceIcons.Computer, stringResource(R.string.link_page), names.ifEmpty { stringResource(R.string.link_row) }) {
            ui.go(Route.Settings(SettingsPage.Computer))
        }
    }
}

/** The paired computers, and pairing with one. */
@Composable
private fun ComputerPage(model: AppModel) {
    val link = model.services.link
    val now by link.now.collectAsState()
    val code = remember { FocusRequester() }
    // Those that could not be reached are tried again: someone is looking.
    LaunchedEffect(Unit) { link.look() }
    Column {
        Note(stringResource(R.string.link_page_note))
        for (c in now.computers) key(c.computer.id) { ComputerGroup(model, c) { code.requestFocus() } }
        if (now.computers.isNotEmpty()) Note(stringResource(R.string.link_syncs_note))
        PairGroup(code)
    }
}

/** One paired computer: how it stands, what is kept the same, sharing the sources with it, and forgetting it. [onPair] has it paired again. */
@Composable
private fun ComputerGroup(model: AppModel, c: ComputerState, onPair: () -> Unit) {
    val ui = LocalUi.current
    val link = model.services.link
    val id = c.computer.id
    val name = c.computer.name
    val sources by model.services.sources.list.list.collectAsState()
    Group(name) {
        val status = if (c.on) R.string.link_connected else if (c.trying) R.string.link_connecting else R.string.link_off
        val trouble = computerTrouble(c).takeIf { !c.on && !c.trying }
        Service(stringResource(status), if (c.on) computerLine(c) else trouble) {
            when {
                c.on -> SheetButton(stringResource(R.string.play_on), filled = true, enabled = true) { ui.openPlayOn() }
                // One that is away comes back by itself.
                c.trying || c.trouble == LinkFail.Away -> {}
                c.trouble == LinkFail.Unpaired -> SheetButton(stringResource(R.string.link_pair_do), filled = true, enabled = true) { onPair() }
                else -> SheetButton(stringResource(R.string.link_try_again), filled = false, enabled = true) { link.look() }
            }
        }
        val kinds = KINDS.filter { (cap, _) -> cap in c.caps }.map { (_, text) -> stringResource(text) }
        if (kinds.isNotEmpty()) {
            Divider()
            Service(stringResource(R.string.link_in_sync), kinds.joinToString(", ").replaceFirstChar { it.uppercase() }) {}
        }
        Divider()
        val left = sources.count { onThisPhone(it.url) }
        val words = listOfNotNull(
            stringResource(R.string.link_share_sources_detail, name),
            when {
                !c.computer.shareSources -> stringResource(R.string.link_share_sources_off, name)
                c.on && LinkCaps.SOURCES !in c.caps -> stringResource(R.string.link_share_sources_there, name)
                else -> null
            },
            if (left > 0) pluralString(R.plurals.link_share_sources_left_out, left, left) else null,
        )
        Box(Modifier.found(stringResource(R.string.find_share_sources))) {
            Toggle(stringResource(R.string.link_share_sources, name), words.joinToString(" "), c.computer.shareSources) { link.shareSources(id, it) }
        }
        Divider()
        NavRow(Icons.Trash, stringResource(R.string.link_forget), null, chevron = false) {
            ui.ask(ConfirmAsk(ui.string(R.string.link_forget_ask, name), ui.string(R.string.link_forget_body, name), ui.string(R.string.link_forget)) { link.forget(id) })
        }
    }
}

/** What syncs, by the capability that both have for it. */
private val KINDS = listOf(
    LinkCaps.SOUND to R.string.link_kind_sound,
    LinkCaps.HIDDEN to R.string.link_kind_hidden,
    LinkCaps.THEMES to R.string.link_kind_themes,
    LinkCaps.SOURCES to R.string.link_kind_sources,
)

/** Pairing with a computer by the code that it shows. */
@Composable
private fun PairGroup(focus: FocusRequester) {
    val ui = LocalUi.current
    val scope = rememberCoroutineScope()
    val keys = LocalSoftwareKeyboardController.current
    // Kept nowhere: it is gone with the page.
    val code = remember { TextFieldState() }
    var busy by remember { mutableStateOf(false) }
    var trouble by remember { mutableStateOf<LinkFail?>(null) }

    fun pair() {
        val typed = LinkCode.of(code.text) ?: return
        if (busy) return
        busy = true
        trouble = null
        scope.launch {
            try {
                val computer = ui.player.link.pair(typed)
                code.clearText()
                keys?.hide()
                ui.toast(ui.string(R.string.link_paired, computer.name))
            } catch (e: LinkException) {
                trouble = e.why
            } finally {
                busy = false
            }
        }
    }
    // The last character is all there is to wait for.
    LaunchedEffect(Unit) { snapshotFlow { code.text.length }.collect { if (it == LinkCode.LENGTH) pair() } }

    Group(stringResource(R.string.link_pair)) {
        val label = stringResource(R.string.link_code)
        Column(Modifier.aboveKeyboard().fillMaxWidth().padding(14.dp)) {
            Text(stringResource(R.string.link_type_code), color = Ytm.dim, fontSize = 13.5.sp, lineHeight = 1.4.em, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(Ytm.corners.button(24)).background(Ytm.surface2).padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (code.text.isEmpty()) Text("K7PQ-4M2X", color = Ytm.faint, fontSize = 18.sp, letterSpacing = 0.08.em, maxLines = 1)
                    BasicTextField(
                        state = code,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = TextStyle(fontFamily = uiFont, color = Ytm.text, fontSize = 18.sp, letterSpacing = 0.08.em),
                        cursorBrush = SolidColor(Ytm.accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                        onKeyboardAction = { pair() },
                        // Only what a code can have in it stays, so one can be pasted with its dash or spaces.
                        inputTransformation = {
                            val typed = LinkCode.clean(asCharSequence())
                            if (typed != asCharSequence().toString()) replace(0, length, typed)
                        },
                        outputTransformation = { if (length > LinkCode.HALF) replace(LinkCode.HALF, LinkCode.HALF, "-") },
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = label },
                    )
                }
                Spacer(Modifier.width(10.dp))
                SheetButton(stringResource(if (busy) R.string.link_pairing else R.string.link_pair_do), filled = true, enabled = code.text.length == LinkCode.LENGTH && !busy) { pair() }
            }
            trouble?.let { PairTrouble(pairTrouble(it), Modifier.padding(start = 4.dp, end = 4.dp, top = 10.dp)) }
        }
    }
}

@Composable
private fun PairTrouble(text: String, modifier: Modifier) {
    Text(text, color = Ytm.error, fontSize = 13.sp, lineHeight = 1.35.em, modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/** Why pairing came to nothing. */
@Composable
private fun pairTrouble(why: LinkFail): String = stringResource(
    when (why) {
        LinkFail.NoCode, LinkFail.WrongCode -> R.string.link_wrong_code
        LinkFail.Tries -> R.string.link_tries
        LinkFail.Offline -> R.string.link_offline
        LinkFail.Unreachable -> R.string.link_no_server
        LinkFail.Busy -> R.string.link_busy
        LinkFail.Outdated -> R.string.link_outdated
        LinkFail.NotSaved -> R.string.link_not_saved
        LinkFail.Away, LinkFail.Unpaired, LinkFail.NotProven, LinkFail.Lost -> R.string.link_not_paired
    },
)
