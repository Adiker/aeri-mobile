package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/** As small as text gets to fit where there is little room: 12 sp as the phone shows it at the normal text size, however large its text is set. */
internal val LEAST_TEXT = 12.dp

/**
 * One line of text at its size, [full], where it fits. Where it would end in "…" it gets smaller, a step at a time
 * down to [LEAST_TEXT], and is cut only if that is still too long.
 */
internal data class FitLine(val full: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        fun cut(size: TextUnit): Boolean = performLayout(constraints, text, size).let { it.isLineEllipsized(it.lineCount - 1) }
        if (!cut(full)) return full
        val least = LEAST_TEXT.toPx()
        var size = full.toPx()
        while (size - 1.dp.toPx() > least) {
            size -= 1.dp.toPx()
            if (!cut(size.toSp())) return size.toSp()
        }
        // Text set small is under that already.
        return if (full.toPx() > least) LEAST_TEXT.toSp() else full
    }
}
