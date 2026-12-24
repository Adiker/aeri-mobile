package io.github.grapedjuice.ytmrs.ui.np

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.player.toTrack
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.QueueView
import io.github.grapedjuice.ytmrs.player.Sleep
import androidx.compose.foundation.layout.RowScope
import io.github.grapedjuice.ytmrs.ui.Action
import io.github.grapedjuice.ytmrs.ui.ActionMenu
import io.github.grapedjuice.ytmrs.ui.ColorEase
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.LocalMotion
import io.github.grapedjuice.ytmrs.ui.PlaceIcons
import io.github.grapedjuice.ytmrs.ui.Sheet
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.Ytm
import io.github.grapedjuice.ytmrs.ui.openPlayOn
import io.github.grapedjuice.ytmrs.ui.playsElsewhere
import io.github.grapedjuice.ytmrs.ui.rememberOutputName
import io.github.grapedjuice.ytmrs.ui.steps.Spot
import io.github.grapedjuice.ytmrs.ui.steps.stepSpot
import io.github.grapedjuice.ytmrs.ui.tight

/** What the actions are worked out from. */
internal class NpScene(
    val ui: Ui,
    val queue: QueueView,
    /** Nothing is loaded. */
    val empty: Boolean,
    /** A computer's player is shown: what is about the phone's own has no place then. */
    val away: Boolean,
)

/**
 * How an action looks right now, and what it does: [on] lights it in the accent, and a [badge]
 * over 0 is counted on its icon; a [dot] there says something is set for
 * this song (in words, for screen readers).
 */
internal class NpButton(
    val icon: ImageVector,
    val label: String,
    val on: Boolean = false,
    val badge: Int = 0,
    val enabled: Boolean = true,
    val dot: String? = null,
    /** What the first steps know it as. */
    val spot: Spot? = null,
    val onClick: () -> Unit,
)

/** One of Now Playing's actions. [button] is null while it has no place there. */
internal class NpAction(val button: @Composable (NpScene) -> NpButton?)

// With nothing playing there are no lyrics and no queue to show: those two are dimmed.
private val lyricsAction = NpAction { scene ->
    val ui = scene.ui
    NpButton(Icons.Mic, stringResource(R.string.lyrics), enabled = !scene.empty, spot = Spot.LyricsButton) { ui.openLyrics() }
}

private val upNextAction = NpAction { scene ->
    val ui = scene.ui
    val added = scene.queue.user.size
    val jam by ui.player.jam.state.collectAsState()
    NpButton(Icons.ListMusic, stringResource(R.string.up_next), badge = if (jam.active || scene.away) 0 else added, enabled = !scene.empty) { ui.show(Sheet.Queue) }
}

// In a jam it lights up and counts who is listening.
private val jamAction = NpAction { scene ->
    val ui = scene.ui
    val jam by ui.player.jam.state.collectAsState()
    if (scene.away) null else NpButton(Icons.Users, stringResource(R.string.jam), jam.active, badge = if (jam.active) jam.members.size else 0) { ui.openJam() }
}

private val sleepAction = NpAction { scene ->
    val ui = scene.ui
    val sleep by ui.player.sleep.collectAsState()
    val jam by ui.player.jam.state.collectAsState()
    val sleepLabel = when (val s = sleep) {
        Sleep.Off -> stringResource(R.string.sleep)
        Sleep.EndOfSong -> stringResource(R.string.sleep_end_short)
        is Sleep.After -> stringResource(R.string.sleep_min_short, s.minutes)
    }
    if (scene.away) null else NpButton(Icons.Moon, sleepLabel, sleep != Sleep.Off) { if (jam.active) ui.toast(ui.string(R.string.jam_sleep_off)) else ui.show(Sheet.Sleep) }
}

