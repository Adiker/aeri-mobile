package io.github.grapedjuice.ytmrs.ui

import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import io.github.grapedjuice.ytmrs.BuildConfig
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.DownloadFormat
import io.github.grapedjuice.ytmrs.SignInActivity
import io.github.grapedjuice.ytmrs.player.Normalization
import io.github.grapedjuice.ytmrs.player.Quality
import io.github.grapedjuice.ytmrs.player.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A row of the Settings list: it opens [page]; [words] are what a search finds it by. */
private class SetRow(val icon: ImageVector, val title: Int, val detail: String, val page: SettingsPage?, val words: String)

private class SetGroup(val title: Int, val rows: List<SetRow>)

/** Settings and its pages, each a list under a header with Back. */
@Composable
fun SettingsScreen(page: SettingsPage, model: AppModel) {
    val ui = LocalUi.current
    val list = rememberLazyListState()
    val scrolled by remember { derivedStateOf { list.headerScroll() > 6f } }
    val collapsed by remember { derivedStateOf { list.headerScroll() > 60f } }
    val title = stringResource(pageTitle(page))
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = pageEndPadding()) {
            item(key = "title") {
                Box(Modifier.padding(top = statusTop() + 60.dp)) { PageTitle(title) }
            }
            when (page) {
                SettingsPage.Root -> rootItems(model)
                SettingsPage.Account -> item(key = "account") { AccountPage(model) }
                SettingsPage.Playback -> item(key = "playback") { PlaybackPage(model) }
                SettingsPage.Content -> item(key = "content") { ContentPage(model) }
                SettingsPage.Lyrics -> item(key = "lyrics") { LyricsPage(model) }
                SettingsPage.Motion -> item(key = "motion") { MotionPage(model) }
                SettingsPage.Storage -> item(key = "storage") { StoragePage(model) }
                SettingsPage.About -> item(key = "about") { AboutPage(model) }
                SettingsPage.Equalizer -> item(key = "equalizer") { EqualizerPage(model) }
                SettingsPage.Connections -> item(key = "connections") { ConnectionsPage(model) }
            }
        }
        GlassHeader(title, scrolled, collapsed, onBack = { ui.nav.pop() }, onMore = null)
    }
}

private fun pageTitle(p: SettingsPage): Int = when (p) {
    SettingsPage.Root -> R.string.settings
    SettingsPage.Account -> R.string.set_account
    SettingsPage.Playback -> R.string.set_playback
    SettingsPage.Content -> R.string.set_content
    SettingsPage.Lyrics -> R.string.set_lyrics
    SettingsPage.Motion -> R.string.set_motion
    SettingsPage.Storage -> R.string.set_storage
    SettingsPage.About -> R.string.set_about
    SettingsPage.Equalizer -> R.string.equalizer
    SettingsPage.Connections -> R.string.set_connections
}

