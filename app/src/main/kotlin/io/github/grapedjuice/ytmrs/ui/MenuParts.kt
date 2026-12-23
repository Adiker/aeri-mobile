package io.github.grapedjuice.ytmrs.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The on/off switch: 51 x 31, the accent when on, with a white thumb. Its shadow keeps the thumb apart from a light accent. */
@Composable
fun Switch(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val motion = LocalMotion.current
    val knob by animateFloatAsState(if (on) 1f else 0f, motion.moveTween(220), label = "switch")
    Box(
        Modifier.size(width = 60.dp, height = 48.dp)
            .clickable(role = Role.Switch, onClickLabel = label) { onChange(!on) }
            .semantics {
                contentDescription = label
                toggleableState = ToggleableState(on)
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(width = 51.dp, height = 31.dp).background(if (on) Ytm.accent else Ytm.ov2, RoundedCornerShape(16.dp))) {
            Box(
                Modifier.padding(start = 2.dp, top = 2.dp).size(27.dp)
                    .graphicsLayer { translationX = knob * 20.dp.toPx() }
                    .dropShadow(CircleShape, Shadow(radius = 4.dp, color = Color.Black.copy(alpha = 0.25f), offset = DpOffset(0.dp, 2.dp)))
                    .background(Color.White, CircleShape),
            )
        }
    }
}

/** Three bars that bounce while playing (still when paused or with Reduce motion). */
@Composable
fun EqBars(playing: Boolean, color: Color) {
    val motion = LocalMotion.current
    Row(Modifier.size(14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        if (playing && !motion.still) {
            val t = rememberInfiniteTransition(label = "eq")
            listOf(900, 700, 1100).forEach { ms ->
                val h = t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(motion.move(ms)), RepeatMode.Reverse), label = "eqBar")
                // Read as it is drawn: a frame of it lays out nothing.
                Box(Modifier.weight(1f).fillMaxHeight().drawBehind {
                    val tall = size.height * h.value
                    drawRoundRect(color, Offset(0f, size.height - tall), Size(size.width, tall), CornerRadius(1.dp.toPx()))
                })
            }
        } else {
            listOf(0.5f, 0.9f, 0.35f).forEach { h -> Box(Modifier.weight(1f).fillMaxHeight(h).background(color, RoundedCornerShape(1.dp))) }
        }
    }
}

@Composable
internal fun MenuItem(icon: ImageVector, label: String, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Ytm.dim, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(18.dp))
        Text(label, color = Ytm.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Like and Dislike: two equal buttons; the chosen one turns light. */
@Composable
internal fun MenuToggle(icon: ImageVector, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 48.dp).clip(Ytm.corners.panel(16)).background(if (on) Ytm.chipSelBg else Ytm.surface2).clickable(onClick = onClick)
            .semantics { stateDescription = if (on) label else "" },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (on) Ytm.chipSelFg else Ytm.text
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The menu of an album, a playlist or an artist: its header, then its actions. */
@Composable
internal fun ActionsMenu(ui: Ui, menu: ActionMenu) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = sheetBottom())) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(menu.thumbs, 56.dp, Modifier.size(56.dp), if (menu.round) CircleShape else Ytm.corners.thumb(12))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(menu.title, color = Ytm.text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (menu.subtitle.isNotEmpty()) Text(menu.subtitle, color = Ytm.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ytm.line))
        Spacer(Modifier.height(6.dp))
        for (a in menu.actions) {
            MenuItem(a.icon, a.label, enabled = a.enabled) {
                ui.closeSheet()
                a.run()
            }
        }
    }
}
