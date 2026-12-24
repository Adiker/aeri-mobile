package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset

/**
 * A drop shadow whose [color] can change from frame to frame, as the accent does for a second at a
 * new cover, or a shadow that fades in: [color] is read while drawing.
 *
 * `dropShadow` blurs another picture for every color and strength it is given and keeps them all for
 * as long as the app is in front, so such a shadow cost a large blur, and its memory, in every frame.
 * Here the blurred picture is made once and takes its color as it is drawn, which looks the same.
 */
internal fun Modifier.easedShadow(shape: Shape, radius: Dp, spread: Dp, offset: DpOffset, color: () -> Color): Modifier = drawWithCache {
    val shadow = obtainShadowContext().createDropShadowPainter(shape, Shadow(radius = radius, spread = spread, color = Color.Black, offset = offset))
    onDrawBehind {
        val c = color()
        if (c.alpha > 0f) with(shadow) { draw(size, colorFilter = ColorFilter.tint(c)) }
    }
}