private fun LazyListScope.rootItems(model: AppModel) {
    item(key = "root") {
        val ui = LocalUi.current
        val find = rememberTextFieldState()
        val q = find.text.toString().trim().lowercase()
        val jam by ui.player.jam.state.collectAsState()
        val update by model.services.updates.state.collectAsState()
        val aboutDetail = (update as? UpdateState.Available)?.let { ui.string(R.string.update_available, it.update.version) }
            ?: ui.string(R.string.set_about_detail, BuildConfig.VERSION_NAME)
        val jamDetail = if (jam.active) ui.string(R.string.jam_listening_count, jam.members.size) else ui.string(R.string.set_jam_detail)
        val groups = listOf(
            SetGroup(
                R.string.grp_listening,
                listOf(
                    SetRow(Icons.CirclePlay, R.string.set_playback, ui.string(R.string.set_playback_detail), SettingsPage.Playback, "audio quality high premium 256 data saver mobile data normalization volume skip silence fade pause autoplay queue pick up other devices resume open equalizer bands bass mids treble frequency preset clipping speed pitch transpose semitones shuffle unplayed album smart"),
                    SetRow(Icons.Users, R.string.nav_listen_together, jamDetail, null, "jam listen together friends room code host guest"),
                    SetRow(Icons.Mic, R.string.set_lyrics, ui.string(R.string.set_lyrics_detail), SettingsPage.Lyrics, "karaoke romanization translation translate language timing offset word sync"),
                ),
            ),
            SetGroup(
                R.string.grp_content,
                listOf(
                    SetRow(Icons.Languages, R.string.set_content, ui.string(R.string.set_content_detail), SettingsPage.Content, "explicit restricted language country region share links youtube copy"),
                ),
            ),
            SetGroup(
                R.string.grp_look,
                listOf(
                    SetRow(Icons.Zap, R.string.set_motion, ui.string(R.string.set_motion_detail), SettingsPage.Motion, "animation speed reduce motion effects battery"),
                ),
            ),
            SetGroup(
                R.string.grp_app,
                listOf(
                    SetRow(Icons.Link, R.string.set_connections, ui.string(R.string.set_connections_detail), SettingsPage.Connections, "last.fm lastfm listenbrainz scrobble scrobbling token server connect"),
                    SetRow(Icons.Drive, R.string.set_storage, ui.string(R.string.set_storage_detail), SettingsPage.Storage, "cache images lyrics clear downloads offline wifi aac opus download quality liked songs"),
                    SetRow(Icons.Info, R.string.set_about, aboutDetail, SettingsPage.About, "version license source github update updates check automatic download"),
                ),
            ),
        )
        Column {
            SearchBox(find, R.string.search_settings)
            if (q.isEmpty()) AccountCard(model) { ui.go(Route.Settings(SettingsPage.Account)) }
            var any = false
            for (g in groups) {
                val rows = g.rows.filter { r ->
                    q.isEmpty() || listOf(ui.string(r.title), r.detail, r.words).any { it.lowercase().contains(q) }
                }
                if (rows.isEmpty()) continue
                any = true
                Group(stringResource(g.title)) {
                    rows.forEachIndexed { i, r ->
                        if (i > 0) Divider()
                        NavRow(r.icon, stringResource(r.title), r.detail) { if (r.page != null) ui.go(Route.Settings(r.page)) else ui.openJam() }
                    }
                }
            }
            if (q.isNotEmpty() && "account sign in out google channel".contains(q)) {
                any = true
                Group(stringResource(R.string.grp_accounts)) {
                    NavRow(Icons.User, stringResource(R.string.set_account), stringResource(R.string.set_account_detail)) { ui.go(Route.Settings(SettingsPage.Account)) }
                }
            }
            if (!any) {
                Text(stringResource(R.string.no_settings_match), color = Ytm.dim, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(30.dp))
            }
        }
    }
}

/** The account card at the top of Settings: avatar, name, and how it is signed in. */
@Composable
private fun AccountCard(model: AppModel, onClick: () -> Unit) {
    val state by model.account.state.collectAsState()
    val s = state as? AccountState.SignedIn
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 20.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(Ytm.accentSoft, Ytm.surface))).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(model, 44.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            val name = when {
                s != null -> s.info?.name ?: stringResource(R.string.signed_in)
                else -> stringResource(R.string.not_signed_in)
            }
            Text(name, color = Ytm.text, style = tight(16.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (s != null) s.info?.handle ?: stringResource(R.string.signed_in) else stringResource(R.string.sign_in_pitch),
                color = Ytm.dim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.ChevronRight, contentDescription = null, tint = Ytm.faint, modifier = Modifier.size(20.dp))
    }
}

/** The account's photo, or its initial (a person signed out) on the accent's gradient. */
@Composable
fun Avatar(model: AppModel, size: Dp) {
    val state by model.account.state.collectAsState()
    val s = state as? AccountState.SignedIn
    val photo = s?.info?.photo
    val accent = Ytm.accent
    val acc2 = remember(accent) { shiftHue(accent, 40f) }
    Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(accent, acc2))), contentAlignment = Alignment.Center) {
        val initial = s?.info?.name?.trim()?.firstOrNull()?.uppercase()
        if (initial != null) {
            Text(initial, color = Ytm.onAccent, style = tight((size.value * 0.39f).sp, FontWeight.ExtraBold))
        } else {
            Icon(Icons.User, contentDescription = null, tint = Ytm.onAccent, modifier = Modifier.size(size * 0.5f))
        }
        if (photo != null) RetryImage { failed -> AsyncImage(photo, contentDescription = null, contentScale = ContentScale.Crop, onError = { failed() }, modifier = Modifier.size(size).clip(CircleShape)) }
    }
}

