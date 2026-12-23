package io.github.grapedjuice.ytmrs.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.LyricLine
import io.github.grapedjuice.ytmrs.innertube.Lyrics
import io.github.grapedjuice.ytmrs.innertube.LyricsProvider
import io.github.grapedjuice.ytmrs.innertube.LyricsSet
import io.github.grapedjuice.ytmrs.innertube.LyricsSync
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.player.QueueView
import io.github.grapedjuice.ytmrs.player.toTrack
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import io.github.grapedjuice.ytmrs.ui.np.PText
import io.github.grapedjuice.ytmrs.ui.np.PDim
import io.github.grapedjuice.ytmrs.ui.np.CompactSeek

/** The song shown and its lyrics: the set every source gave, the ones picked, and the song's own settings. */
class SongLyrics(
    val track: Track,
    val load: Load<LyricsSet>,
    val lyrics: Lyrics?,
    val prefs: SongLyricsPrefs,
    val options: LyricsOptions,
    val retry: () -> Unit,
) {
    /** How much the lyrics are shifted, in ms: this song's own offset and the global one. */
    val offsetMs: Int get() = prefs.offsetMs + options.globalOffsetMs
}

/** The current song's lyrics, fetched (off the main thread) once Now Playing is up. */
@Composable
fun rememberSongLyrics(ui: Ui, queue: QueueView): SongLyrics? {
    val item = queue.current?.item
    val track = remember(item?.mediaId) { item?.toTrack() } ?: return null
    var attempt by remember { mutableIntStateOf(0) }
    val flow = remember(track.id, attempt) { ui.lyrics.forSong(track) }
    val open = ui.lyricsOpen
    LaunchedEffect(flow, open) {
        ui.lyrics.look(
            track,
            settled = { delay(LyricsTiming.askAfter(open, ui.player.positionMs())) },
            // Without a length the timed lyrics are not found: one that is about to play tells it soon.
            length = {
                val playing = ui.player.state.value.let { it.mediaId == track.id && it.playWhenReady }
                withTimeoutOrNull(if (playing) LENGTH_WAIT_MS else 1L) {
                    ui.player.state.first { it.mediaId == track.id && it.durationMs > 0 }.durationMs.let { (it / 1000).toInt() }
                }
            },
        )
    }
    val load by flow.collectAsState()
    val songs by ui.lyrics.songs.collectAsState()
    val options by ui.lyrics.options.collectAsState()
    val prefs = songs[track.id] ?: SongLyricsPrefs()
    val set = (load as? Load.Ready)?.value
    val picked = remember(set, prefs.source) { set?.let { ui.lyrics.pick(it, track.id) } }
    // With Translation on, each line gets its translation into the chosen language once it arrives.
    val lyrics by produceState(picked, picked, options.translation, options.target) {
        value = picked
        if (picked != null && options.translation) value = ui.lyrics.withTranslation(picked, track.id, options.target)
    }
    return SongLyrics(track, load, lyrics, prefs, options) { attempt++ }
}

/** Where the lyrics are now, in ms: every frame while [run], else once (and on a seek or song change). */
@Composable
private fun lyricsClock(ui: Ui, state: PlayerState, run: Boolean): () -> Long {
    var pos by remember { mutableLongStateOf(ui.player.positionMs()) }
    LaunchedEffect(run, state.mediaId, state.isPlaying, state.jumps) {
        pos = ui.player.positionMs()
        while (run) withFrameMillis { pos = ui.player.positionMs() }
    }
    return { pos }
}

private val ScrollEase = CubicBezierEasing(0.86f, 0f, 0.2f, 1f)
private const val RESUME_MS = 5000L

/** How long a lookup waits for a song's length when its track does not say. */
private const val LENGTH_WAIT_MS = 15_000L

/**
 * The Lyrics screen inside Now Playing: the sung line held at 37% of the view, word by word
 * (a soft lit edge and a glow) or line by line, or the plain text. Tap a line to play from
 * it. Scrolling by hand stops the following for 5 s, or until "Back to current line".
 * It animates only while the song plays and the screen is up.
 */
