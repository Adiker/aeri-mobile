package io.github.grapedjuice.ytmrs.ui.transfer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.transfer.ImportProblem
import io.github.grapedjuice.ytmrs.player.transfer.ImportState
import io.github.grapedjuice.ytmrs.player.transfer.ImportStep
import io.github.grapedjuice.ytmrs.player.transfer.ImportTo
import io.github.grapedjuice.ytmrs.player.transfer.Importer
import io.github.grapedjuice.ytmrs.player.transfer.ListInfo
import io.github.grapedjuice.ytmrs.player.transfer.SpotifyPlaylist
import io.github.grapedjuice.ytmrs.player.transfer.WantedSong
import io.github.grapedjuice.ytmrs.ui.AccountState
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.ConfirmAsk
import io.github.grapedjuice.ytmrs.ui.GlassHeader
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LineBones
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.NameAsk
import io.github.grapedjuice.ytmrs.ui.PageTitle
import io.github.grapedjuice.ytmrs.ui.PickMark
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SectionTitle
import io.github.grapedjuice.ytmrs.ui.SheetButton
import io.github.grapedjuice.ytmrs.ui.Skeleton
import io.github.grapedjuice.ytmrs.ui.TitleBone
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.glass.underGlass
import io.github.grapedjuice.ytmrs.ui.headerScroll
import io.github.grapedjuice.ytmrs.ui.pageEndPadding
import io.github.grapedjuice.ytmrs.ui.pluralString
import io.github.grapedjuice.ytmrs.ui.settings.Divider
import io.github.grapedjuice.ytmrs.ui.settings.Group
import io.github.grapedjuice.ytmrs.ui.settings.NavRow
import io.github.grapedjuice.ytmrs.ui.settings.Note
import io.github.grapedjuice.ytmrs.ui.settings.Radio
import io.github.grapedjuice.ytmrs.ui.settings.pick
import io.github.grapedjuice.ytmrs.ui.statusTop
import io.github.grapedjuice.ytmrs.ui.tight
import java.io.IOException

/**
 * Bringing playlists in from other services, one step after the other: what to read, which of
 * its playlists and where to, the search, the songs that aren't certain, and how it went. The
 * [Importer] does the work, whether or not this page is up.
 */
@Composable
internal fun ImportPage(model: AppModel) {
    val ui = LocalUi.current
    val app = LocalContext.current.applicationContext
    val importer = model.importer
    val s = importer.state.collectAsState().value
    val account by model.account.state.collectAsState()
    val signedIn = account is AccountState.SignedIn
    LaunchedEffect(Unit) {
        model.services.accountLoaded.await()
        importer.load()
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from ->
        if (from != null) importer.readFile({ fileName(app, from) }) { app.contentResolver.openInputStream(from) ?: throw IOException("nothing there") }
    }

    val title = stringResource(R.string.import_playlists)
    val list = rememberLazyListState()
    // Each step begins at its top; coming back to one is where it was left.
    var seen by rememberSaveable { mutableStateOf(s.step) }
    LaunchedEffect(s.step) {
        if (seen != s.step) list.scrollToItem(0)
        seen = s.step
    }
    val scrolled by remember { derivedStateOf { list.headerScroll() > 6f } }
    val collapsed by remember { derivedStateOf { list.headerScroll() > 60f } }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.underGlass().fillMaxSize(), contentPadding = pageEndPadding()) {
            item(key = "title") { PageTitle(title, Modifier.padding(top = statusTop() + 60.dp, bottom = 6.dp)) }
            when (s.step) {
                ImportStep.None -> item(key = "start") { Start(ui, importer, s.problem) { pick(ui, open, arrayOf("*/*")) } }
                ImportStep.Reading -> item(key = "reading") {
                    Column {
                        // Its playlists to pick from, as they will stand here.
                        Skeleton {
                            TitleBone(Modifier.padding(top = 6.dp, bottom = 4.dp))
                            repeat(4) { i -> LineBones(i, Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) }
                        }
                        Words(stringResource(R.string.import_reading))
                        Buttons { SheetButton(stringResource(R.string.cancel), filled = false, enabled = true) { importer.drop() } }
                    }
                }
                ImportStep.Choosing -> choosing(ui, importer, s, signedIn)
                ImportStep.Searching, ImportStep.Checking, ImportStep.Saving -> item(key = "work") { Work(ui, importer, s) }
                ImportStep.Review -> review(ui, importer, s)
                ImportStep.Done -> done(ui, importer, s)
            }
        }
        GlassHeader(title, scrolled, collapsed, onBack = { ui.nav.pop() }, onMore = null)
    }
}

// ------------------------------------------------------------------ the steps

