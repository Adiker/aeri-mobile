package io.github.grapedjuice.ytmrs.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.draw.clipToBounds
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import io.github.grapedjuice.ytmrs.player.toTrack
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.player.QueueView
import io.github.grapedjuice.ytmrs.player.Sleep
import io.github.grapedjuice.ytmrs.player.SourceKind
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch
import java.util.Locale

/** Now Playing's fixed colors on its own dark backdrop. */
internal val PText = Color.White
internal val PDim = Color.White.copy(alpha = 0.78f)
private val PTrack = Color.White.copy(alpha = 0.2f)
private val PChip = Color.White.copy(alpha = 0.13f)

/**
 * Now Playing: the backdrop tinted from the cover, the top bar, a slot for the cover (the
 * cover itself is drawn by [CoverStage], so it can fly in from the mini player), the title,
 * the seek bar, the transport and the row of Lyrics, Up next, Sleep and Output. It slides
 * up with [Ui.np] and fades its parts in over the first half of the way.
 * [travel] is how far it sits below the screen when closed.
 */
@Composable
fun NowPlayingLayer(
    ui: Ui,
    state: PlayerState,
    queue: QueueView,
    travel: () -> Float,
    onCoverSlot: (Rect) -> Unit,
) {
    val p = ui.np
    val visible by remember { derivedStateOf { p.value > 0.002f } }
    val theme = Ytm.theme
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val player = ui.player
    val empty = state.mediaId == null
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val v = p.value.coerceIn(0f, 1f)
                translationY = (1f - v) * travel()
                alpha = if (p.value > 0.002f) ui.npFade.value else 0f
            }
            // Inside the slide, so the cover's slot is measured where it is when open.
            .onPlaced { root = it }
            .then(if (visible) Modifier.blockPointers() else Modifier),
    ) {
        if (!visible) return@Box
        // The backdrop fades in fast; the controls once it is a fifth of the way up.
        val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
        val shown by lifecycle.currentStateAsState()
        // The lights drift only while a song plays, as the pages' tint does: paused, nothing redraws.
        NowPlayingBackdrop(theme, moving = state.isPlaying && shown.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED), modifier = Modifier.graphicsLayer { alpha = (p.value * 2.2f).coerceIn(0f, 1f) })
        val song = rememberSongLyrics(ui, queue)
        val lyr = ui.lyr
        Column(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = ((p.value - 0.2f) / 0.5f).coerceIn(0f, 1f) * (1f - lyr.value).coerceIn(0f, 1f) }
                // Dragging anywhere down closes it, following the finger.
                .pointerInput(Unit) {
                    axisDrags(
                        accept = { it == Axis.Y && p.value > 0.97f },
                        onDrag = { _, d -> ui.dragNowPlaying((1f - d.y.coerceAtLeast(0f) / travel()).coerceIn(0f, 1f)) },
                        onEnd = { _, v ->
                            val vy = v.y
                            val pv = -vy / travel()
                            if (p.value < 0.72f || vy > with(density) { 450.dp.toPx() }) ui.closeNowPlaying(pv) else ui.openNowPlaying(pv)
                        },
                    )
                },
        ) {
            val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(16.dp)
            TopBar(state, ui, queue)
            // The cover's place: centered in the room above the controls, never cut off.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp)) {
                val side = minOf(maxWidth, maxHeight - 40.dp).coerceAtLeast(0.dp)
                Box(
                    Modifier.align(Alignment.Center).offset(y = 4.dp).size(side)
                        .onPlaced { slot -> root?.let { r -> if (slot.isAttached && r.isAttached) onCoverSlot(r.localBoundingBoxOf(slot, clipBounds = false)) } },
                )
            }
            Column(Modifier.padding(horizontal = 24.dp)) {
                Meta(state, queue, ui, empty, song)
                Spacer(Modifier.height(16.dp))
                SquiggleSeek(state, ui, visible)
                Spacer(Modifier.height(10.dp))
                Transport(state, ui, empty)
                Spacer(Modifier.height(16.dp))
                Actions(ui, queue, empty)
                Spacer(Modifier.height(navInset + 14.dp))
            }
        }
        // The Lyrics screen crossfades over the player; the cover flies to its corner (CoverStage).
        val lyricsShown by remember { derivedStateOf { lyr.value > 0.01f } }
        if (lyricsShown) {
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = lyr.value.coerceIn(0f, 1f) }
                    .then(if (ui.lyricsOpen) Modifier.blockPointers() else Modifier),
            ) {
                LyricsScreen(ui, state, queue, song, shown = ui.lyricsOpen && p.value > 0.97f)
            }
        }
    }
}