@Composable
fun LyricsScreen(ui: Ui, state: PlayerState, queue: QueueView, song: SongLyrics?, shown: Boolean) {
    val density = LocalDensity.current
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(16.dp)
    val options = song?.options ?: LyricsOptions()
    val lyrics = song?.lyrics
    val sync = lyrics?.let { LyricsTiming.shownSync(it, options.wordSync) } ?: LyricsSync.None
    val playing = state.isPlaying && shown
    val clock = lyricsClock(ui, state, playing && sync != LyricsSync.None)
    val offset = song?.offsetMs ?: 0

    // Keep the screen on while the lyrics are up, when asked to.
    val view = LocalView.current
    DisposableEffect(shown, options.keepScreenOn) {
        view.keepScreenOn = shown && options.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    Column(Modifier.fillMaxSize()) {
        LyricsTopBar(ui, state, song, sync)
        // Whether the person scrolled away from the sung line; kept per song and source.
        val follow = remember(song?.track?.id, lyrics?.provider) { Follow() }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(0.03f to Color.Transparent, 0.17f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            val viewH = with(density) { maxHeight.toPx() }
            when {
                song == null -> {}
                song.load is Load.Loading -> Loading(Modifier.align(Alignment.Center))
                song.load is Load.Failed && lyrics == null -> Failed(song.load.message, onRetry = song.retry, modifier = Modifier.align(Alignment.Center))
                lyrics == null -> NoLyrics(Modifier.align(Alignment.Center))
                else -> key(song.track.id, lyrics.provider) {
                    LyricsBody(ui, lyrics, sync, options, offset, clock, viewH, ui.over == Sheet.LyricsOptions || ui.sheet == Sheet.LyricsOptions, follow)
                }
            }
        }
        // Outside the faded box, so it stays solid.
        if (lyrics != null && sync != LyricsSync.None) BackToLinePill(follow, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
        }
        LyricsBottomBar(ui, state)
        Spacer(Modifier.height(navInset))
    }
}

@Composable
private fun LyricsTopBar(ui: Ui, state: PlayerState, song: SongLyrics?, sync: LyricsSync) {
    Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LyricsIcon(Icons.ChevronDown, stringResource(R.string.close_lyrics), 40.dp) { ui.closeLyrics() }
        // Room for the cover, which flies here as a 44 thumbnail.
        Spacer(Modifier.width(58.dp))
        Column(Modifier.weight(1f)) {
            Text(state.title.orEmpty(), color = PText, style = tight(14.5.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.artist.orEmpty(), color = PDim, style = tight(12.5.sp, FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (song?.lyrics != null) {
                    Spacer(Modifier.width(6.dp))
                    SyncBadge(sync)
                }
            }
        }
        LyricsIcon(Icons.Sliders, stringResource(R.string.lyrics_options), 44.dp, enabled = song != null) { ui.show(Sheet.LyricsOptions) }
    }
}

/** "Word synced", "Line synced" or "Not synced", on a gray tag. */
@Composable
fun SyncBadge(sync: LyricsSync, color: Color = PText) {
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0x3D7F7F7F)).padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sync != LyricsSync.None) {
            Icon(Icons.Check, contentDescription = null, tint = color, modifier = Modifier.size(11.dp))
            Spacer(Modifier.width(3.dp))
        }
        Text(stringResource(sync.label()), color = color, style = tight(10.5.sp, FontWeight.Bold))
    }
}

private fun LyricsSync.label(): Int = when (this) {
    LyricsSync.Word -> R.string.sync_word
    LyricsSync.Line -> R.string.sync_line
    LyricsSync.None -> R.string.sync_none
}