/** Home's avatar button: 36, opens Settings. */
@Composable
fun AvatarButton(model: AppModel, onClick: () -> Unit) {
    val label = stringResource(R.string.settings)
    // Drawn 44, tapped in 48 ([minTouchTarget]); the press shows on the drawn circle only.
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(44.dp).minTouchTarget()
            .clickable(interactionSource = press, indication = null, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).indication(press, LocalIndication.current), contentAlignment = Alignment.Center) {
            Avatar(model, 36.dp)
        }
    }
}

/** [c] with its hue turned by [degrees] (the avatar's second gradient color). */
private fun shiftHue(c: Color, degrees: Float): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(android.graphics.Color.argb((c.alpha * 255).toInt(), (c.red * 255).toInt(), (c.green * 255).toInt(), (c.blue * 255).toInt()), hsl)
    hsl[0] = (hsl[0] + degrees) % 360f
    return Color(ColorUtils.HSLToColor(hsl))
}

// ---------------------------------------------------------------------------- pages

@Composable
private fun AccountPage(model: AppModel) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val state by model.account.state.collectAsState()
    val busy by model.account.busy.collectAsState()
    when (val s = state) {
        AccountState.Loading -> Loading()
        AccountState.SignedOut -> Column {
            Group(stringResource(R.string.grp_google)) {
                Opt(stringResource(R.string.sign_in), stringResource(R.string.sign_in_explain)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SheetButton(stringResource(R.string.sign_in_with_google), filled = true, enabled = !busy) {
                            context.startActivity(Intent(context, SignInActivity::class.java))
                        }
                    }
                }
            }
            Note(stringResource(R.string.sign_in_privacy))
        }
        is AccountState.SignedIn -> Column {
            AccountCard(model) {}
            if (s.channels.size > 1) {
                Group(stringResource(R.string.grp_channels)) {
                    s.channels.forEachIndexed { i, ch ->
                        if (i > 0) Divider()
                        val on = ch.pageId == s.pageId
                        Radio(ch.name, ch.handle, on, enabled = !busy) { model.account.switchChannel(ch.pageId) }
                    }
                }
            }
            Group(stringResource(R.string.grp_google)) {
                NavRow(Icons.LogOut, stringResource(R.string.sign_out), stringResource(R.string.sign_out_detail), chevron = false) {
                    model.account.signOut()
                    ui.toast(ui.string(R.string.toast_signed_out))
                }
            }
            Note(stringResource(R.string.premium_note))
        }
    }
}

/** The quality choices, best first. */
private val QUALITY_ORDER = listOf(Quality.High, Quality.Standard, Quality.Saver)

@Composable
private fun qualityLabel(q: Quality): String = stringResource(
    when (q) {
        Quality.High -> R.string.quality_high
        Quality.Standard -> R.string.quality_standard
        Quality.Saver -> R.string.quality_saver
    },
)