/**
 * Now Playing's backdrop: a vertical gradient from a dark version of the cover's color,
 * four soft lights in the cover's colors, then a scrim that darkens the edges and the
 * bottom so white text reads. All from the eased tokens, drawn without recomposing.
 *
 * The lights drift as the design's do (23 / 29 / 26 / 31 s, there and back), each drawn once
 * into its own layer that only moves, at 15 steps a second. They hold still while [moving] is
 * off (paused, the player hidden or the app in the background), in Lite and with Reduce motion.
 */
@Composable
fun NowPlayingBackdrop(theme: Theme, moving: Boolean, modifier: Modifier = Modifier) {
    val clock = rememberDriftClock(moving)
    BoxWithConstraints(modifier.fillMaxSize().clipToBounds().drawBehind {
        drawRect(Brush.verticalGradient(0f to theme.color { it.npTop }, 0.5f to theme.color { it.npMid }, 1f to theme.color { it.bg }))
    }) {
        val k = maxWidth.value / 390f
        // Where the design puts its four lights (in a 390-wide frame, centers and radii), scaled to this screen.
        val w = maxWidth.value / k
        val h = maxHeight.value / k
        NpLight(20f, 100f, 280f, k, NpDrift.D1, clock) { theme.color { it.blob1 } }
        NpLight(w - 20f, 400f, 280f, k, NpDrift.D2, clock) { theme.color { it.blob2 } }
        NpLight(100f, h - 40f, 280f, k, NpDrift.D3, clock) { theme.color { it.blob3 } }
        NpLight(230f, 510f, 210f, k, NpDrift.D4, clock) { theme.color { it.blob1 } }
        Box(Modifier.fillMaxSize().drawBehind {
            val ww = size.width
            val hh = size.height
            // Scrim: a vignette around 50% / 38%, and a top-to-bottom darkening.
            val c = Offset(ww / 2f, hh * 0.38f)
            scale(1.3f * ww / (0.9f * hh), 1f, pivot = c) {
                drawCircle(
                    Brush.radialGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.42f), center = c, radius = 0.9f * hh),
                    radius = 2f * hh, center = c,
                )
            }
            drawRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.24f), 0.4f to Color.Black.copy(alpha = 0.2f), 1f to Color.Black.copy(alpha = 0.56f)))
        })
    }
}

/** The design's d1-d4 keyframes: offsets (design px), scale and turn at each, over [periodS] seconds. */
private enum class NpDrift(val periodS: Float, val dx: FloatArray, val dy: FloatArray, val s: FloatArray, val rot: FloatArray) {
    D1(23f, floatArrayOf(0f, 120f, 40f), floatArrayOf(0f, 90f, 220f), floatArrayOf(1f, 1.25f, 0.9f), floatArrayOf(0f, 0f, 0f)),
    D2(29f, floatArrayOf(0f, -140f, -60f), floatArrayOf(0f, 120f, -80f), floatArrayOf(1.1f, 0.85f, 1.2f), floatArrayOf(0f, 0f, 0f)),
    D3(26f, floatArrayOf(0f, 160f, 220f), floatArrayOf(0f, -120f, -20f), floatArrayOf(0.9f, 1.2f, 1f), floatArrayOf(0f, 0f, 0f)),
    D4(31f, floatArrayOf(0f, -60f), floatArrayOf(0f, -200f), floatArrayOf(1f, 1.3f), floatArrayOf(0f, 90f)),
}

private val NpEase = androidx.compose.animation.core.CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** Seconds of drift so far, counted only while [moving] (and the motion allows it), in 66 ms steps. */
@Composable
private fun rememberDriftClock(moving: Boolean): () -> Float {
    val motion = LocalMotion.current
    val on = moving && !motion.lite && !motion.still
    val clock = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(on, motion.dm) {
        if (!on) return@LaunchedEffect
        var last = System.nanoTime()
        while (true) {
            kotlinx.coroutines.delay(66)
            val now = System.nanoTime()
            clock.floatValue += (now - last) / 1e9f / motion.dm
            last = now
        }
    }
    return { clock.floatValue }
}

/** One light: centered at [cx], [cy] with radius [r] (design px, times [k]), drifting by [d]. */
@Composable
private fun BoxScope.NpLight(cx: Float, cy: Float, r: Float, k: Float, d: NpDrift, clock: () -> Float, color: () -> Color) {
    Box(
        Modifier.align(Alignment.TopStart).offset((cx - r).times(k).dp, (cy - r).times(k).dp).requiredSize((2 * r * k).dp)
            .graphicsLayer {
                // There and back: 0 to 1 over one period, then 1 to 0 over the next, eased between keyframes.
                val cycle = (clock() / d.periodS) % 2f
                val u = if (cycle > 1f) 2f - cycle else cycle
                val n = d.dx.size - 1
                val seg = (u * n).coerceAtMost(n - 0.0001f)
                val a = seg.toInt()
                val e = NpEase.transform(seg - a)
                fun lerp(v: FloatArray) = v[a] + (v[a + 1] - v[a]) * e
                translationX = lerp(d.dx) * k * density
                translationY = lerp(d.dy) * k * density
                val sc = lerp(d.s)
                scaleX = sc
                scaleY = sc
                rotationZ = lerp(d.rot)
            }
            .drawBehind {
                val c = color().copy(alpha = 0.7f)
                val rr = size.minDimension / 2
                drawCircle(Brush.radialGradient(0f to c, 1f to c.copy(alpha = 0f), center = center, radius = rr), radius = rr)
            },
    )
}