@Composable
private fun LyricsIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, size: androidx.compose.ui.unit.Dp, enabled: Boolean = true, onClick: () -> Unit) {
    // Drawn [size] wide; taps land in a 48 box around it, and the press shows on the drawn circle.
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(size).minTouchTarget()
            .clickable(press, indication = null, enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size).clip(CircleShape).indication(press, LocalIndication.current), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (enabled) PText else PText.copy(alpha = 0.38f), modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun NoLyrics(modifier: Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Mic, contentDescription = null, tint = PDim, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.no_lyrics), color = PText, style = tight(20.sp, FontWeight.ExtraBold), textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.no_lyrics_note), color = PDim, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LyricsBody(
    ui: Ui,
    lyrics: Lyrics,
    sync: LyricsSync,
    options: LyricsOptions,
    offset: Int,
    clock: () -> Long,
    viewH: Float,
    sheetOpen: Boolean,
    follow: Follow,
) {
    val lines = lyrics.lines
    val density = LocalDensity.current
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()
    val scroll = remember { Animatable(0f) }
    val tops = remember(lines) { FloatArray(lines.size) }
    var contentH by remember { mutableFloatStateOf(0f) }
    var manual by follow::manual
    var resume by follow::resume
    val timed = sync != LyricsSync.None
    val pos = { LyricsTiming.position(clock(), offset) }
    val current by remember(lines, timed, offset) { derivedStateOf { if (timed) LyricsTiming.lineAt(lines, pos()) else -1 } }
    val anchor = if (sheetOpen) 0.2f else 0.37f
    val center = options.center

    // Follow the sung line, unless the person is reading elsewhere.
    LaunchedEffect(current, manual, anchor, contentH) {
        if (manual || !timed || current < 0 || contentH == 0f) return@LaunchedEffect
        // A line's top is within the padded column, which starts [TOP_PAD] of the view down.
        val target = (viewH * TOP_PAD + tops[current] - viewH * anchor).coerceIn(-viewH, contentH)
        if (scroll.value == 0f && scroll.targetValue == 0f && current == 0) scroll.snapTo(target) else scroll.animateTo(target, motion.moveTween(800, ScrollEase))
    }

    fun pause() {
        manual = true
        resume?.cancel()
    }

    fun resumeLater() {
        resume?.cancel()
        resume = scope.launch {
            delay(RESUME_MS)
            manual = false
        }
    }

    val drag = rememberDraggableState { d -> scope.launch { scroll.snapTo((scroll.value - d).coerceIn(-viewH * 0.5f, (contentH - viewH * 0.3f).coerceAtLeast(0f))) } }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .draggable(
                drag, Orientation.Vertical,
                onDragStarted = {
                    pause()
                    scroll.stop()
                },
                onDragStopped = { v ->
                    scope.launch {
                        scroll.updateBounds(-viewH * 0.5f, (contentH - viewH * 0.3f).coerceAtLeast(0f))
                        scroll.animateDecay(-v, exponentialDecay())
                        scroll.updateBounds(null, null)
                    }
                    if (timed) resumeLater()
                },
            ),
    ) {
        Column(
            Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)
                .graphicsLayer { translationY = -scroll.value }
                .onSizeChanged { contentH = it.height.toFloat() }
                .padding(horizontal = 24.dp)
                .padding(top = with(density) { (viewH * TOP_PAD).toDp() }, bottom = with(density) { (viewH * 0.6f).toDp() }),
            horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            lines.forEachIndexed { i, line ->
                Box(Modifier.onPlaced { tops[i] = it.positionInParentY() }) {
                    LyricLineView(
                        line, i == current, sync, options, pos,
                        onClick = if (timed && !line.instrumental) ({
                            manual = false
                            resume?.cancel()
                            ui.player.seekTo(LyricsTiming.seekFor(line.startMs, offset))
                        }) else null,
                    )
                }
            }
            Attribution(lyrics)
        }
    }
}

/** Whether the lyrics follow the sung line, or wait while the person reads elsewhere. */
class Follow {
    var manual by mutableStateOf(false)
    var resume: Job? = null

    fun back() {
        manual = false
        resume?.cancel()
    }
}