/** Where the playlists come from; and why the last try did not work. */
@Composable
private fun Start(ui: Ui, importer: Importer, problem: ImportProblem?, openFile: () -> Unit) {
    Column {
        if (problem != null) Words(stringResource(problemText(problem)), strong = true)
        Group(stringResource(R.string.playlists)) {
            NavRow(Icons.Drive, stringResource(R.string.import_from_file), stringResource(R.string.import_from_file_detail), onClick = openFile)
            Divider()
            NavRow(Icons.Link, stringResource(R.string.import_from_spotify), stringResource(R.string.import_from_spotify_detail)) {
                ui.askName(NameAsk(ui.string(R.string.import_link_title), "", ui.string(R.string.import_link_read), R.string.import_link_hint) { link ->
                    if (SpotifyPlaylist.isLink(link)) importer.readLink(link) else ui.toast(ui.string(R.string.import_error_not_a_link))
                })
            }
        }
        Note(stringResource(R.string.import_files_note))
    }
}

private fun LazyListScope.choosing(ui: Ui, importer: Importer, s: ImportState, signedIn: Boolean) {
    item(key = "lists") { SectionTitle(stringResource(R.string.import_choose), Modifier.padding(top = 6.dp, bottom = 4.dp), size = 18.sp) }
    items(s.lists.size, key = { "l$it" }) { i ->
        val l = s.lists[i]
        val count = pluralString(R.plurals.songs_count, l.songs, l.songs)
        ListRow(l.name, if (l.whole) stringResource(R.string.import_whole, count) else count, l.chosen) { importer.tick(i) }
    }
    item(key = "to") {
        Column(Modifier.padding(top = 14.dp)) {
            if (signedIn) {
                Group(stringResource(R.string.import_to)) {
                    Radio(stringResource(R.string.import_to_account), stringResource(R.string.import_to_account_detail), s.to == ImportTo.Account, enabled = true) { importer.put(ImportTo.Account) }
                    Divider()
                    Radio(stringResource(R.string.this_phone), stringResource(R.string.import_to_phone_detail), s.to == ImportTo.Phone, enabled = true) { importer.put(ImportTo.Phone) }
                }
            } else {
                Words(stringResource(R.string.import_signed_out))
            }
            Unread(s)
            if (s.songs > 0) Words(stringResource(R.string.import_time, pluralString(R.plurals.songs_count, s.songs, s.songs), minutes(s.songs)))
            Buttons {
                SheetButton(stringResource(R.string.cancel), filled = false, enabled = true) { importer.drop() }
                SheetButton(stringResource(R.string.import_find), filled = true, enabled = s.songs > 0) { importer.start() }
            }
        }
    }
}

/** A playlist to import or not: the whole row ticks it. */
@Composable
private fun ListRow(name: String, detail: String, on: Boolean, onChange: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Checkbox) { onChange() }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Ytm.dim, fontSize = 12.5.sp)
        }
        Spacer(Modifier.width(12.dp))
        PickMark(on)
    }
}

/** Songs that are in the source and not here, said plainly. */
@Composable
private fun Unread(s: ImportState) {
    if (s.unread == SpotifyPlaylist.UNKNOWN) Words(stringResource(R.string.import_unread), strong = true)
    if (s.unread > 0) Words(stringResource(R.string.import_unread_some, pluralString(R.plurals.songs_count, s.unread, s.unread)), strong = true)
    if (s.skipped > 0) Words(pluralString(R.plurals.import_skipped, s.skipped, number(s.skipped)))
}

/** At work, or stopped in the middle of it. */
@Composable
private fun Work(ui: Ui, importer: Importer, s: ImportState) {
    val problem = s.problem
    Column {
        val what = when (s.step) {
            ImportStep.Checking -> R.string.import_checking
            ImportStep.Saving -> R.string.import_saving
            else -> R.string.import_searching
        }
        Progress(stringResource(what), s.done, s.total)
        if (!s.running) Words(stringResource(if (problem != null) problemText(problem) else R.string.import_stopped), strong = problem != null)
        Buttons {
            SheetButton(stringResource(R.string.import_drop), filled = false, enabled = true) { askToDrop(ui, importer) }
            if (s.running) {
                SheetButton(stringResource(R.string.import_stop), filled = false, enabled = true) { importer.pause() }
            } else {
                SheetButton(stringResource(R.string.import_go_on), filled = true, enabled = true) { importer.goOn() }
            }
        }
    }
}