@Composable
private fun TopBar(state: PlayerState, ui: Ui, queue: QueueView) {
    val source by ui.player.source.collectAsState()
    Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayerIcon(Icons.ChevronDown, stringResource(R.string.close_now_playing), 44.dp, 24.dp) { ui.closeNowPlaying() }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            val s = source
            val label = when (s?.kind) {
                SourceKind.Playlist -> R.string.playing_from_playlist
                SourceKind.Album -> R.string.playing_from_album
                SourceKind.Radio -> R.string.playing_from_radio
                SourceKind.Artist -> R.string.playing_from_artist
                SourceKind.Songs -> R.string.playing_from
                null -> R.string.now_playing
            }
            Text(
                stringResource(label).uppercase(LocalConfiguration.current.locales[0]), color = PDim, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.09.em, maxLines = 1, style = tight(10.5.sp, FontWeight.SemiBold),
            )
            if (s != null && state.mediaId != null) {
                // The album, playlist or artist it plays from opens its page.
                val route = s.browseId?.let { id ->
                    when (s.kind) {
                        SourceKind.Album -> Route.Album(id, s.name)
                        SourceKind.Playlist -> Route.Playlist(id, s.name)
                        SourceKind.Artist -> Route.Artist(id, s.name)
                        else -> null
                    }
                }
                // Taps land in a 48 box around the name; the press shows on the name only.
                val press = remember { MutableInteractionSource() }
                Text(
                    s.name, color = PText, style = tight(14.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .then(if (route != null) Modifier.minTouchTarget().clickable(press, indication = null) { ui.go(route) }.wrapContentSize() else Modifier)
                        .clip(RoundedCornerShape(8.dp)).indication(press, LocalIndication.current)
                        .padding(horizontal = 4.dp),
                )
            }
        }
        val current = queue.current
        PlayerIcon(Icons.MoreH, stringResource(R.string.more_options), 44.dp, 24.dp, enabled = current != null) {
            current?.let { ui.openMenu(it.item.toTrack()) }
        }
    }
}

/** A round icon button in Now Playing's white. */
@Composable
private fun PlayerIcon(
    icon: ImageVector,
    description: String,
    size: Dp,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    tint: Color = PText,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    // Drawn [size] wide; taps land in a 48 box around it, and the press shows on the drawn circle.
    val press = remember { MutableInteractionSource() }
    Box(
        modifier.size(size).minTouchTarget()
            .clickable(press, indication = null, enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(size).clip(CircleShape).indication(press, LocalIndication.current), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (enabled) tint else tint.copy(alpha = 0.4f), modifier = Modifier.size(iconSize))
        }
    }
}

/**
 * Text that changes with the song as the mockup's ladder does: [delayMs] after the change,
 * the old line fades out over 180 ms and the new one fades in over 380 ms from 120 ms in.
 * No slide.
 */
@Composable
fun FadeSwapText(text: String, delayMs: Int, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1) {
    val motion = LocalMotion.current
    var shown by remember { mutableStateOf(text) }
    var old by remember { mutableStateOf<String?>(null) }
    val outA = remember { Animatable(1f) }
    val inA = remember { Animatable(1f) }
    LaunchedEffect(text) {
        if (text == shown) return@LaunchedEffect
        delay(motion.fade(delayMs).toLong())
        old = shown
        shown = text
        outA.snapTo(1f)
        inA.snapTo(0f)
        launch {
            outA.animateTo(0f, motion.fadeTween(180))
            old = null
        }
        inA.animateTo(1f, motion.fadeTween(380, delay = 120))
    }
    Box(modifier) {
        old?.let {
            Text(it, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.graphicsLayer { alpha = outA.value })
        }
        Text(shown, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.graphicsLayer { alpha = inA.value })
    }
}