@Composable
private fun PlaybackPage(model: AppModel) {
    val prefs = model.services.playbackPrefs
    val ui = LocalUi.current
    val quality by prefs.quality.collectAsState()
    val norm by prefs.normalization.collectAsState()
    val silence by prefs.skipSilence.collectAsState()
    val autoplay by ui.player.autoplay.collectAsState()
    val mobile by prefs.mobileQuality.collectAsState()
    val fade by prefs.fadeWhenPausing.collectAsState()
    val pickUp by prefs.pickUpQueue.collectAsState()
    val resume by prefs.resumeOnOpen.collectAsState()
    val skipOnDislike by prefs.skipOnDislike.collectAsState()
    val eqOn by prefs.eqOn.collectAsState()
    val eqGains by prefs.eqGains.collectAsState()
    val unplayed by prefs.shuffleUnplayedAlbums.collectAsState()
    val smart by prefs.smartShuffle.collectAsState()
    val labels = QUALITY_ORDER.map { it to qualityLabel(it) }.toMap()
    Column {
        Group(stringResource(R.string.grp_sound)) {
            Opt(stringResource(R.string.audio_quality), stringResource(R.string.audio_quality_detail)) {
                Segmented(QUALITY_ORDER.map { qualityLabel(it) }, QUALITY_ORDER.indexOf(quality)) { prefs.setQuality(QUALITY_ORDER[it]) }
            }
            Divider()
            NavRow(Icons.Sliders, stringResource(R.string.audio_quality_mobile), mobile?.let { qualityLabel(it) } ?: stringResource(R.string.quality_same_as_wifi)) {
                val options = listOf<Quality?>(null) + QUALITY_ORDER
                ui.openChoice(
                    ChoiceMenu(
                        ui.string(R.string.audio_quality_mobile),
                        options.map { q -> Choice(q?.let { labels.getValue(it) } ?: ui.string(R.string.quality_same_as_wifi), null, q == mobile) },
                    ) { prefs.setMobileQuality(options[it]) },
                )
            }
            Divider()
            Opt(stringResource(R.string.normalization), stringResource(R.string.normalization_detail)) {
                Segmented(listOf(stringResource(R.string.off), stringResource(R.string.norm_normal), stringResource(R.string.norm_quiet)), norm.ordinal) { prefs.setNormalization(Normalization.entries[it]) }
            }
            Divider()
            Toggle(stringResource(R.string.skip_silence), stringResource(R.string.skip_silence_detail), silence) { prefs.setSkipSilence(it) }
            Divider()
            Toggle(stringResource(R.string.fade_when_pausing), stringResource(R.string.fade_when_pausing_detail), fade) { prefs.setFadeWhenPausing(it) }
            Divider()
            NavRow(Icons.Sliders, stringResource(R.string.equalizer), if (eqOn) eqPresetName(eqGains) else stringResource(R.string.off)) {
                ui.go(Route.Settings(SettingsPage.Equalizer))
            }
        }
        SpeedGroup(model)
        Group(stringResource(R.string.grp_queue)) {
            Toggle(stringResource(R.string.autoplay), stringResource(R.string.autoplay_note), autoplay) { ui.player.setAutoplay(it) }
            Divider()
            Toggle(stringResource(R.string.pick_up_queue), stringResource(R.string.pick_up_queue_detail), pickUp) { prefs.setPickUpQueue(it) }
            Divider()
            Toggle(stringResource(R.string.resume_on_open), stringResource(R.string.resume_on_open_detail), resume) { prefs.setResumeOnOpen(it) }
            Divider()
            Toggle(stringResource(R.string.skip_on_dislike), stringResource(R.string.skip_on_dislike_detail), skipOnDislike) { prefs.setSkipOnDislike(it) }
            Divider()
            Toggle(stringResource(R.string.shuffle_unplayed_albums), stringResource(R.string.shuffle_unplayed_albums_detail), unplayed) { prefs.setShuffleUnplayedAlbums(it) }
            Divider()
            Toggle(stringResource(R.string.smart_shuffle), stringResource(R.string.smart_shuffle_detail), smart) { prefs.setSmartShuffle(it) }
        }
    }
}