/** Back to current line: a solid pill with a chevron, shown while the lyrics do not follow. */
@Composable
private fun BackToLinePill(follow: Follow, modifier: Modifier) {
    val motion = LocalMotion.current
    val pill by animateFloatAsState(if (follow.manual) 1f else 0f, motion.fadeTween(200, ColorEase), label = "backPill")
    if (pill <= 0f) return
    // The text is the player's own dark base color, on the white pill.
    val base = Ytm.theme.color { it.npMid }
    val shape = Ytm.corners.button(20)
    Row(
        modifier.graphicsLayer { alpha = pill; translationY = (1f - pill) * 8.dp.toPx() }
            .dropShadow(shape, androidx.compose.ui.graphics.shadow.Shadow(radius = 18.dp, color = Ytm.shadow(0.35f), offset = DpOffset(0.dp, 6.dp)))
            .heightIn(min = 40.dp).clip(shape).background(PText)
            .clickable(role = Role.Button, onClick = follow::back).padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.ChevronDown, contentDescription = null, tint = base, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.back_to_current_line), color = base, style = tight(13.5.sp, FontWeight.Bold))
    }
}

/** The room above the first line, as a share of the view's height. */
private const val TOP_PAD = 0.17f

private fun androidx.compose.ui.layout.LayoutCoordinates.positionInParentY(): Float =
    parentLayoutCoordinates?.localPositionOf(this, Offset.Zero)?.y ?: 0f

/**
 * One line. The sung line is full size and white; the others are at 38% and 95% (from the
 * leading edge). Word by word, the sung line is dim and its words light up as they are sung,
 * with a 16 soft edge and a glow.
 */
@Composable
private fun LyricLineView(line: LyricLine, active: Boolean, sync: LyricsSync, options: LyricsOptions, pos: () -> Long, onClick: (() -> Unit)?) {
    val motion = LocalMotion.current
    val k = options.scale
    val on by animateFloatAsState(if (active || sync == LyricsSync.None) 1f else 0f, motion.moveTween(500, Settle), label = "lineOn")
    val align = if (options.center) TextAlign.Center else TextAlign.Start
    val origin = if (options.center) TransformOrigin(0.5f, 0.5f) else TransformOrigin(0f, 0.5f)
    Column(
        Modifier.padding(bottom = (20 * k).dp)
            .graphicsLayer {
                alpha = 0.38f + 0.62f * on
                val s = 0.95f + 0.05f * on
                scaleX = s
                scaleY = s
                transformOrigin = origin
            }
            .clip(Ytm.corners.thumb(12))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalAlignment = if (options.center) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (line.instrumental || line.text.isBlank()) {
            Text("• • •", color = PText.copy(alpha = 0.3f), fontSize = 22.sp, letterSpacing = 0.3.em, fontWeight = FontWeight.ExtraBold)
            return@Column
        }
        val style = TextStyle(fontFamily = uiFont, fontSize = (30 * k).sp, fontWeight = FontWeight.ExtraBold, lineHeight = 1.24.em, letterSpacing = (-0.015).em, textAlign = align)
        val text = LyricsTiming.lineText(line)
        // A line of background vocals alone has no words of its own to light: it is lit whole.
        if (sync == LyricsSync.Word && active && LyricsTiming.mainWords(line).isNotEmpty()) {
            WordLine(line, text, style, pos)
        } else {
            Text(text, color = PText, style = style)
        }
        if (options.romanization) line.romanization?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = PText.copy(alpha = 0.6f), style = style.copy(fontSize = (30 * k * 0.6f).sp, fontWeight = FontWeight.SemiBold, lineHeight = 1.3.em))
        }
        if (options.translation) translationOf(line, options.target)?.let {
            Text(it, color = PText.copy(alpha = 0.62f), style = style.copy(fontSize = (30 * k * 0.56f).sp, fontWeight = FontWeight.SemiBold, lineHeight = 1.3.em))
        }
    }
}

/** The line's translation in [lang]. */
fun translationOf(line: LyricLine, lang: String?): String? =
    (lang?.let { line.translations[it] } ?: line.translations.values.firstOrNull())?.takeIf { it.isNotBlank() }