@Composable
private fun Meta(state: PlayerState, queue: QueueView, ui: Ui, empty: Boolean, song: SongLyrics?) {
    val liked by ui.library.liked.collectAsState()
    val id = state.mediaId
    Row(verticalAlignment = Alignment.CenterVertically) {
        FadeSwapText(
            if (empty) stringResource(R.string.nothing_playing) else state.title.orEmpty(),
            SongSwap.STEP_MS,
            TextStyle(fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.03).em, lineHeight = 1.2.em),
            PText,
            Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        LikeButton(id, id != null && id in liked, enabled = !empty) {
            queue.current?.item?.toTrack()?.let { t -> ui.library.toggleLike(t) { ui.toast(ui.string(it)) } }
        }
    }
    // The artist opens their page: a tap anywhere on their line, at least 48 tall, as drawn.
    val track = queue.current?.takeIf { it.id == id }?.item?.toTrack()
    val linked = track?.artists?.any { it.id != null } == true
    val press = remember { MutableInteractionSource() }
    FadeSwapText(
        state.artist.orEmpty(), SongSwap.STEP_MS,
        TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.Medium, lineHeight = 1.3.em),
        PDim,
        Modifier.padding(end = 50.dp)
            .then(
                if (linked) {
                    Modifier.fillMaxWidth().minTouchTarget()
                        .clickable(press, indication = null, onClickLabel = stringResource(R.string.go_to_artist)) { ui.goToArtist(track) }
                        .wrapContentHeight()
                } else {
                    Modifier
                },
            )
            .clip(RoundedCornerShape(8.dp)).indication(press, LocalIndication.current),
    )
    LyricsPreview(ui, state, song)
}

/**
 * The like button: a 40 circle on the player's chip color. Liking pops the heart (the one
 * overshoot besides the cover swipe); a song change crossfades it at +280 ms instead.
 */
@Composable
private fun LikeButton(songId: String?, liked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val motion = LocalMotion.current
    var shownLiked by remember { mutableStateOf(liked) }
    var shownSong by remember { mutableStateOf(songId) }
    val alpha = remember { Animatable(1f) }
    val pop = remember { Animatable(1f) }
    // The burst: 8 dots in the accent flying out from the heart and fading (0 = none).
    val burst = remember { Animatable(1f) }
    LaunchedEffect(songId, liked) {
        if (songId != shownSong) {
            shownSong = songId
            if (liked == shownLiked) return@LaunchedEffect
            delay(motion.fade(280).toLong())
            alpha.animateTo(0f, motion.fadeTween(200))
            shownLiked = liked
            alpha.animateTo(1f, motion.fadeTween(320))
        } else if (liked != shownLiked) {
            shownLiked = liked
            if (liked && !motion.still) {
                coroutineScope {
                    launch {
                        burst.snapTo(0f)
                        burst.animateTo(1f, motion.moveTween(520, Settle))
                    }
                    pop.snapTo(0.6f)
                    pop.animateTo(1f, keyframes { durationMillis = motion.move(300); 1.25f at motion.move(150); 1.08f at motion.move(280) })
                }
            }
        }
    }
    val desc = stringResource(if (shownLiked) R.string.unlike else R.string.like)
    val accent = Ytm.accent
    // Drawn 40 wide; taps land in a 48 box around it, and the press shows on the drawn circle.
    // With nothing playing it is dimmed, as the transport's disabled buttons are.
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(40.dp).minTouchTarget()
            .clickable(press, indication = null, enabled = enabled, onClickLabel = desc, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
    Box(
        Modifier.size(40.dp)
            .graphicsLayer { if (!enabled) this.alpha = 0.4f }
            // The burst's dots go past the button's edge, so they are drawn before it is clipped.
            .drawBehind {
                val b = burst.value
                if (b >= 1f) return@drawBehind
                for (i in 0 until 8) {
                    val a = i / 8f * 2f * PI.toFloat() + 0.3f
                    val r = (26f + (i % 2) * 8f) * b * density
                    val c = Offset(center.x + cos(a) * r, center.y + sin(a) * r)
                    drawCircle(accent.copy(alpha = accent.alpha * (1f - b)), radius = 3f * density * (1f - 0.7f * b), center = c)
                }
            }
            .clip(CircleShape).background(PChip).indication(press, LocalIndication.current),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (shownLiked) Icons.HeartFilled else Icons.Heart, contentDescription = null,
            tint = if (shownLiked) Ytm.accent else PText,
            modifier = Modifier.size(21.dp).graphicsLayer {
                this.alpha = alpha.value
                val s = pop.value * (if (shownLiked) 1.08f else 1f)
                scaleX = s
                scaleY = s
            },
        )
    }
    }
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}

/**
 * The seek bar: the played part is a squiggle while playing (a flat bar when paused or with
 * Reduce motion), then a 6 x 28 knob, a 5 gap and the unplayed track. Dragging anywhere on
 * it seeks, with a time bubble over the knob. Elapsed and remaining time under it.
 * It redraws every frame only while playing and shown; paused, it draws once.
 *
 * It is drawn 32 tall but takes touches (and is announced as a slider) over 48. On a song
 * change it keeps the old song's place and times until the title's step of the ladder
 * (200 ms in, [SongSwap]), so the new song's time never shows under the old title; the times
 * then fade over to the new song's.
 */
