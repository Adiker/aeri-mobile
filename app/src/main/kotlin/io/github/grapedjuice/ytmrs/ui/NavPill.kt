package io.github.grapedjuice.ytmrs.ui

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.max
import io.github.grapedjuice.ytmrs.ui.glass.GlassNavPill
import io.github.grapedjuice.ytmrs.ui.glass.isGlass
import io.github.grapedjuice.ytmrs.ui.material.MaterialNav
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import kotlin.math.abs
import kotlin.math.floor

internal class NavItem(val tab: Tab, val icon: ImageVector, val label: Int)

internal val navItems = listOf(
    NavItem(Tab.Home, Icons.Home, R.string.nav_home),
    NavItem(Tab.Search, Icons.Search, R.string.nav_search),
    NavItem(Tab.Library, Icons.Library, R.string.nav_library),
)

/**
 * The floating nav: 312 by 56, three equal thirds. One pill in the selected-tab color sits
 * under the selected third, as wide as its icon and label plus 12 on each side, and slides
 * to another tab on a critically damped spring (no overshoot). Each third's icon moves
 * aside and its label fades in as the pill arrives; the others show only a dim icon.
 */
@Composable
internal fun NavPill(selected: Tab, modifier: Modifier = Modifier, onSelect: (Tab) -> Unit) {
    if (LocalSpec.current.style == LookStyle.Material) return MaterialNav(selected, modifier, onSelect)
    if (isGlass()) return GlassNavPill(selected, modifier, onSelect)
    val theme = Ytm.theme
    val pos = remember { Animatable(selected.ordinal.toFloat()) }
    val navMotion = LocalMotion.current
    LaunchedEffect(selected) {
        if (pos.targetValue != selected.ordinal.toFloat()) pos.animateTo(selected.ordinal.toFloat(), navMotion.spring(380f, 1f, 0.001f))
    }
    // Each label's width in pixels, measured; the pill and the icons follow them.
    val labelWidths = remember { mutableStateListOf(0f, 0f, 0f) }
    val labelSize = navLabelSize()
    val corners = Ytm.corners
    val shape = corners.bar(28)
    val scope = rememberCoroutineScope()
    val motion = LocalMotion.current
    val spring = motion.spring(380f, 1f, 0.001f)
    // 312 wide; wider only when large text makes a label too long for its third (the
    // selected label and its icon need the label's width plus 30).
    val density = LocalDensity.current
    val wide = with(density) { (labelWidths.max() * 3).toDp() } + 98.dp
    // The tabs stand from right to left where the language does, and the pill goes with them.
    val rtl = rightToLeft()
    Box(
        modifier.width(max(312.dp, wide)).height(56.dp)
            .dropShadow(shape, Shadow(radius = 30.dp, spread = (-12).dp, color = Ytm.shadow(0.55f), offset = DpOffset(0.dp, 14.dp)))
            // Dragging across it moves the pill 1:1 (a little past the ends); letting go settles
            // on the tab it is heading for, carrying the finger's speed.
            .pointerInput(rtl) {
                var p0 = 0f
                val third = (size.width - 8.dp.toPx()) / 3f
                axisDrags(
                    accept = { it == Axis.X },
                    onStart = { p0 = pos.value },
                    onDrag = { _, d ->
                        val p = TabSlide.dragged(p0, d.x, third, rtl)
                        scope.launch { pos.snapTo(p) }
                    },
                    onEnd = { _, v ->
                        val vt = Sideways.along(v.x, rtl) / third
                        val target = TabSlide.landing(pos.value, vt)
                        scope.launch { pos.animateTo(target.toFloat(), spring, vt) }
                        onSelect(navItems[target].tab)
                    },
                )
            }
            .blockPointers()
            .clip(shape)
            .tokenBackground(theme) { it.navBg }
            .drawBehind {
                val p = pos.value
                val pad = 4.dp.toPx()
                val inner = size.width - 2 * pad
                val i0 = floor(p).toInt().coerceIn(0, 2)
                val i1 = (i0 + 1).coerceAtMost(2)
                val f = (p - i0).coerceIn(0f, 1f)
                val extra = 54.dp.toPx()
                val w = (extra + labelWidths[i0]) + ((extra + labelWidths[i1]) - (extra + labelWidths[i0])) * f
                val c = TabSlide.middle(p, size.width, pad, rtl)
                val left = (c - w / 2).coerceAtLeast(pad)
                val right = (c + w / 2).coerceAtMost(pad + inner)
                val top = 6.dp.toPx()
                drawRoundRect(
                    theme.color { it.navSel },
                    Offset(left, top),
                    Size(right - left, size.height - 2 * top),
                    CornerRadius(22.dp.toPx() * corners.bar),
                )
            }
            .border(1.dp, Ytm.line, shape),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            navItems.forEachIndexed { i, item -> NavTab(i, item, item.tab == selected, pos, labelWidths, labelSize, theme, onSelect) }
        }
    }
}