/** The sung line, word by word: dim text, and the sung part drawn over it lit, read each frame in the draw. */
@Composable
private fun WordLine(line: LyricLine, text: String, style: TextStyle, pos: () -> Long) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val words = remember(line) { LyricsTiming.mainWords(line) }
    val ranges = remember(line) { LyricsTiming.wordRanges(line) }
    val density = LocalDensity.current
    val edge = with(density) { 8.dp.toPx() }
    val lit = Ytm.lit
    val clear = lit.copy(alpha = 0f)
    val glow = Ytm.litGlow.let { if (it.alpha == 0f) Shadow.None else Shadow(it, Offset.Zero, 14f) }
    Text(
        text, color = PText.copy(alpha = 0.42f), style = style, onTextLayout = { layout = it },
        modifier = Modifier.drawWithContent {
            drawContent()
            val l = layout ?: return@drawWithContent
            val p = pos()
            val w = LyricsTiming.wordAt(words, p)
            if (w < 0) return@drawWithContent
            val r = ranges[w]
            val prog = LyricsTiming.wordProgress(words[w], p)
            // The lit point: a fraction of the way through the sung word.
            val upTo = r.first + (r.last + 1 - r.first) * prog
            for (vl in 0 until l.lineCount) {
                val start = l.getLineStart(vl)
                val end = l.getLineEnd(vl)
                val top = l.getLineTop(vl)
                val bottom = l.getLineBottom(vl)
                if (upTo <= start) break
                clipRect(0f, top, size.width, bottom) {
                    if (upTo >= end) {
                        drawText(l, color = lit, shadow = glow)
                    } else {
                        val c = upTo.toInt().coerceIn(start, (end - 1).coerceAtLeast(start))
                        val x0 = l.getHorizontalPosition(c, true)
                        val x1 = l.getHorizontalPosition((c + 1).coerceAtMost(end), true)
                        val x = x0 + (x1 - x0) * (upTo - c)
                        drawText(
                            l,
                            brush = Brush.horizontalGradient(listOf(lit, clear), startX = x - edge, endX = x + edge, tileMode = TileMode.Clamp),
                            shadow = glow,
                        )
                    }
                }
            }
        },
    )
}

