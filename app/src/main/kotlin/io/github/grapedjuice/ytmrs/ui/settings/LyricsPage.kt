package io.github.grapedjuice.ytmrs.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.Choice
import io.github.grapedjuice.ytmrs.ui.ChoiceMenu
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.LyricsOptions
import io.github.grapedjuice.ytmrs.ui.LyricsTiming
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.SmallButton
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.tight

/** Settings › Lyrics. */
internal val lyricsSection = SettingsSection(
    page = SettingsPage.Lyrics,
    group = R.string.grp_listening,
    icon = Icons.Mic,
    title = R.string.set_lyrics,
    detail = { stringResource(R.string.set_lyrics_detail) },
    words = "karaoke romanization translation translate language timing offset word sync sources order better lyrics unison lrclib netease",
) { LyricsPage(it) }

@Composable
private fun LyricsPage(model: AppModel) {
    val ui = LocalUi.current
    val o by model.lyrics.options.collectAsState()
    val set = model.lyrics::setOptions
    Column {
        Group(stringResource(R.string.grp_lyrics_defaults)) {
            Opt(stringResource(R.string.lyrics_text_size), stringResource(R.string.lyrics_text_size_detail)) {
                Segmented(listOf("S", "M", "L", "XL", "XXL").let { it.take(LyricsOptions.SIZES.size) }, o.size) { v -> set { it.copy(size = v) } }
            }
            Divider()
            Toggle(stringResource(R.string.word_sync), stringResource(R.string.word_sync_detail), o.wordSync) { v -> set { it.copy(wordSync = v) } }
            Divider()
            Toggle(stringResource(R.string.lyrics_center), stringResource(R.string.lyrics_center_detail), o.center) { v -> set { it.copy(center = v) } }
            Divider()
            Toggle(stringResource(R.string.romanization), stringResource(R.string.romanization_detail), o.romanization) { v -> set { it.copy(romanization = v) } }
            Divider()
            Toggle(stringResource(R.string.translation), stringResource(R.string.translation_detail), o.translation) { v -> set { it.copy(translation = v) } }
            Divider()
            NavRow(Icons.Languages, stringResource(R.string.translate_into), languageName(o.target)) {
                val codes = LyricsOptions.TRANSLATE_LANGUAGES
                ui.openChoice(
                    ChoiceMenu(ui.string(R.string.translate_into), codes.map { c -> Choice(languageName(c), null, c == o.target) }) { i -> set { it.copy(translationLang = codes[i]) } },
                )
            }
            Divider()
            Opt(stringResource(R.string.global_timing_offset), stringResource(R.string.global_timing_offset_detail)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SmallButton(stringResource(R.string.earlier), "−", enabled = o.globalOffsetMs > -LyricsTiming.MAX_OFFSET_MS) { set { it.copy(globalOffsetMs = LyricsTiming.nudge(it.globalOffsetMs, -1)) } }
                    Text(
                        LyricsTiming.offsetLabel(o.globalOffsetMs), color = Ytm.text, textAlign = TextAlign.Center,
                        style = tight(15.sp, FontWeight.Bold).copy(fontFeatureSettings = "tnum"), modifier = Modifier.widthIn(min = 64.dp).padding(horizontal = 6.dp),
                    )
                    SmallButton(stringResource(R.string.later), "+", enabled = o.globalOffsetMs < LyricsTiming.MAX_OFFSET_MS) { set { it.copy(globalOffsetMs = LyricsTiming.nudge(it.globalOffsetMs, 1)) } }
                }
            }
            Divider()
            Toggle(stringResource(R.string.keep_screen_on), stringResource(R.string.keep_screen_on_detail), o.keepScreenOn) { v -> set { it.copy(keepScreenOn = v) } }
        }
        Note(stringResource(R.string.lyrics_defaults_note))
        Group(stringResource(R.string.grp_lyrics_from)) {
            NavRow(Icons.ListMusic, stringResource(R.string.lyrics_sources), stringResource(R.string.lyrics_sources_detail)) { ui.go(Route.Settings(SettingsPage.LyricsSources)) }
        }
    }
}