@Composable
private fun SquiggleSeek(state: PlayerState, ui: Ui, visible: Boolean, compact: Boolean = false) {
    val motion = LocalMotion.current
    val player = ui.player
    val liveDuration = state.durationMs
    // The wave follows what the person asked for (play or pause), not a moment of buffering.
    val playing = state.playWhenReady && visible
    var touching by remember { mutableStateOf(false) }
    var seekFrac by remember { mutableFloatStateOf(0f) }
    var frame by remember { mutableLongStateOf(0L) }
    // No wave with Reduce motion or with animation speed Off.
    val squiggle = !motion.reduce && !motion.still
    // The wave travels one period a second at normal speed (faster at 2x and 4x).
    val period = (1000f * motion.dm).toLong().coerceAtLeast(1L)
    // The wave's height: 1 while playing, settles to 0 over 550 ms when paused.
    val amp = remember { Animatable(if (playing && squiggle) 1f else 0f) }
    LaunchedEffect(playing, touching, squiggle) {
        amp.animateTo(if (playing && squiggle && !touching) 1f else 0f, motion.moveTween(550))
    }

    // Which song the bar and times show, and that song's last place and length.
    val swap = remember { SongSwap(state.mediaId) }
    val held = swap.held(state.mediaId)
    val duration = if (held) swap.heldDurationMs else liveDuration.also { swap.heldDurationMs = it }
    fun position(): Long = if (held) swap.heldPositionMs else player.positionMs().also { swap.heldPositionMs = it }
    val timesAlpha = remember { Animatable(1f) }
    LaunchedEffect(state.mediaId) {
        if (!swap.held(state.mediaId)) {
            timesAlpha.snapTo(1f)
            return@LaunchedEffect
        }
        // The title's step: it starts to change 200 ms in (see [FadeSwapText]).
        delay(motion.fade(SongSwap.STEP_MS).toLong())
        timesAlpha.animateTo(0f, motion.fadeTween(180))
        swap.shownId = state.mediaId
        timesAlpha.animateTo(1f, motion.fadeTween(320))
    }

    var barPx by remember { mutableIntStateOf(0) }
    LaunchedEffect(playing, visible, state.mediaId, held, squiggle, duration, barPx) {
        frame = player.positionMs()
        if (squiggle) {
            // One frame per vsync while playing: the knob and the wave move. Nothing when paused.
            while (playing) withFrameMillis { frame = it }
        } else {
            // No wave: a redraw only when the knob has moved a pixel (the times tick on their own).
            val step = if (duration > 0 && barPx > 0) (duration / barPx).coerceIn(16L, 1000L) else 1000L
            while (playing) {
                kotlinx.coroutines.delay(step)
                frame = player.positionMs()
            }
        }
    }
    // The elapsed time, once a second (on the Lyrics screen only while it is up).
    val ticking = !compact || visible
    var pos by remember { mutableLongStateOf(position()) }
    LaunchedEffect(state.isPlaying, state.mediaId, held, touching, ticking) {
        pos = position()
        while (ticking && state.isPlaying && !touching) {
            delay(1000 - pos % 1000)
            pos = position()
        }
    }
    val touchScale by animateFloatAsState(if (touching) 1.4f else 1f, motion.moveTween(180), label = "seekTouch")
    val accent = Ytm.accent

    fun fraction(): Float = when {
        touching -> seekFrac
        duration > 0 -> (position().toFloat() / duration).coerceIn(0f, 1f)
        else -> 0f
    }

    val label = stringResource(R.string.seek_bar)
    val shownPos = if (touching) (seekFrac * liveDuration).toLong() else pos
    val stateText = stringResource(R.string.seek_state, formatTime(shownPos), formatTime(duration))
    val canSeek = liveDuration > 0 && state.mediaId != null
    Column {
        Box(
            Modifier.fillMaxWidth().height(32.dp)
                // Touches and the slider's box: 48 tall, centered on the drawn 32.
                .minTouchTarget()
                .onSizeChanged { barPx = it.width }
                .semantics {
                    contentDescription = label
                    stateDescription = stateText
                    progressBarRangeInfo = ProgressBarRangeInfo(if (duration > 0) (shownPos.toFloat() / duration).coerceIn(0f, 1f) else 0f, 0f..1f)
                    if (canSeek) {
                        setProgress { f ->
                            player.seekTo((f.coerceIn(0f, 1f) * liveDuration).toLong())
                            frame = -1
                            true
                        }
                    } else {
                        disabled()
                    }
                }
                .pointerInput(liveDuration) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (liveDuration <= 0) return@awaitEachGesture
                        down.consume()
                        touching = true
                        seekFrac = (down.position.x / size.width).coerceIn(0f, 1f)
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                            seekFrac = (c.position.x / size.width).coerceIn(0f, 1f)
                        }
                        player.seekTo((seekFrac * liveDuration).toLong())
                        frame = -1
                        touching = false
                    }
                }
                .drawWithSeek(
                    fraction = ::fraction,
                    frame = { frame },
                    period = period,
                    amp = { amp.value },
                    touch = { touchScale },
                    accent = accent,
                ),
        ) {
            if (touching) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val x = (seekFrac * maxWidth.value - 22f).coerceIn(-6f, maxWidth.value - 40f)
                    // 34 over the drawn bar's top, which is 8 below this (48 tall) box's.
                    Text(
                        formatTime((seekFrac * liveDuration).toLong()),
                        color = Color(0xFF141218), fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.offset(x = x.dp, y = (-26).dp).clip(RoundedCornerShape(9.dp)).background(PText).padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }
        if (ticking) {
            // Waiting for the network: a short line between the times, in the dim color (Now Playing only).
            val waiting by ui.player.waitingForNetwork.collectAsState()
            SeekTimes(shownPos, duration, waiting = !compact && waiting && state.mediaId != null, Modifier.graphicsLayer { alpha = timesAlpha.value })
        }
    }
}

