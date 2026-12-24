package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.DpOffset
import io.github.grapedjuice.ytmrs.player.QueueItem
import io.github.grapedjuice.ytmrs.player.QueueView
import io.github.grapedjuice.ytmrs.player.toTrack
import kotlinx.coroutines.launch
import kotlin.math.sign
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.PlayerState
import io.github.grapedjuice.ytmrs.ui.steps.LocalFirstSteps
import io.github.grapedjuice.ytmrs.ui.steps.Step
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * The mini player: always there, above the nav. With nothing loaded it says so and its
 * buttons, like and play, are off. Tap it or drag it up to open Now Playing; long-press it for
 * Up next; swipe it sideways to skip (the song rides a shallow arc, the next one comes in behind
 * it), which a screen reader has as actions of its own.
 */
@Composable
internal fun MiniPlayer(state: PlayerState, queue: QueueView, ui: Ui, travel: () -> Float, onCoverPlaced: (Rect) -> Unit) {
    val theme = Ytm.theme
    val player = ui.player
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()
    val empty = state.mediaId == null
    // Held up with no network: the artist line says so until playback goes on by itself.
    val held by player.waitingForNetwork.collectAsState()
    val computer = state.computer
    val waiting = held && computer == null
    val waitingText = stringResource(R.string.waiting_for_network)
    // A computer's song says where it plays, and one that is gone that it is looked for.
    val computerText = computer?.let {
        val by = state.artist
        if (!it.connected) stringResource(R.string.link_reconnecting, it.name) else if (by.isNullOrEmpty()) it.name else stringResource(R.string.link_song, by, it.name)
    }
    val link by player.link.now.collectAsState()
    // With nothing to open Now Playing for, the way to the paired computers.
    val places = empty && link.computers.isNotEmpty()
    var position by remember { mutableLongStateOf(0L) }
    // The player does not push its position, so read it while playing.
    LaunchedEffect(state.isPlaying, state.mediaId, state.connected, state.jumps) {
        while (true) {
            position = player.positionMs()
            if (!state.isPlaying) break
            delay(500)
        }
    }
    val duration = state.durationMs
    val shape = Ytm.corners.bar(24)

    // The sideways swipe.
    val sx = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    // The cover and words' own width: the next song waits just past its right edge.
    var infoWidth by remember { mutableFloatStateOf(1f) }
    var peek by remember { mutableStateOf<QueueItem?>(null) }
    // After a landed swipe, what to show until the player catches up.
    var shownOverride by remember { mutableStateOf<QueueItem?>(null) }
    LaunchedEffect(state.mediaId) { if (shownOverride?.id == state.mediaId) shownOverride = null }
    LaunchedEffect(shownOverride) { if (shownOverride != null) { delay(1500); shownOverride = null } }
    val coverHidden by remember { derivedStateOf { ui.np.value > 0.003f } }
    val openLabel = stringResource(R.string.open_now_playing)
    val placesLabel = stringResource(R.string.play_on)
    val nextLabel = stringResource(R.string.next)
    val previousLabel = stringResource(R.string.previous)
    val haptics = LocalHapticFeedback.current
    val steps = LocalFirstSteps.current
    val queueNow by rememberUpdatedState(queue)

    // 60 tall, taller only when large text needs it (its lines are never cut).
    Box(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .dropShadow(shape, Shadow(radius = 30.dp, spread = (-14).dp, color = Ytm.shadow(0.55f), offset = DpOffset(0.dp, 14.dp)))
            .blockPointers()
            .clip(shape)
            .tokenBackground(theme) { it.miniBg }
            .border(1.dp, Ytm.line, shape)
            .onSizeChanged { width = it.width.toFloat() }
            .pointerInput(empty, places) {
                axisDrags(
                    // With nothing loaded there is no Now Playing to open.
                    onTap = if (places) ({ ui.openPlayOn() }) else if (empty) null else ({ ui.openNowPlaying() }),
                    onLongPress = if (empty) null else ({ ui.show(Sheet.Queue) }),
                    accept = { !empty },
                    onStart = { axis -> if (axis == Axis.X) peek = null },
                    onDrag = { axis, d ->
                        if (axis == Axis.Y) {
                            ui.dragNowPlaying((-d.y / travel()).coerceIn(0f, 1f))
                        } else {
                            val sg = sign(d.x)
                            val want = if (sg < 0) queueNow.next else if (sg > 0) queueNow.previous else null
                            if (want?.id != peek?.id || want?.index != peek?.index) peek = want
                            val shown = if (peek == null) d.x * 0.3f else d.x
                            scope.launch { sx.snapTo(shown) }
                        }
                    },
                    onEnd = { axis, v ->
                        if (axis == Axis.Y) {
                            val pv = -v.y / travel()
                            if (ui.np.value > 0.3f || v.y < -450.dp.toPx()) ui.openNowPlaying(pv) else ui.closeNowPlaying(pv)
                            return@axisDrags
                        }
                        val x = sx.value
                        val sg = sign(x)
                        val target = peek
                        val flick = abs(v.x) > 450.dp.toPx() && sign(v.x) == sg
                        scope.launch {
                            if (target != null && sg != 0f && (abs(x) > 0.21f * infoWidth || flick)) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                // The neighbor waits one info width away: landing there puts it exactly in place.
                                sx.animateTo(sg * infoWidth, motion.spring(240f, 0.66f, 0.5f), v.x)
                                shownOverride = target
                                peek = null
                                sx.snapTo(0f)
                                if (sg < 0) player.next() else player.previousSong()
                                steps?.did(Step.SwipePlayer)
                            } else {
                                sx.animateTo(0f, motion.spring(380f, 0.6f, 0.5f), v.x)
                                peek = null
                            }
                        }
                    },
                )
            }
            .semantics {
                contentDescription = miniDescription(state, empty, if (waiting) waitingText else null)
                if (!empty) onClick(label = openLabel) { ui.openNowPlaying(); true }
                if (places) onClick(label = placesLabel) { ui.openPlayOn(); true }
                if (!empty) {
                    customActions = buildList {
                        if (state.hasNext) add(CustomAccessibilityAction(nextLabel) { player.next(); true })
                        add(CustomAccessibilityAction(previousLabel) { player.previousSong(); true })
                    }
                }
            }
            // Progress: a 2 dp line along the bottom, inset 16, drawn without relayout as it moves.
            .drawWithContent {
                drawContent()
                val inset = 16.dp.toPx()
                val h = 2.dp.toPx()
                val w = size.width - 2 * inset
                val top = size.height - h
                val r = CornerRadius(1.dp.toPx())
                drawRoundRect(theme.color { it.ov2 }, Offset(inset, top), Size(w, h), r)
                val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                if (fraction > 0f) drawRoundRect(theme.color { it.accent }, Offset(inset, top), Size(w * fraction, h), r)
            },
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            // The cover and the words ride the swipe; the buttons stay.
            Box(
                Modifier.weight(1f).heightIn(min = 60.dp).onSizeChanged { infoWidth = it.width.toFloat() }.clipToBounds(),
                contentAlignment = Alignment.CenterStart,
            ) {
                val o = shownOverride
                val nothing = if (computer != null) stringResource(R.string.link_nothing_on, computer.name) else stringResource(R.string.nothing_playing)
                val main = if (o != null) {
                    MiniInfo(o.title, o.artist, o.artwork)
                } else {
                    MiniInfo(state.title.orEmpty(), computerText ?: if (waiting) waitingText else state.artist.orEmpty(), state.artworkUri)
                }
                val p = peek
                if (p != null) {
                    MiniInfoRow(MiniInfo(p.title, p.artist, p.artwork), null, false, Modifier.miniArc { sx.value - sign(sx.value) * infoWidth }, null)
                }
                MiniInfoRow(main, nothing.takeIf { empty && o == null }, coverHidden, Modifier.miniArc { sx.value }, onCoverPlaced)
                QueueBadge(if (computer != null) 0 else queue.user.size, ui.queueBump)
            }
            // Drawn 44 as in the mockup, each in a 48 wide cell so its touch area is 48 by 48.
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                MiniLike(state, shownOverride ?: queue.current, shownOverride?.id ?: state.mediaId, ui)
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                PlayPauseButton(state.playWhenReady, onClick = player::togglePlayPause, enabled = !empty)
            }
        }
    }
}