@Composable
private fun ContentPage(model: AppModel) {
    val ui = LocalUi.current
    val content = model.contentPrefs
    val prefs = model.services.playbackPrefs
    val hide by prefs.hideExplicit.collectAsState()
    val restricted by content.restricted.collectAsState()
    val language by content.language.collectAsState()
    val country by content.country.collectAsState()
    val sys = remember { content.system() }
    val phone = stringResource(R.string.phone_default)
    Column {
        Group(stringResource(R.string.grp_filters)) {
            Toggle(stringResource(R.string.hide_explicit), stringResource(R.string.hide_explicit_detail), hide) { prefs.setHideExplicit(it) }
            Divider()
            Toggle(stringResource(R.string.restricted_mode), stringResource(R.string.restricted_mode_detail), restricted) { content.setRestricted(it) }
        }
        Group(stringResource(R.string.grp_region)) {
            NavRow(Icons.Languages, stringResource(R.string.content_language), if (language.isEmpty()) "$phone · ${languageName(sys.hl)}" else languageName(language)) {
                val codes = listOf("") + ContentPrefs.LANGUAGES
                ui.openChoice(
                    ChoiceMenu(ui.string(R.string.content_language), codes.map { c -> Choice(if (c.isEmpty()) phone else languageName(c), if (c.isEmpty()) languageName(sys.hl) else null, c == language) }) { content.setLanguage(codes[it]) },
                )
            }
            Divider()
            NavRow(Icons.Languages, stringResource(R.string.content_country), if (country.isEmpty()) "$phone · ${countryName(sys.gl)}" else countryName(country)) {
                val codes = listOf("") + ContentPrefs.COUNTRIES.sortedBy { countryName(it) }
                ui.openChoice(
                    ChoiceMenu(ui.string(R.string.content_country), codes.map { c -> Choice(if (c.isEmpty()) phone else countryName(c), if (c.isEmpty()) countryName(sys.gl) else null, c == country) }) { content.setCountry(codes[it]) },
                )
            }
        }
        Note(stringResource(R.string.region_note))
        Group(stringResource(R.string.grp_sharing)) {
            val ytLinks by prefs.youtubeLinks.collectAsState()
            Toggle(stringResource(R.string.youtube_links), stringResource(R.string.youtube_links_detail), ytLinks) { prefs.setYoutubeLinks(it) }
        }
    }
}

/** A YouTube Music language code's name, in that language ("Deutsch", "日本語"). */
private fun languageName(code: String): String {
    val tag = when (code) {
        "iw" -> "he"
        "es-419" -> "es-MX"
        else -> code
    }
    val l = java.util.Locale.forLanguageTag(tag)
    return l.getDisplayName(l).replaceFirstChar { it.titlecase(l) }.ifEmpty { code }
}

private fun countryName(code: String): String = java.util.Locale.Builder().setRegion(code).build().displayCountry.ifEmpty { code }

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
    }
}

/** Animation speed, as the duration scale: 1×, 2× (half as long), 4×, Off. */
private val SPEEDS = listOf(1f, 0.5f, 0.25f, 0f)