/**
 * Which song the seek bar and its times show: [shownId] follows the playing song one ladder
 * step late, holding the old song's last place and length until then.
 */
internal class SongSwap(initialId: String?) {
    var shownId by mutableStateOf(initialId)
    /** The last place and length read for [shownId]; shown while the next song is held back. */
    var heldPositionMs = 0L
    var heldDurationMs = 0L

    /** Whether [currentId] is not shown yet (the old song's place and times still are). */
    fun held(currentId: String?): Boolean = currentId != shownId

    companion object {
        /** The title's step of the track-change ladder, in ms. */
        const val STEP_MS = 200
    }
}

/** The seek bar on the Lyrics screen: the same bar and times. */
@Composable
fun CompactSeek(state: PlayerState, ui: Ui) {
    SquiggleSeek(state, ui, visible = ui.lyricsOpen, compact = true)
}

/**
 * Elapsed on the left, the song's length on the right (16 tall, more with large text). While
 * the player [waiting]s for the network, a short line says so between them; it fades in and
 * out over 200 ms, and nothing around it moves.
 */
@Composable
private fun SeekTimes(elapsedMs: Long, durationMs: Long, waiting: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    val notice by animateFloatAsState(if (waiting) 1f else 0f, motion.fadeTween(200, ColorEase), label = "waitingNetwork")
    Row(modifier.fillMaxWidth().heightIn(min = 16.dp)) {
        Text(formatTime(elapsedMs), color = PDim, style = style)
        Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.TopCenter) {
            if (notice > 0f) {
                Text(
                    stringResource(R.string.waiting_for_network), color = PDim, style = style.copy(fontFeatureSettings = null),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer { alpha = notice }.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        Text(if (durationMs > 0) formatTime(durationMs) else "", color = PDim, style = style, textAlign = TextAlign.End)
    }
}

private fun Modifier.drawWithSeek(
    fraction: () -> Float,
    frame: () -> Long,
    /** How long the wave takes to travel one period, in ms. */
    period: Long,
    amp: () -> Float,
    touch: () -> Float,
    accent: Color,
): Modifier = drawBehind {
        val t = frame()
        val f = fraction()
        val dp = density
        // The bar's centerline: the middle of the box (16 into the drawn 32).
        val cy = size.height / 2f
        val w = size.width
        val gap = 5f * dp
        val x = f * w
        val e = (x - gap).coerceAtLeast(0f)
        val s = touch()
        val barH = 12f * dp * s
        val barTop = cy - barH / 2
        // Unplayed track, from the knob (plus the gap) to the end.
        val from = (x + gap).coerceAtMost(w)
        if (from < w) drawRoundRect(PTrack, Offset(from, barTop), Size(w - from, barH), CornerRadius(6f * dp))
        val a = amp()
        // Played part: the flat bar fades out as the wave grows in.
        if (e > 0f) {
            clipRect(0f, 0f, e, size.height) {
                if (a < 1f) drawRoundRect(accent.copy(alpha = accent.alpha * (1f - a)), Offset(0f, barTop), Size(w, barH), CornerRadius(6f * dp))
                if (a > 0f) {
                    val wave = 24f * dp
                    val phase = ((t % period) / period.toFloat()) * wave
                    val path = Path()
                    var px = -phase
                    path.moveTo(px, cy)
                    var up = true
                    while (px < e + wave) {
                        val wy = cy + (if (up) -5f else 5f) * dp * a
                        path.quadraticTo(px + 6f * dp, wy, px + 12f * dp, cy)
                        px += 12f * dp
                        up = !up
                    }
                    drawPath(path, accent.copy(alpha = accent.alpha * a.coerceIn(0f, 1f)), style = Stroke(width = 5f * dp, cap = StrokeCap.Round))
                }
            }
        }
        // The knob.
        val kh = if (s > 1f) 28f * dp + (s - 1f) / 0.4f * 8f * dp else 28f * dp
        // Its shadow (0 2 8 at .35) keeps its edge on a pale bar.
        drawIntoCanvas { canvas ->
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                setShadowLayer(8f * dp / 2f, 0f, 2f * dp, android.graphics.Color.argb(89, 0, 0, 0))
            }
            canvas.nativeCanvas.drawRoundRect(x - 3f * dp, cy - kh / 2, x + 3f * dp, cy + kh / 2, 3f * dp, 3f * dp, paint)
        }
        drawRoundRect(PText, Offset(x - 3f * dp, cy - kh / 2), Size(6f * dp, kh), CornerRadius(3f * dp))
}

/**
 * The transport on one centerline, edge to edge on the seek bar's margins: shuffle and
 * repeat 40, previous and next 48, play 64. Play is a circle when paused and a rounded
 * square while playing. Quick taps on the skip buttons add up (140 ms).
 */
@Composable
private fun Transport(state: PlayerState, ui: Ui, empty: Boolean) {
    val player = ui.player
    val scope = rememberCoroutineScope()
    var pending by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun skip(d: Int) {
        pending += d
        job?.cancel()
        job = scope.launch {
            delay(140)
            val n = pending
            pending = 0
            player.jumpBy(n)
        }
    }
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        ToggleIcon(Icons.ShuffleL, stringResource(R.string.shuffle), state.shuffle, enabled = !empty, onClick = player::toggleShuffle)
        SkipButton(Icons.SkipBack, stringResource(R.string.previous), -1, enabled = !empty) { skip(-1) }
        PlayPause(state.playWhenReady, enabled = !empty, onClick = player::togglePlayPause)
        SkipButton(Icons.SkipForward, stringResource(R.string.next), 1, enabled = !empty && state.hasNext) { skip(1) }
        Box {
            ToggleIcon(
                Icons.Repeat,
                stringResource(
                    when (state.repeatMode) {
                        androidx.media3.common.Player.REPEAT_MODE_ONE -> R.string.repeat_one
                        androidx.media3.common.Player.REPEAT_MODE_ALL -> R.string.repeat_all
                        else -> R.string.repeat
                    },
                ),
                state.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF, enabled = !empty, onClick = player::cycleRepeat,
            )
            if (state.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE && !empty) {
                Text("1", color = Ytm.accent, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp))
            }
        }
    }
}