/**
 * How large the tabs' names are. Where large text asks for a wider nav than there is room for, they are as
 * much smaller as it takes for the name in the last tab to stay clear of the nav's edge, down to [LEAST_TEXT].
 */
@Composable
internal fun navLabelSize(): TextUnit {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val names = navItems.map { stringResource(it.label) }
    // The dock's place, which is never wider than 504, without the 12 at each side.
    val room = windowWidth().coerceAtMost(504.dp) - 24.dp
    return remember(names, room, density, measurer, uiFont) {
        with(density) {
            val name = names.maxOf { measurer.measure(it, tight(13.5.sp, FontWeight.Bold), softWrap = false, maxLines = 1).size.width }.toDp()
            if (name * 3 + 98.dp <= room) return@with 13.5.sp
            val full = 13.5.sp.toPx()
            val fits = full * (((room - 8.dp) / 3 - 44.dp) / name)
            fits.coerceAtLeast(LEAST_TEXT.toPx()).coerceAtMost(full).toSp()
        }
    }
}

@Composable
internal fun RowScope.NavTab(
    index: Int,
    item: NavItem,
    on: Boolean,
    pos: Animatable<Float, AnimationVector1D>,
    labelWidths: SnapshotStateList<Float>,
    labelSize: TextUnit,
    theme: Theme,
    onSelect: (Tab) -> Unit,
) {
    val text = stringResource(item.label)
    val painter = rememberVectorPainter(item.icon)
    // How selected this third looks right now: 1 under the pill, 0 a tab or more away.
    fun shown() = (1f - abs(pos.value - index)).coerceIn(0f, 1f)
    // The icon moves toward the start of the line, and the label is on its other side.
    val rtl = rightToLeft()
    Box(
        Modifier.weight(1f).fillMaxHeight()
            .selectable(selected = on, interactionSource = null, indication = null, role = Role.Tab) { onSelect(item.tab) }
            .semantics { contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(24.dp)
                .graphicsLayer { translationX = Sideways.along(-(6.dp.toPx() + labelWidths[index]) / 2f * shown(), rtl) }
                .drawBehind {
                    val color = lerp(theme.color { it.navFgDim }, theme.color { it.navSelFg }, shown())
                    val inset = 1.dp.toPx()
                    translate(inset, inset) {
                        with(painter) { draw(Size(size.width - 2 * inset, size.height - 2 * inset), colorFilter = ColorFilter.tint(color)) }
                    }
                },
        )
        Text(
            text,
            color = Ytm.navSelFg,
            style = tight(labelSize, FontWeight.Bold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.wrapContentWidth(unbounded = true)
                .onSizeChanged { labelWidths[index] = it.width.toFloat() }
                .graphicsLayer {
                    val s = shown()
                    alpha = s
                    // Centered 15 right of the third's center when selected, as the icon moves left.
                    translationX = Sideways.along(15.dp.toPx() - (1f - s) * 6.dp.toPx(), rtl)
                }
                .clearAndSetSemantics {},
        )
    }
}