@Composable
private fun MotionPage(model: AppModel) {
    val prefs = model.motionPrefs
    val s by prefs.settings.collectAsState()
    val motion = LocalMotion.current
    Column {
        Group(stringResource(R.string.grp_motion)) {
            Opt(stringResource(R.string.animation_speed), stringResource(R.string.animation_speed_detail)) {
                val sel = SPEEDS.indexOfFirst { it == s.scale }.coerceAtLeast(0)
                Segmented(listOf(1, 2, 4).map { stringResource(R.string.speed_times, it) } + stringResource(R.string.off), sel) { prefs.setScale(SPEEDS[it]) }
            }
            Divider()
            Toggle(stringResource(R.string.reduce_motion), stringResource(R.string.reduce_motion_detail), s.reduce) { prefs.setReduceMotion(it) }
            Divider()
            Opt(stringResource(R.string.effects), stringResource(R.string.effects_detail)) {
                Segmented(listOf(stringResource(R.string.effects_auto), stringResource(R.string.effects_full), stringResource(R.string.effects_lite)), s.effects.ordinal) { prefs.setEffects(Effects.entries[it]) }
                if (s.effects == Effects.Auto) {
                    Text(
                        stringResource(if (motion.lite) R.string.effects_auto_lite else R.string.effects_auto_full),
                        color = Ytm.dim, fontSize = 12.5.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StoragePage(model: AppModel) {
    val ui = LocalUi.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var images by remember { mutableStateOf<Long?>(null) }
    var lyrics by remember { mutableStateOf<Long?>(null) }
    var downloads by remember { mutableStateOf<Long?>(null) }
    var round by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val entries by ui.offline.index.entries.collectAsState()
    val prefs = model.services.playbackPrefs
    val wifiOnly by prefs.wifiOnly.collectAsState()
    val format by prefs.downloadFormat.collectAsState()
    val dlQuality by prefs.downloadQuality.collectAsState()
    val dlLiked by prefs.downloadLiked.collectAsState()
    LaunchedEffect(round) {
        images = withContext(Dispatchers.IO) { SingletonImageLoader.get(context).diskCache?.size ?: 0L }
        lyrics = model.lyrics.cacheBytes()
    }
    // Again once removed files are gone from the disk (that lands after the list changes).
    val removed by ui.offline.removed.collectAsState()
    LaunchedEffect(round, entries, removed) { downloads = withContext(Dispatchers.IO) { ui.offline.bytes() } }
    fun size(b: Long?) = b?.let { Formatter.formatShortFileSize(context, it) } ?: "…"
    Column {
        Group(stringResource(R.string.grp_downloads)) {
            val n = entries.size
            Opt(stringResource(R.string.downloads_storage), stringResource(R.string.downloads_storage_detail, listOf(pluralString(R.plurals.songs_count, n, n), size(downloads)).joinToString(" · "))) {
                SheetButton(stringResource(R.string.remove_all_downloads), filled = false, enabled = n > 0 || (downloads ?: 0L) > 0L) {
                    ui.ask(
                        ConfirmAsk(ui.string(R.string.remove_all_downloads_title), ui.string(R.string.remove_all_downloads_body), ui.string(R.string.remove_all_downloads)) {
                            ui.offline.removeAll()
                            round++
                            ui.toast(ui.string(R.string.toast_downloads_removed))
                        },
                    )
                }
            }
            Divider()
            Toggle(stringResource(R.string.download_wifi_only), stringResource(R.string.download_wifi_only_detail), wifiOnly) { prefs.setWifiOnly(it) }
            Divider()
            Opt(stringResource(R.string.download_format), stringResource(R.string.download_format_detail)) {
                Segmented(listOf(stringResource(R.string.format_aac), stringResource(R.string.format_opus)), format.ordinal) { prefs.setDownloadFormat(DownloadFormat.entries[it]) }
            }
            Divider()
            Opt(stringResource(R.string.download_quality), stringResource(R.string.download_quality_detail)) {
                Segmented(QUALITY_ORDER.map { qualityLabel(it) }, QUALITY_ORDER.indexOf(dlQuality)) { prefs.setDownloadQuality(QUALITY_ORDER[it]) }
            }
            Divider()
            Toggle(stringResource(R.string.download_liked), stringResource(R.string.download_liked_detail), dlLiked) {
                prefs.setDownloadLiked(it)
                if (it) ui.toast(ui.string(R.string.toast_kept_downloaded))
            }
        }
        Note(stringResource(R.string.downloads_note))
        Group(stringResource(R.string.grp_cache)) {
            Opt(stringResource(R.string.image_cache), stringResource(R.string.image_cache_detail, size(images))) {
                SheetButton(stringResource(R.string.clear), filled = false, enabled = (images ?: 0L) > 0L) {
                    scope.launch {
                        val loader = SingletonImageLoader.get(context)
                        loader.memoryCache?.clear()
                        withContext(Dispatchers.IO) { loader.diskCache?.clear() }
                        round++
                        ui.toast(ui.string(R.string.toast_cache_cleared))
                    }
                }
            }
            Divider()
            Opt(stringResource(R.string.lyrics_cache), stringResource(R.string.lyrics_cache_detail, size(lyrics))) {
                SheetButton(stringResource(R.string.clear), filled = false, enabled = (lyrics ?: 0L) > 0L) {
                    scope.launch {
                        model.lyrics.clearCache()
                        round++
                        ui.toast(ui.string(R.string.toast_cache_cleared))
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutPage(model: AppModel) {
    val context = LocalContext.current
    Column {
        Group(stringResource(R.string.app_name)) {
            NavRow(Icons.Info, stringResource(R.string.version), BuildConfig.VERSION_NAME, chevron = false) {}
            Divider()
            NavRow(Icons.Shield, stringResource(R.string.license), stringResource(R.string.license_name), chevron = false) {}
            Divider()
            NavRow(Icons.Code, stringResource(R.string.source_code), REPO.removePrefix("https://"), trailing = Icons.External) {
                openInBrowser(context, REPO)
            }
        }
        Note(stringResource(R.string.about_note))
        UpdatesGroup(model)
    }
}

private const val REPO = "https://github.com/grapedjuice/ytm-rs"

// ---------------------------------------------------------------------------- parts

/** The search field at the top of Settings: 46 high, round. */
@Composable
private fun SearchBox(state: androidx.compose.foundation.text.input.TextFieldState, hint: Int) {
    Row(
        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp))
            .background(Ytm.surface).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Search, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        val placeholder = stringResource(hint)
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty()) Text(stringResource(hint), color = Ytm.dim, fontSize = 15.sp, maxLines = 1)
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(color = Ytm.text, fontSize = 15.sp),
                cursorBrush = SolidColor(Ytm.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // The placeholder is drawn, not part of the field: TalkBack hears it this way.
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder },
            )
        }
        if (state.text.isNotEmpty()) IconButton(Icons.Close, stringResource(R.string.clear_search), { state.clearText() }, size = 38.dp, iconSize = 18.dp)
    }
}

/** A group: its heading (12, extra bold, accent, spaced capitals) over a rounded box. */
@Composable
internal fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
        Text(
            title.uppercase(), color = Ytm.accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.08.em,
            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
        )
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ytm.surface), content = content)
    }
}

@Composable
internal fun Divider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Ytm.line))
}