/** Who the lyrics are from and who wrote the song. */
@Composable
private fun Attribution(lyrics: Lyrics) {
    val credit = lyrics.credit
    val from = when (lyrics.provider) {
        LyricsProvider.UnisonRich, LyricsProvider.UnisonWord, LyricsProvider.UnisonSynced, LyricsProvider.UnisonPlain ->
            credit?.submitterName?.let { stringResource(R.string.lyrics_from_unison_by, it) } ?: stringResource(R.string.lyrics_from_unison)
        LyricsProvider.YoutubePlain -> lyrics.source ?: stringResource(R.string.lyrics_from, stringResource(R.string.source_youtube))
        LyricsProvider.OriginalRetimed -> stringResource(R.string.lyrics_from_original, stringResource(R.string.source_lrclib))
        else -> stringResource(R.string.lyrics_from, stringResource(lyrics.provider.family()))
    }
    Column(Modifier.padding(top = 12.dp).widthIn(max = 520.dp)) {
        Text(from, color = PDim, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (lyrics.songwriters.isNotEmpty()) {
            Text(stringResource(R.string.songwriters, lyrics.songwriters.joinToString(", ")), color = PDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Play and the seek bar and Next, small, under the lyrics. */
@Composable
private fun LyricsBottomBar(ui: Ui, state: PlayerState) {
    val player = ui.player
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val playing = state.playWhenReady
        val desc = stringResource(if (playing) R.string.pause else R.string.play)
        val haptics = LocalHaptics.current
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Ytm.accent)
                .clickable(onClickLabel = desc, role = Role.Button) { haptics.play(if (playing) Cue.Pause else Cue.Play); player.togglePlayPause() }
                .semantics { contentDescription = desc },
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseGlyph(playing, Ytm.onAccent, 20.dp, solid = true)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) { CompactSeek(state, ui) }
        Spacer(Modifier.width(8.dp))
        LyricsIcon(Icons.SkipForward, stringResource(R.string.next), 40.dp, enabled = state.hasNext) { haptics.play(Cue.Next); player.next() }
    }
}

/** The options sheet: size, romanization and translation, timing, source, sync, alignment, screen on. Every change applies at once. */
@Composable
fun LyricsOptionsSheet(ui: Ui, state: PlayerState) {
    val queue by ui.player.queue.collectAsState()
    val song = rememberSongLyrics(ui, queue) ?: return
    val o = song.options
    val lyr = ui.lyrics
    val id = song.track.id
    val lyrics = song.lyrics
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = sheetBottom())) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.lyrics_options), color = Ytm.text, style = tight(19.sp, FontWeight.ExtraBold), modifier = Modifier.weight(1f))
            IconButton(Icons.Check, stringResource(R.string.done), onClick = ui::closeSheet, size = 40.dp, iconSize = 22.dp)
        }
        // Text size: A− and A+ around five steps.
        OptionRow(stringResource(R.string.text_size)) {
            SmallButton(stringResource(R.string.smaller), "A−", enabled = o.size > 0) { lyr.setOptions { it.copy(size = it.size - 1) } }
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (j in 0 until 5) {
                    Box(Modifier.width(8.dp).height((8 + 3 * j).dp).clip(RoundedCornerShape(3.dp)).background(if (j <= o.size) Ytm.accent else Ytm.text.copy(alpha = 0.2f)))
                }
            }
            SmallButton(stringResource(R.string.larger), "A+", enabled = o.size < LyricsOptions.SIZES.lastIndex) { lyr.setOptions { it.copy(size = it.size + 1) } }
        }
        val hasRoman = lyrics?.lines?.any { !it.romanization.isNullOrBlank() } == true
        val canTranslate = lyrics != null
        if (hasRoman || canTranslate) {
            Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasRoman) Chip(stringResource(R.string.romanization), o.romanization) { lyr.setOptions { it.copy(romanization = !it.romanization) } }
                if (canTranslate) Chip(stringResource(R.string.translation), o.translation) { lyr.setOptions { it.copy(translation = !it.translation) } }
            }
        }
        // Timing: the title and its note on the left, the nudge on the right.
        if (lyrics != null && lyrics.sync != LyricsSync.None) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(stringResource(R.string.timing_offset), color = Ytm.text, style = tight(14.5.sp, FontWeight.SemiBold))
                    Text(stringResource(R.string.lyrics_offset_note), color = Ytm.dim, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp))
                }
                SmallButton(stringResource(R.string.earlier), "−", enabled = song.prefs.offsetMs > -LyricsTiming.MAX_OFFSET_MS) { lyr.setOffset(id, LyricsTiming.nudge(song.prefs.offsetMs, -1)) }
                Text(
                    LyricsTiming.offsetLabel(song.prefs.offsetMs), color = Ytm.text, textAlign = TextAlign.Center,
                    style = tight(15.sp, FontWeight.Bold).copy(fontFeatureSettings = "tnum"), modifier = Modifier.widthIn(min = 56.dp).padding(horizontal = 6.dp),
                )
                SmallButton(stringResource(R.string.later), "+", enabled = song.prefs.offsetMs < LyricsTiming.MAX_OFFSET_MS) { lyr.setOffset(id, LyricsTiming.nudge(song.prefs.offsetMs, 1)) }
            }
        }
        // Sync and alignment side by side. Sync stays in place, off, when the song has only line timing.
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                SmallLabel(stringResource(R.string.sync_label))
                Segmented(
                    listOf(stringResource(R.string.sync_pick_word) to true, stringResource(R.string.sync_pick_line) to false),
                    o.wordSync && lyrics?.sync == LyricsSync.Word,
                    enabled = lyrics?.sync == LyricsSync.Word,
                ) { v -> lyr.setOptions { it.copy(wordSync = v) } }
            }
            Column(Modifier.weight(1f)) {
                SmallLabel(stringResource(R.string.alignment_label))
                Segmented(listOf(stringResource(R.string.align_left) to false, stringResource(R.string.align_center) to true), o.center) { v -> lyr.setOptions { it.copy(center = v) } }
            }
        }
        Row(Modifier.padding(vertical = 8.dp)) {
            Chip(stringResource(R.string.keep_screen_on), o.keepScreenOn) { lyr.setOptions { it.copy(keepScreenOn = !it.keepScreenOn) } }
        }
        // Source.
        val sources = (song.load as? Load.Ready)?.value?.sources?.filter { it.usable }.orEmpty()
        if (sources.isNotEmpty()) {
            Text(
                stringResource(R.string.source).uppercase(java.util.Locale.US), color = Ytm.dim, style = tight(12.sp, FontWeight.Bold),
                letterSpacing = 0.06.em, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
            for (s in sources) {
                val on = lyrics?.provider == s.provider
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(Ytm.corners.thumb(12)).clickable { lyr.setSource(id, s.provider) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(20.dp).border(2.dp, if (on) Ytm.accent else Ytm.dim, CircleShape), contentAlignment = Alignment.Center) {
                        if (on) Box(Modifier.size(9.dp).clip(CircleShape).background(Ytm.accent))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(sourceName(s.provider, s.sync, sources.count { it.provider.family() == s.provider.family() } > 1), color = Ytm.text, style = tight(14.5.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f))
                    SyncBadge(s.sync, Ytm.text)
                }
            }
        }
    }
}

