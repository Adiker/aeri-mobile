package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale

/**
 * The backdrop every page sits on: the base color with two soft lights from the cover,
 * one from the top left and one from the right edge. Drawn from the eased tokens. In a look with
 * something else behind the pages, that: the accent from the top, or the blurred cover ([art]).
 */
internal fun Modifier.backdrop(theme: Theme, art: BlurredCover? = null) = drawBehind {
    drawRect(theme.color { it.bg })
    drawWash(theme.color { it.wash })
    if (art != null) drawPageStill(art)
    glowAt(Offset(0f, 0f), 0.9f * size.width, 0.45f * size.height, theme.color { it.glow1 })
    glowAt(Offset(size.width, size.height / 2), 0.8f * size.width, 0.4f * size.height, theme.color { it.glow2 })
}

/** An elliptical glow at [center], [color] in the middle fading out at 70% of its radii. */
internal fun DrawScope.glowAt(center: Offset, rx: Float, ry: Float, color: Color) {
    scale(1f, ry / rx, pivot = center) {
        drawCircle(
            Brush.radialGradient(0f to color, 1f to color.copy(alpha = 0f), center = center, radius = rx * 0.7f),
            radius = rx * 0.7f,
            center = center,
        )
    }
}
