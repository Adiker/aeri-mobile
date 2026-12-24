package io.github.grapedjuice.ytmrs.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.LyricLine
import io.github.grapedjuice.ytmrs.innertube.LyricsSync
import io.github.grapedjuice.ytmrs.ui.np.PText
import io.github.grapedjuice.ytmrs.ui.np.pText

/**
 * One line. The sung line is full size and white; the others are at 38% and 95% (from the
 * leading edge). Word by word, the sung line is dim and its words light up as they are sung,
 * with a 16 soft edge and a glow.
 */
@Composable
internal fun LyricLineView(
    line: LyricLine,
    active: Boolean,
    sync: LyricsSync,
    options: LyricsOptions,
    pos: () -> Long,
    /** How bright the line is when it is not sung. */
    rest: Float,
    /** Whether the line is picked, while lines are being picked; null when they are not. */
    picked: Boolean?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
) {
    val motion = LocalMotion.current
    val k = options.scale
    val on by animateFloatAsState(
        if (picked ?: active || sync == LyricsSync.None) 1f else 0f,
        when (options.motion) {
            LyricsMotion.Glide -> motion.moveTween(500, Settle)
            LyricsMotion.Spring -> motion.spring(150f, 0.62f)
            LyricsMotion.Fade -> motion.fadeTween(350, ColorEase)
        },
        label = "lineOn",
    )
    // Dark text fades into a light page sooner than white into a dark one.
    val dim by animateFloatAsState(if (Ytm.light) rest + (1f - rest) * 0.22f else rest, motion.fadeTween(500, ColorEase), label = "lineRest")
    val grow = if (options.motion == LyricsMotion.Fade) 0f else 0.05f
    val mark by animateFloatAsState(if (picked == true) 1f else 0f, motion.fadeTween(150), label = "linePicked")
    val ink = PText
    // Sung word by word. A line of background vocals alone has no words of its own to light: it is lit whole.
    val words = sync == LyricsSync.Word && active && picked == null && !line.instrumental && line.text.isNotBlank() && LyricsTiming.mainWords(line).isNotEmpty()
    val bright = { (dim + (1f - dim) * on).coerceIn(0f, 1f) }
    val align = when (options.align) {
        LyricsAlign.Left -> TextAlign.Start
        LyricsAlign.Center -> TextAlign.Center
        LyricsAlign.Right -> TextAlign.End
    }
    val origin = TransformOrigin(options.align.ordinal / 2f, 0.5f)
    Column(
        Modifier.padding(bottom = (20 * k * LyricsLook.SPACINGS[options.spacing]).dp)
            .graphicsLayer {
                // Its words light by themselves, each at once: only the unsung ones come up with the line.
                alpha = if (words) 1f else bright()
                val s = 1f - grow + grow * on
                scaleX = s
                scaleY = s
                transformOrigin = origin
            }
            .drawBehind {
                if (mark == 0f) return@drawBehind
                val dx = 10.dp.toPx()
                val dy = 6.dp.toPx()
                drawRoundRect(ink.copy(alpha = 0.12f * mark), Offset(-dx, -dy), Size(size.width + 2 * dx, size.height + 2 * dy), CornerRadius(14.dp.toPx()))
            }
            .clip(Ytm.corners.thumb(12))
            .then(if (picked != null) Modifier.semantics { selected = picked } else Modifier)
            .then(
                if (onClick == null && onLongClick == null) {
                    Modifier
                } else {
                    // Plain lyrics have nowhere to go on a tap, so a tap there shows nothing.
                    Modifier.combinedClickable(
                        interactionSource = null, indication = if (onClick != null) LocalIndication.current else null,
                        onLongClickLabel = stringResource(R.string.lyrics_pick), onLongClick = onLongClick, onClick = onClick ?: {},
                    )
                },
            ),
        horizontalAlignment = options.align.horizontal(),
    ) {
        if (line.instrumental || line.text.isBlank()) {
            Text("• • •", color = pText(0.3f), fontSize = 22.sp, letterSpacing = 0.3.em, fontWeight = FontWeight.ExtraBold)
            return@Column
        }
        val style = TextStyle(fontFamily = uiFont, fontSize = (30 * k).sp, fontWeight = FontWeight(LyricsLook.WEIGHTS[options.weight]), lineHeight = 1.24.em, letterSpacing = (-0.015).em, textAlign = align)
        val text = LyricsTiming.lineText(line)
        if (words) {
            val unsung = pText(0.42f).alpha
            WordLine(line, text, style, { dim + (unsung - dim) * on.coerceIn(0f, 1f) }, pos)
        } else {
            Text(text, color = PText, style = style)
        }
        val under = if (words) Modifier.graphicsLayer { alpha = bright() } else Modifier
        if (options.romanization) line.romanization?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = pText(0.6f), style = style.copy(fontSize = (30 * k * 0.6f).sp, fontWeight = FontWeight.SemiBold, lineHeight = 1.3.em), modifier = under)
        }
        if (options.translation) translationOf(line, options.target)?.let {
            Text(it, color = pText(0.62f), style = style.copy(fontSize = (30 * k * 0.56f).sp, fontWeight = FontWeight.SemiBold, lineHeight = 1.3.em), modifier = under)
        }
    }
}