/** A source's name; with the kind of timing after it when the same site gives more than one. */
@Composable
private fun sourceName(provider: LyricsProvider, sync: LyricsSync, shared: Boolean): String {
    val name = stringResource(provider.family())
    if (!shared) return name
    return stringResource(
        when (sync) {
            LyricsSync.Word -> R.string.source_word
            LyricsSync.Line -> R.string.source_synced
            LyricsSync.None -> R.string.source_plain
        },
        name,
    )
}

@Composable
private fun SmallLabel(text: String) {
    Text(text, color = Ytm.dim, style = tight(12.sp, FontWeight.SemiBold), modifier = Modifier.padding(bottom = 6.dp))
}

private fun LyricsProvider.family(): Int = when (this) {
    LyricsProvider.BetterRich, LyricsProvider.BetterSynced -> R.string.source_better_lyrics
    LyricsProvider.UnisonRich, LyricsProvider.UnisonWord, LyricsProvider.UnisonSynced, LyricsProvider.UnisonPlain -> R.string.source_unison
    LyricsProvider.BiniRich, LyricsProvider.BiniSynced -> R.string.source_bini_lyrics
    LyricsProvider.PortatoRich -> R.string.source_portato
    LyricsProvider.LegatoSynced -> R.string.source_legato
    LyricsProvider.OriginalRetimed -> R.string.source_original
    LyricsProvider.LrclibSynced, LyricsProvider.LrclibPlain -> R.string.source_lrclib
    LyricsProvider.YoutubePlain -> R.string.source_youtube
}

@Composable
private fun OptionRow(label: String, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ytm.text, style = tight(15.sp, FontWeight.Medium), modifier = Modifier.weight(1f))
        content()
    }
}

@Composable
internal fun SmallButton(label: String, glyph: String, enabled: Boolean, onClick: () -> Unit) {
    // Drawn 36 wide; taps land in a 48 box around it, and the press shows on the drawn circle.
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(36.dp).minTouchTarget()
            .clickable(press, indication = null, enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(36.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f }.clip(CircleShape).background(Ytm.surface2).indication(press, LocalIndication.current),
            contentAlignment = Alignment.Center,
        ) {
            Text(glyph, color = Ytm.text, style = tight(14.sp, FontWeight.ExtraBold))
        }
    }
}