// Where the music plays: a speaker, TV or computer, the headphones, or this phone. Opens the sheet that moves it.
private val outputAction = NpAction { scene ->
    val ui = scene.ui
    val away = playsElsewhere(ui)
    val output = rememberOutputName()
    NpButton(if (away != null) PlaceIcons.Cast else Icons.Headphones, away ?: output ?: stringResource(R.string.this_phone), away != null || output != null) { ui.openPlayOn() }
}

/**
 * Now Playing's actions, in order. A feature adds its own here, one line (an [NpAction] in the
 * feature's file); past [ROW_SLOTS] of them, the last ones move under More.
 */
private val npActions: List<NpAction> = listOf(
    lyricsAction,
    upNextAction,
    jamAction,
    sleepAction,
    outputAction,
    soundAction,
    commentsAction,
)

/** How many fit side by side on a narrow phone, each still wide enough to touch. */
internal const val ROW_SLOTS = 5

/** How many of [count] actions stand in the row: all that fit, or one less to make room for More. */
internal fun actionsInRow(count: Int): Int = if (count <= ROW_SLOTS) count else ROW_SLOTS - 1

/** The row under the transport: [npActions] in equal columns, and More (a sheet with the rest) when they do not all fit. */
@Composable
internal fun Actions(ui: Ui, queue: QueueView, empty: Boolean, away: Boolean = false) {
    val scene = remember(ui, queue, empty, away) { NpScene(ui, queue, empty, away) }
    val buttons = npActions.mapNotNull { it.button(scene) }
    val shown = actionsInRow(buttons.size)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in buttons.take(shown)) ActionButton(b.icon, b.label, b.on, badge = b.badge, enabled = b.enabled, dot = b.dot, spot = b.spot, onClick = b.onClick)
        val rest = buttons.drop(shown)
        if (rest.isNotEmpty()) ActionButton(Icons.MoreH, stringResource(R.string.more), rest.any { it.on }, dot = rest.firstNotNullOfOrNull { it.dot }) { ui.openActions(moreMenu(ui, queue, rest)) }
    }
}

/** The sheet More opens: the song playing, then the actions the row has no room for. */
private fun moreMenu(ui: Ui, queue: QueueView, rest: List<NpButton>): ActionMenu {
    val track = queue.current?.item?.toTrack()
    return ActionMenu(
        track?.title ?: ui.string(R.string.now_playing), track?.artistLine.orEmpty(), track?.thumbs.orEmpty(), round = false,
        rest.map { Action(it.icon, it.label, it.enabled, it.onClick) },
    )
}

@Composable
private fun RowScope.ActionButton(icon: ImageVector, label: String, on: Boolean, badge: Int = 0, enabled: Boolean = true, dot: String? = null, spot: Spot? = null, onClick: () -> Unit) {
    val motion = LocalMotion.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.95f else 1f, motion.moveTween(160), label = "actPress")
    val bg by animateFloatAsState(if (pressed) 1f else 0f, motion.fadeTween(200, ColorEase), label = "actBg")
    val color = if (on) Ytm.accentText else PDim
    Column(
        Modifier.weight(1f).then(if (spot != null) Modifier.stepSpot(spot) else Modifier).heightIn(min = 48.dp)
            .graphicsLayer { scaleX = press; scaleY = press; if (!enabled) alpha = 0.4f }
            .clip(Ytm.corners.panel(16))
            .background(PChip.copy(alpha = PChip.alpha * bg))
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (dot != null) Modifier.semantics { stateDescription = dot } else Modifier)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            Icon(icon, contentDescription = null, tint = if (on) Ytm.accentText else PText, modifier = Modifier.size(21.dp))
            if (badge > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 9.dp, y = (-5).dp).heightIn(min = 15.dp).clip(RoundedCornerShape(8.dp))
                        .background(Ytm.accent).padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(badge.toString(), color = Ytm.onAccent, style = tight(10.sp, FontWeight.ExtraBold))
                }
            } else if (dot != null) {
                Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp).size(7.dp).clip(CircleShape).background(Ytm.accent))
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