internal fun LyricsAlign.horizontal(): Alignment.Horizontal = when (this) {
    LyricsAlign.Left -> Alignment.Start
    LyricsAlign.Center -> Alignment.CenterHorizontally
    LyricsAlign.Right -> Alignment.End
}

/** What a line shows, as it is copied and shared: its text, and nothing for a pause. */
internal fun shownText(line: LyricLine): String = if (line.instrumental) "" else LyricsTiming.lineText(line).trim()

/** The line's translation in [lang]. */
fun translationOf(line: LyricLine, lang: String?): String? =
    (lang?.let { line.translations[it] } ?: line.translations.values.firstOrNull())?.takeIf { it.isNotBlank() }

/** A line's text as it is laid out. */
private class Laid(val text: TextLayoutResult) {
    /** The rows with both left-to-right and right-to-left letters in them: what is sung there isn't all on one side. */
    val mixed = BooleanArray(text.lineCount) { row ->
        val start = text.getLineStart(row)
        (start + 1 until text.getLineEnd(row, visibleEnd = true)).any { text.getBidiRunDirection(it) != text.getBidiRunDirection(start) }
    }

    /** Where letter [i] is sung up to when [share] of it is, across the row. */
    fun at(i: Int, share: Float): Float {
        val box = text.getBoundingBox(i)
        val ltr = text.getBidiRunDirection(i) == ResolvedTextDirection.Ltr
        return if (ltr) box.left + box.width * share else box.right - box.width * share
    }
}

/** The sung line, word by word: its text, [unsung] strong, and the sung part drawn over it lit, read each frame in the draw. */
@Composable
private fun WordLine(line: LyricLine, text: String, style: TextStyle, unsung: () -> Float, pos: () -> Long) {
    var layout by remember { mutableStateOf<Laid?>(null) }
    val words = remember(line) { LyricsTiming.mainWords(line) }
    val ranges = remember(line) { LyricsTiming.wordRanges(line) }
    val density = LocalDensity.current
    val soft = with(density) { 8.dp.toPx() }
    val ink = PText
    val lit = Ytm.lit
    val clear = lit.copy(alpha = 0f)
    val glow = Ytm.litGlow.let { if (it.alpha == 0f) Shadow.None else Shadow(it, Offset.Zero, 14f) }
    Text(
        text, color = ink, style = style, onTextLayout = { layout = Laid(it) },
        modifier = Modifier.drawWithContent {
            val laid = layout ?: return@drawWithContent
            val l = laid.text
            drawText(l, color = ink.copy(alpha = unsung()))
            val p = pos()
            val w = LyricsTiming.wordAt(words, p)
            if (w < 0) return@drawWithContent
            val r = ranges[w]
            val prog = LyricsTiming.wordProgress(words[w], p)
            // The lit point: a fraction of the way through the sung word.
            val upTo = r.first + (r.last + 1 - r.first) * prog
            for (vl in 0 until l.lineCount) {
                val start = l.getLineStart(vl)
                // Without the space a row ends in: its last word is all of it sung before that.
                val end = l.getLineEnd(vl, visibleEnd = true)
                val top = l.getLineTop(vl)
                val bottom = l.getLineBottom(vl)
                if (upTo <= start) break
                clipRect(0f, top, size.width, bottom) {
                    if (upTo >= end) {
                        drawText(l, color = lit, shadow = glow)
                        return@clipRect
                    }
                    // The part of the word that is in this row.
                    val first = r.first.coerceAtLeast(start)
                    val last = r.last.coerceIn(first, end - 1)
                    val from = laid.at(first, 0f)
                    val to = laid.at(last, 1f)
                    val c = upTo.toInt()
                    val (solid, gone) = LyricsTiming.litEdge(from, to, if (c > last) to else laid.at(c, upTo - c), soft)
                    // Its alpha is the text style's own unless one is given.
                    fun sweep() = drawText(
                        l, brush = Brush.horizontalGradient(listOf(lit, clear), startX = solid, endX = gone, tileMode = TileMode.Clamp),
                        alpha = 1f, shadow = glow,
                    )
                    if (laid.mixed[vl]) {
                        if (first > start) clipPath(l.getPathForRange(start, first)) { drawText(l, color = lit, shadow = glow) }
                        clipRect(minOf(from, to), top, maxOf(from, to), bottom) { sweep() }
                    } else {
                        sweep()
                    }
                }
            }
        },
    )
}