/**
 * Likes the song [id] that the mini player shows, whose place in the queue is [song]: filled and in
 * the accent when it is liked. It pulses once when tapped, up to 118% and back over 220 ms.
 */
@Composable
private fun MiniLike(state: PlayerState, song: QueueItem?, id: String?, ui: Ui) {
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()
    val library by ui.library.liked.collectAsState()
    // A computer's song is liked there, by whoever is signed in on it.
    val liked = state.computer?.liked ?: (id != null && id in library)
    val enabled = id != null
    val label = stringResource(if (liked) R.string.unlike else R.string.like)
    val pulse = remember { Animatable(1f) }
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(44.dp).minTouchTarget()
            .clickable(interactionSource = press, indication = null, enabled = enabled, onClickLabel = label, role = Role.Button) {
                if (!motion.still) {
                    scope.launch {
                        pulse.snapTo(1f)
                        pulse.animateTo(1f, keyframes { durationMillis = motion.move(220); 1f at 0 using EaseOut; 1.18f at motion.move(75) using EaseOut })
                    }
                }
                if (state.computer != null) {
                    ui.player.toggleLikeThere()
                } else {
                    song?.item?.toTrack()?.let { t -> ui.library.toggleLike(t) { ui.toast(ui.string(it)) } }
                }
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).indication(press, LocalIndication.current), contentAlignment = Alignment.Center) {
            Icon(
                if (liked) Icons.HeartFilled else Icons.Heart, contentDescription = null,
                tint = if (!enabled) Ytm.text.copy(alpha = 0.38f) else if (liked) Ytm.accentText else Ytm.text,
                modifier = Modifier.size(24.dp).graphicsLayer {
                    scaleX = pulse.value
                    scaleY = pulse.value
                },
            )
        }
    }
}