/** A row that opens something: an icon in a soft square, title and detail, a chevron. */
@Composable
internal fun NavRow(icon: ImageVector, title: String, detail: String?, chevron: Boolean = true, trailing: ImageVector? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(14.dp)).background(Ytm.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Ytm.accent, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold))
            if (!detail.isNullOrEmpty()) Text(detail, color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em)
        }
        val end = trailing ?: if (chevron) Icons.ChevronRight else null
        if (end != null) Icon(end, contentDescription = null, tint = Ytm.faint, modifier = Modifier.size(20.dp))
    }
}

/** An option with its words and a control under them (a segmented row, a button). */
@Composable
internal fun Opt(title: String, detail: String?, control: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(14.dp)) {
        Text(title, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold), modifier = Modifier.padding(bottom = 2.dp))
        if (!detail.isNullOrEmpty()) Text(detail, color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.4.em, modifier = Modifier.padding(bottom = 10.dp))
        control()
    }
}

/** An on/off option: its words, and the switch. The whole row toggles it. */
@Composable
internal fun Toggle(title: String, detail: String?, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        // The whole row is the switch, so TalkBack says its name and whether it is on.
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold))
            if (!detail.isNullOrEmpty()) Text(detail, color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em)
        }
        Box(Modifier.clearAndSetSemantics {}) { Switch(on, title) { if (enabled) onChange(it) } }
    }
}

/** A choice of a few: equal buttons on the overlay color, the chosen one in the chip colors. */
@Composable
internal fun Segmented(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ytm.surface2).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { i, l ->
            val on = i == selected
            Box(
                Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Ytm.chipSelBg else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onPick(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(l, color = if (on) Ytm.chipSelFg else Ytm.dim, style = tight(13.sp, FontWeight.SemiBold), maxLines = 1)
            }
        }
    }
}

/** A radio row: a 22 ring, the accent dot inside when chosen. */
@Composable
private fun Radio(title: String, detail: String?, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { selected = on }.padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp).border(2.dp, if (on) Ytm.accent else Ytm.dim, CircleShape), contentAlignment = Alignment.Center) {
            if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(Ytm.accent))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Ytm.text, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, color = Ytm.dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A dim line of explanation under a group. */
@Composable
internal fun Note(text: String) {
    Text(text, color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.4.em, modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 18.dp))
}