/** Shuffle and repeat: 40, accent with a dot under it when on. */
@Composable
private fun ToggleIcon(icon: ImageVector, description: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val color = if (on && enabled) Ytm.accent else PText
    // Drawn 40 wide; taps land in a 48 box around it, and the press shows on the drawn circle.
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(40.dp).minTouchTarget()
            .clickable(press, indication = null, enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description; selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).indication(press, LocalIndication.current), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = if (enabled) color else color.copy(alpha = 0.4f), modifier = Modifier.size(22.dp))
            if (on && enabled) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp).size(4.dp).clip(CircleShape).background(color))
        }
    }
}

/**
 * Previous and next: 48, a 16% disc and a 0.88 dip while held, and on release the glyph
 * steps 8 toward the skip and back over 340 ms.
 */
@Composable
private fun SkipButton(icon: ImageVector, description: String, dir: Int, enabled: Boolean, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val disc by animateFloatAsState(if (pressed) 1f else 0f, if (pressed) motion.fadeTween(60, Settle) else motion.fadeTween(260, Settle), label = "disc")
    val dip by animateFloatAsState(if (pressed) 0.88f else 1f, motion.moveTween(120), label = "dip")
    val nudge = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier.size(48.dp).clickable(source, indication = null, enabled = enabled, onClickLabel = description) {
            if (!motion.still) {
                scope.launch {
                    nudge.snapTo(0f)
                    nudge.animateTo(0f, keyframes { durationMillis = motion.move(340); (8f * dir) at motion.move(130) using Seamless })
                }
            }
            onClick()
        }.semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(48.dp).graphicsLayer {
                alpha = disc * 0.16f
                val s = 0.85f + 0.15f * disc
                scaleX = s
                scaleY = s
            }.clip(CircleShape).background(PText),
        )
        Icon(
            icon, contentDescription = null, tint = if (enabled) PText else PText.copy(alpha = 0.4f),
            modifier = Modifier.size(28.dp).graphicsLayer {
                translationX = nudge.value * density
                scaleX = dip
                scaleY = dip
            },
        )
    }
}

/**
 * Play and pause: 64, in the accent. Paused it is a circle with a play glyph; playing, a
 * rounded square with a pause glyph. Shapes cross over 320 ms, glyphs turn over 180 ms.
 */