/** A toggle chip: 34 high, a check when on. */
@Composable
private fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.heightIn(min = 34.dp).clip(Ytm.corners.button(17)).background(if (on) Ytm.chipSelBg else Ytm.surface2).clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (on) Ytm.chipSelFg else Ytm.dim
        if (on) {
            Icon(Icons.Check, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = fg, style = tight(13.sp, FontWeight.SemiBold))
    }
}

/** Two or more choices in one rounded track; the chosen one is lit. */
@Composable
private fun <T> Segmented(choices: List<Pair<String, T>>, value: T, enabled: Boolean = true, onPick: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.38f }.clip(Ytm.corners.panel(16)).background(Ytm.ov2).padding(4.dp)) {
        for ((label, v) in choices) {
            val on = v == value && enabled
            Box(
                Modifier.weight(1f).heightIn(min = 32.dp).clip(Ytm.corners.panel(12)).background(if (on) Ytm.chipSelBg else Color.Transparent)
                    .selectable(selected = on, enabled = enabled, role = Role.RadioButton) { onPick(v) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) Ytm.chipSelFg else Ytm.dim, style = tight(12.5.sp, FontWeight.SemiBold))
            }
        }
    }
}

/**
 * The line being sung, small, under the title in Now Playing; a tap opens the Lyrics
 * screen. It changes when the line does (checked a few times a second while playing).
 *
 * Its room stays while a song's lyrics load (and between sung lines), so nothing above or
 * below it moves on a track change: the old line fades out and the new one fades in, in
 * place. Only once it is known the song has no lyrics does the room close, smoothly.
 */
@Composable
fun LyricsPreview(ui: Ui, state: PlayerState, song: SongLyrics?) {
    val lyrics = song?.lyrics
    val offset = song?.offsetMs ?: 0
    var line by remember(lyrics) { mutableStateOf(lyrics?.let { previewLine(it, ui.player.positionMs(), offset) }) }
    LaunchedEffect(lyrics, state.isPlaying, state.mediaId, state.jumps, offset) {
        if (lyrics == null) {
            line = null
            return@LaunchedEffect
        }
        line = previewLine(lyrics, ui.player.positionMs(), offset)
        while (state.isPlaying) {
            delay(250)
            line = previewLine(lyrics, ui.player.positionMs(), offset)
        }
    }
    // No lyrics for certain: nothing playing, or the fetch is done (or failed) without any.
    val none = song == null || (song.load !is Load.Loading && lyrics == null)
    // The last line shown, kept while the next one loads so it can fade out where it is.
    val last = remember { arrayOf("") }
    line?.let { last[0] = it }
    val motion = LocalMotion.current
    val textAlpha by animateFloatAsState(if (line != null) 1f else 0f, motion.fadeTween(200, ColorEase), label = "previewText")
    val room by animateFloatAsState(if (none) 0f else 1f, motion.moveTween(300), label = "previewRoom")
    if (room == 0f) return
    Row(
        Modifier
            // Its height opens and closes with [room]; the row is laid out whole and clipped.
            .layout { m, c ->
                val p = m.measure(c)
                layout(p.width, (p.height * room).roundToInt()) { p.place(0, 0) }
            }
            .clipToBounds()
            .graphicsLayer { alpha = textAlpha }
            .padding(top = 8.dp).clip(Ytm.corners.thumb(10))
            .clickable(enabled = line != null, onClickLabel = stringResource(R.string.lyrics)) { ui.openLyrics() }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Mic, contentDescription = null, tint = PText.copy(alpha = 0.8f), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(line ?: last[0], color = PText.copy(alpha = 0.8f), style = tight(13.5.sp, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun previewLine(lyrics: Lyrics, playerMs: Long, offset: Int): String? {
    if (lyrics.sync == LyricsSync.None) return lyrics.lines.firstOrNull { it.text.isNotBlank() }?.let { LyricsTiming.lineText(it) }
    val i = LyricsTiming.lineAt(lyrics.lines, LyricsTiming.position(playerMs, offset))
    val l = lyrics.lines.getOrNull(i.coerceAtLeast(0)) ?: return null
    return if (l.instrumental || l.text.isBlank()) null else LyricsTiming.lineText(l)
}