private fun miniDescription(state: PlayerState, empty: Boolean, note: String?): String =
    if (empty) "" else listOfNotNull(state.title, state.artist, note).joinToString(", ")

private class MiniInfo(val title: String, val artist: String, val artwork: String?)

/** The mini player's swipe arc: it dips 6·t², tilts 3°·t and shrinks by 6%·|t|, t in mini player widths. */
private fun Modifier.miniArc(offset: () -> Float): Modifier = graphicsLayer {
    val x = offset()
    val t = (x / size.width.coerceAtLeast(1f)).coerceIn(-1.4f, 1.4f)
    translationX = x
    translationY = 6.dp.toPx() * t * t
    rotationZ = 3f * t
    val s = 1f - 0.06f * abs(t)
    scaleX = s
    scaleY = s
}

/** [nothing] is what it says in the place of a song when there is none. */
@Composable
private fun MiniInfoRow(info: MiniInfo, nothing: String?, coverHidden: Boolean, modifier: Modifier, onCoverPlaced: ((Rect) -> Unit)?) {
    val empty = nothing != null
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp)
                .then(if (onCoverPlaced != null) Modifier.onPlaced { onCoverPlaced(it.boundsInRoot()) } else Modifier)
                .graphicsLayer { alpha = if (coverHidden) 0f else 1f },
        ) {
            if (LocalHideCovers.current && !empty) {
                HiddenCover(Modifier.fillMaxSize(), Ytm.corners.thumb(12))
            } else if (empty || info.artwork == null) {
                Box(Modifier.fillMaxSize().clip(Ytm.corners.thumb(12)).background(Ytm.placeholder))
            } else {
                RetryImage { failed ->
                    AsyncImage(
                        model = info.artwork,
                        contentDescription = stringResource(R.string.artwork_description),
                        contentScale = ContentScale.Crop,
                        placeholder = ColorPainter(Ytm.placeholder),
                        error = ColorPainter(Ytm.placeholder),
                        onError = { failed() },
                        modifier = Modifier.fillMaxSize().clip(Ytm.corners.thumb(12)).background(Ytm.placeholder),
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        // Title and artist: two plain lines at a 1.3 line height, centered on the cover as one block.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                nothing ?: info.title,
                color = if (empty) Ytm.dim else Ytm.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = lines(14.5.sp, FontWeight.Bold, letterSpacing = (-0.01).em),
            )
            if (!empty) {
                Text(
                    info.artist, color = Ytm.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = lines(12.5.sp, FontWeight.Normal),
                )
            }
        }
    }
}

/** How many songs the user added, over the mini cover's corner; it hops when one is added. */
@Composable
private fun BoxScope.QueueBadge(count: Int, bump: Long) {
    if (count <= 0) return
    val motion = LocalMotion.current
    val hop = remember { Animatable(0f) }
    LaunchedEffect(bump) {
        if (bump == 0L || motion.still) return@LaunchedEffect
        hop.snapTo(1f)
        hop.animateTo(0f, motion.spring(500f, 0.45f, 0.01f))
    }
    // A band 4 above and below the cover (which is centered), so the badge's top sits 4 over the cover's.
    Box(Modifier.align(Alignment.CenterStart).height(52.dp)) {
    Box(
        Modifier.align(Alignment.TopStart).offset(x = 33.dp).wrapContentHeight(Alignment.Top, unbounded = true).heightIn(min = 15.dp)
            .graphicsLayer {
                val s = 1f + 0.25f * hop.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(8.dp)).background(Ytm.accent).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(count.toString(), color = Ytm.onAccent, style = tight(10.sp, FontWeight.ExtraBold))
    }
    }
}