private fun LazyListScope.review(ui: Ui, importer: Importer, s: ImportState) {
    item(key = "check") {
        Column {
            SectionTitle(pluralString(R.plurals.import_to_check, s.doubtful.size, number(s.doubtful.size)), Modifier.padding(top = 6.dp, bottom = 4.dp), size = 18.sp)
            Words(stringResource(R.string.import_check_detail))
            if (s.doubtful.any { it.answer.decision == null && it.answer.match != null }) {
                Buttons { SheetButton(stringResource(R.string.import_use_all), filled = false, enabled = true) { importer.useLikeliest() } }
            }
        }
    }
    items(s.doubtful.size, key = { "d${s.doubtful[it].place}" }) { i ->
        val d = s.doubtful[i]
        DoubtRow(d) { ui.openSheet { DoubtSheet(ui, importer, d) } }
    }
    songs(s.missing)
    item(key = "save") {
        Column(Modifier.padding(top = 14.dp)) {
            Buttons {
                SheetButton(stringResource(R.string.import_drop), filled = false, enabled = true) { askToDrop(ui, importer) }
                SheetButton(pluralString(R.plurals.import_save_songs, s.found, number(s.found)), filled = true, enabled = s.found > 0) { importer.save() }
            }
        }
    }
}

private fun LazyListScope.done(ui: Ui, importer: Importer, s: ImportState) {
    item(key = "done") {
        Column {
            SectionTitle(stringResource(R.string.import_done), Modifier.padding(top = 6.dp, bottom = 10.dp), size = 18.sp)
            Unread(s)
        }
    }
    val lists = s.lists.filter { it.chosen }
    items(lists.size, key = { "m$it" }) { i -> Made(ui, lists[i]) }
    songs(s.doubtful.filter { it.answer.track == null }.map { it.song } + s.missing)
    item(key = "again") {
        Column(Modifier.padding(top = 14.dp)) {
            Buttons {
                SheetButton(stringResource(R.string.import_another), filled = false, enabled = true) { importer.drop() }
                SheetButton(stringResource(R.string.done), filled = true, enabled = true) {
                    ui.nav.pop()
                    importer.drop()
                }
            }
        }
    }
}

/** One list and the playlist it became; a very long one became several. */
@Composable
private fun Made(ui: Ui, l: ListInfo) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).fillMaxWidth().clip(Ytm.corners.panel(24)).background(Ytm.surface)) {
        val count = pluralString(R.plurals.import_found_of, l.songs, number(l.found), number(l.songs))
        if (l.made.isEmpty()) {
            Column(Modifier.padding(14.dp)) {
                Text(l.name, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold))
                Text(stringResource(R.string.import_none_found), color = Ytm.dim, fontSize = 12.5.sp)
            }
        }
        l.made.forEachIndexed { n, id ->
            if (n > 0) Divider()
            val name = if (l.made.size > 1) "${l.name} (${n + 1})" else l.name
            NavRow(Icons.ListMusic, name, count) { ui.go(if (id.startsWith("local-")) Route.LocalPlaylist(id) else Route.Playlist(id, name)) }
        }
    }
}

/** Songs that are not in the playlists: to look for by hand. */
private fun LazyListScope.songs(left: List<WantedSong>) {
    if (left.isEmpty()) return
    item(key = "left") { SectionTitle("${stringResource(R.string.import_not_in)} · ${number(left.size)}", Modifier.padding(top = 18.dp, bottom = 4.dp), size = 18.sp) }
    items(left.size, key = { "n$it" }) { i ->
        Text(
            listOf(left[i].title, left[i].artistLine).filter { it.isNotEmpty() }.joinToString(" · "), color = Ytm.dim, fontSize = 13.5.sp, lineHeight = 1.35.em,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
        )
    }
}

private fun askToDrop(ui: Ui, importer: Importer) =
    ui.ask(ConfirmAsk(ui.string(R.string.import_drop_title), ui.string(R.string.import_drop_body), ui.string(R.string.import_drop)) { importer.drop() })

/** About how long looking for [songs] takes: a search or so each, a little apart. */
private fun minutes(songs: Int): Int = ((songs + 119) / 120).coerceAtLeast(1)

// ------------------------------------------------------------------ the parts

@Composable
private fun Words(text: String, strong: Boolean = false) {
    Text(
        text, color = if (strong) Ytm.text else Ytm.dim, fontSize = 13.5.sp, lineHeight = 1.4.em, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
    )
}

/** Buttons at the end of a row; with large text, on more than one. */
@Composable
private fun Buttons(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) { content() }
}

@Composable
private fun Progress(what: String, done: Int, total: Int) {
    val part = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp).semantics(mergeDescendants = true) { progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f) }) {
        Text(what, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold))
        Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(6.dp).clip(Ytm.corners.button(3)).background(Ytm.surface2)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(Ytm.accent))
        }
        Text(stringResource(R.string.import_done_of, number(done), number(total)), color = Ytm.dim, fontSize = 12.5.sp)
    }
}