@Composable
private fun PlayPause(playing: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val shape by animateFloatAsState(if (playing) 1f else 0f, motion.moveTween(320, androidx.compose.animation.core.FastOutSlowInEasing), label = "ppShape")
    val glyph by animateFloatAsState(if (playing) 1f else 0f, motion.moveTween(180), label = "ppGlyph")
    val press by animateFloatAsState(if (pressed) 0.92f else 1f, motion.moveTween(120), label = "ppPress")
    val desc = stringResource(if (playing) R.string.pause else R.string.play)
    val accent = Ytm.accent
    val on = Ytm.onAccent
    Box(
        Modifier.size(64.dp).clickable(source, indication = null, enabled = enabled, onClickLabel = desc, onClick = onClick)
            .semantics { contentDescription = desc }
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        contentAlignment = Alignment.Center,
    ) {
        // One shape: a circle while paused, its corners closing to a 20 rounded square while playing.
        val corners = RoundedCornerShape((32f - 12f * shape).dp)
        Box(
            Modifier.size(64.dp).graphicsLayer {
                scaleX = press
                scaleY = press
            }.dropShadow(corners, Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.6f), offset = DpOffset(0.dp, 12.dp), spread = (-12).dp))
                .clip(corners).background(accent),
        )
        Box(Modifier.size(28.dp)) {
            Icon(
                Icons.PlaySolid, contentDescription = null, tint = on,
                modifier = Modifier.size(28.dp).graphicsLayer {
                    alpha = 1f - glyph
                    rotationZ = 90f * glyph
                    val s = 1f - 0.5f * glyph
                    scaleX = s
                    scaleY = s
                },
            )
            Icon(
                Icons.PauseSolid, contentDescription = null, tint = on,
                modifier = Modifier.size(28.dp).graphicsLayer {
                    alpha = glyph
                    rotationZ = -90f * (1f - glyph)
                    val s = 0.5f + 0.5f * glyph
                    scaleX = s
                    scaleY = s
                },
            )
        }
    }
}

/** The fixed row: Lyrics, Up next, Sleep and Output, four equal columns. */
@Composable
private fun Actions(ui: Ui, queue: QueueView, empty: Boolean) {
    val context = LocalContext.current
    val sleep by ui.player.sleep.collectAsState()
    val output = rememberOutputName()
    val sleepLabel = when (val s = sleep) {
        Sleep.Off -> stringResource(R.string.sleep)
        Sleep.EndOfSong -> stringResource(R.string.sleep_end_short)
        is Sleep.After -> stringResource(R.string.sleep_min_short, s.minutes)
    }
    val added = queue.user.size
    // With nothing playing there are no lyrics and no queue to show: those two are dimmed.
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ActionButton(Icons.Mic, stringResource(R.string.lyrics), false, enabled = !empty) { ui.openLyrics() }
        ActionButton(Icons.ListMusic, stringResource(R.string.up_next), false, badge = added, enabled = !empty) { ui.show(Sheet.Queue) }
        ActionButton(Icons.Moon, sleepLabel, sleep != Sleep.Off) { ui.show(Sheet.Sleep) }
        ActionButton(Icons.Headphones, output ?: stringResource(R.string.this_phone), output != null) { openOutputSwitcher(context) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ActionButton(icon: ImageVector, label: String, on: Boolean, badge: Int = 0, enabled: Boolean = true, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.95f else 1f, motion.moveTween(160), label = "actPress")
    val bg by animateFloatAsState(if (pressed) 1f else 0f, motion.fadeTween(200, ColorEase), label = "actBg")
    val color = if (on) Ytm.accent else PDim
    Column(
        Modifier.weight(1f).heightIn(min = 48.dp)
            .graphicsLayer { scaleX = press; scaleY = press; if (!enabled) alpha = 0.4f }
            .clip(RoundedCornerShape(16.dp))
            .background(PChip.copy(alpha = PChip.alpha * bg))
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(icon, contentDescription = null, tint = if (on) Ytm.accent else PText, modifier = Modifier.size(21.dp))
            if (badge > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-5).dp).heightIn(min = 15.dp).clip(RoundedCornerShape(8.dp))
                        .background(Ytm.accent).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(badge.toString(), color = Ytm.onAccent, style = tight(10.sp, FontWeight.ExtraBold))
                }
            }
        }
        Spacer(Modifier.height(3.dp))
        // A long name (a headset's) or large text shrinks to fit before it is cut.
        androidx.compose.foundation.text.BasicText(
            label, style = tight(11.5.sp, FontWeight.SemiBold).copy(color = color), maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.5.sp, stepSize = 0.5.sp),
        )
    }
}

/** Where a card [x] from the center sits on the swipe arc: -1.4 .. 1.4 screen widths. */
internal fun arcT(x: Float, w: Float): Float = (x / w).coerceIn(-1.4f, 1.4f)

internal fun dip(x: Float, w: Float, dpPx: Float): Float { val t = arcT(x, w); return 28f * dpPx * t * t }
