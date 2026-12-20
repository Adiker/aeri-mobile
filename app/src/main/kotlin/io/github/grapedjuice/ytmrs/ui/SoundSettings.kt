package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.EqMath
import io.github.grapedjuice.ytmrs.player.Tempo
import io.github.grapedjuice.ytmrs.player.YtmServices
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------- equalizer

private fun presetLabel(p: EqMath.Preset): Int = when (p) {
    EqMath.Preset.Flat -> R.string.eq_flat
    EqMath.Preset.BassBoost -> R.string.eq_bass_boost
    EqMath.Preset.TrebleBoost -> R.string.eq_treble_boost
    EqMath.Preset.Vocal -> R.string.eq_vocal
    EqMath.Preset.Rock -> R.string.eq_rock
    EqMath.Preset.Pop -> R.string.eq_pop
    EqMath.Preset.Electronic -> R.string.eq_electronic
    EqMath.Preset.Acoustic -> R.string.eq_acoustic
    EqMath.Preset.Classical -> R.string.eq_classical
    EqMath.Preset.LateNight -> R.string.eq_late_night
}

/** The preset these bands are, by name, or "Custom". */
@Composable
internal fun eqPresetName(gains: List<Float>): String =
    stringResource(EqMath.presetOf(gains.toFloatArray())?.let(::presetLabel) ?: R.string.eq_custom)

/** A band's gain as a short number: 0, +6, −2.5. */
private fun dbShort(db: Float): String {
    if (db == 0f) return "0"
    val a = abs(db)
    val n = if (a % 1f == 0f) a.toInt().toString() else ((a * 10f).roundToInt() / 10f).toString()
    return (if (db > 0f) "+" else "−") + n
}

/** Settings › Playback › Equalizer: on or off, a preset, the ten bands, Prevent clipping. */
@Composable
internal fun EqualizerPage(model: AppModel) {
    val ui = LocalUi.current
    val prefs = model.services.playbackPrefs
    val on by prefs.eqOn.collectAsState()
    val gains by prefs.eqGains.collectAsState()
    val noClip by prefs.eqNoClip.collectAsState()
    Column {
        Group(stringResource(R.string.equalizer)) {
            Toggle(stringResource(R.string.equalizer), stringResource(R.string.equalizer_detail), on) { prefs.setEqOn(it) }
            Divider()
            Box(Modifier.graphicsLayer { alpha = if (on) 1f else 0.38f }) {
                NavRow(Icons.Sliders, stringResource(R.string.eq_preset), eqPresetName(gains)) {
                    if (!on) return@NavRow
                    val presets = EqMath.Preset.entries
                    val now = EqMath.presetOf(gains.toFloatArray())
                    ui.openChoice(
                        ChoiceMenu(ui.string(R.string.eq_preset), presets.map { Choice(ui.string(presetLabel(it)), null, it == now) }) {
                            prefs.setEqGains(presets[it].gains.toList())
                        },
                    )
                }
            }
            Divider()
            EqBands(gains, on) { g, save -> prefs.setEqGains(g, save) }
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, bottom = 12.dp).graphicsLayer { alpha = if (on) 1f else 0.38f },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.eq_bands_detail), color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em, modifier = Modifier.weight(1f).padding(end = 10.dp))
                SheetButton(stringResource(R.string.eq_reset), filled = false, enabled = on && gains.any { it != 0f }) {
                    prefs.setEqGains(List(EqMath.COUNT) { 0f })
                }
            }
            Divider()
            Toggle(stringResource(R.string.prevent_clipping), stringResource(R.string.prevent_clipping_detail), noClip, enabled = on) { prefs.setEqNoClip(it) }
        }
    }
}

private val BAND_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
private val VALUE_H = 20.dp
private val LABEL_H = 22.dp

/** Room above and below a band's line, for its knob at either end. */
private val BAND_PAD = 10.dp

/**
 * The ten bands, deep bass on the left: each a line with a knob to drag up or down in half-dB
 * steps, its gain over it and its frequency under it, with the curve they make together drawn
 * behind. A tap puts the knob there; a double tap puts the band back at 0 dB.
 */
@Composable
private fun EqBands(gains: List<Float>, enabled: Boolean, onChange: (List<Float>, save: Boolean) -> Unit) {
    val curve = remember(gains) { EqMath.response(gains.toFloatArray()) }
    val latest by rememberUpdatedState(gains)
    val change by rememberUpdatedState(onChange)
    val accent = Ytm.accent
    val grid = Ytm.line2
    Row(Modifier.fillMaxWidth().height(236.dp).padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 4.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f }) {
        // The scale: +12 at the top of the lines, 0 in the middle, −12 at the bottom.
        Column(
            Modifier.width(28.dp).fillMaxHeight().padding(top = VALUE_H + BAND_PAD - 7.dp, bottom = LABEL_H + BAND_PAD - 7.dp, end = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.End,
        ) {
            for (t in listOf("+12", "0", "−12")) Text(t, color = Ytm.faint, style = tight(10.sp, FontWeight.SemiBold).copy(fontFeatureSettings = "tnum"), maxLines = 1)
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            Canvas(Modifier.fillMaxSize()) {
                val top = (VALUE_H + BAND_PAD).toPx()
                val bottom = size.height - (LABEL_H + BAND_PAD).toPx()
                val mid = (top + bottom) / 2f
                val half = (bottom - top) / 2f
                for (y in listOf(top, mid, bottom)) drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                // The curve, with each band's frequency over its own column.
                val column = size.width / EqMath.COUNT
                val path = Path()
                val points = 96
                for (k in 0..points) {
                    val x = size.width * k / points
                    val f = EqMath.BANDS[0] * 2f.pow(x / column - 0.5f)
                    val y = mid - curve(f).coerceIn(-13.5f, 13.5f) / EqMath.MAX_DB * half
                    if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, accent.copy(alpha = 0.45f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            Row(Modifier.fillMaxSize()) {
                for (i in 0 until EqMath.COUNT) {
                    Band(i, gains[i], enabled) { db, save ->
                        val next = latest.toMutableList().also { it[i] = db }
                        if (next != latest || save) change(next, save)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Band(i: Int, db: Float, enabled: Boolean, set: (Float, Boolean) -> Unit) {
    val hz = EqMath.BANDS[i]
    val name = if (hz >= 1000f) stringResource(R.string.eq_band_khz, (hz / 1000f).roundToInt().toString()) else stringResource(R.string.eq_band_hz, BAND_LABELS[i])
    val value = if (db == 0f) stringResource(R.string.eq_zero_db) else stringResource(R.string.eq_db, dbShort(db))
    val put by rememberUpdatedState(set)
    val accent = Ytm.accent
    val line = Ytm.ov2
    val ring = Ytm.surface
    Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(VALUE_H), contentAlignment = Alignment.Center) {
            Text(dbShort(db), color = if (db != 0f) Ytm.text else Ytm.faint, style = tight(10.5.sp, FontWeight.Bold).copy(fontFeatureSettings = "tnum"), maxLines = 1, softWrap = false)
        }
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .semantics {
                    contentDescription = name
                    stateDescription = value
                    progressBarRangeInfo = ProgressBarRangeInfo(db, -EqMath.MAX_DB..EqMath.MAX_DB, 47)
                    setProgress { v ->
                        if (enabled) put(EqMath.snap(v), true)
                        enabled
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = { put(0f, true) },
                        onTap = { put(bandAt(it.y, size.height.toFloat(), BAND_PAD.toPx()), true) },
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    // A drag up or down is the band's from its start, so the page under it stays put.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var dragging = false
                        var last = 0f
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (!dragging && abs(change.position.y - down.position.y) > viewConfiguration.touchSlop / 2f) dragging = true
                            if (dragging) {
                                last = bandAt(change.position.y, size.height.toFloat(), BAND_PAD.toPx())
                                put(last, false)
                                change.consume()
                            }
                        }
                        // Saved once the finger lets go.
                        if (dragging) put(last, true)
                    }
                }
                .drawBehind {
                    val pad = BAND_PAD.toPx()
                    val x = size.width / 2f
                    val mid = size.height / 2f
                    val y = mid - db / EqMath.MAX_DB * (mid - pad)
                    drawLine(line, Offset(x, pad), Offset(x, size.height - pad), 4.dp.toPx(), StrokeCap.Round)
                    if (db != 0f) drawLine(accent, Offset(x, mid), Offset(x, y), 4.dp.toPx(), StrokeCap.Round)
                    drawCircle(ring, 9.5.dp.toPx(), Offset(x, y))
                    drawCircle(accent, 7.5.dp.toPx(), Offset(x, y))
                },
        )
        Box(Modifier.height(LABEL_H), contentAlignment = Alignment.Center) {
            Text(BAND_LABELS[i], color = Ytm.dim, style = tight(10.5.sp, FontWeight.SemiBold), maxLines = 1, softWrap = false)
        }
    }
}

/** The gain at [y] of a band [height] tall: +12 at the top of its line, −12 at the bottom, in half-dB steps. */
private fun bandAt(y: Float, height: Float, pad: Float): Float {
    val t = ((y - pad) / (height - 2f * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
    return EqMath.snap(EqMath.MAX_DB - 2f * EqMath.MAX_DB * t)
}

// ---------------------------------------------------------------------------- speed

/**
 * A line to drag a knob along, in steps: the app's own, 40 high. A tap puts the knob there;
 * [normal] is where the line's fill starts from (1× for the speed, 0 for the transpose).
 */
@Composable
internal fun LineSlider(
    value: Float, from: Float, to: Float, step: Float, normal: Float, enabled: Boolean,
    label: String, valueText: String, ring: Color, modifier: Modifier = Modifier, onChange: (Float) -> Unit,
) {
    val put by rememberUpdatedState(onChange)
    val accent = Ytm.accent
    val line = Ytm.ov2
    val steps = ((to - from) / step).roundToInt()
    fun at(x: Float, width: Float, pad: Float): Float {
        val t = ((x - pad) / (width - 2f * pad).coerceAtLeast(1f)).coerceIn(0f, 1f)
        return from + (t * steps).roundToInt() * step
    }
    Box(
        modifier.fillMaxWidth().height(40.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .semantics {
                contentDescription = label
                stateDescription = valueText
                progressBarRangeInfo = ProgressBarRangeInfo(value, from..to, steps - 1)
                setProgress { v ->
                    if (enabled) put(from + ((v - from) / step).roundToInt() * step)
                    enabled
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { put(at(it.x, size.width.toFloat(), 12.dp.toPx())) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures { change, _ ->
                    put(at(change.position.x, size.width.toFloat(), 12.dp.toPx()))
                    change.consume()
                }
            }
            .drawBehind {
                val pad = 12.dp.toPx()
                val y = size.height / 2f
                fun x(v: Float) = pad + (v - from) / (to - from) * (size.width - 2f * pad)
                val h = 6.dp.toPx()
                drawRoundRect(line, Offset(pad, y - h / 2f), Size(size.width - 2f * pad, h), CornerRadius(h / 2f))
                if (value != normal) drawLine(accent, Offset(x(normal), y), Offset(x(value), y), h, StrokeCap.Round)
                drawCircle(ring, 12.dp.toPx(), Offset(x(value), y))
                drawCircle(accent, 9.5.dp.toPx(), Offset(x(value), y))
            },
    )
}

/** Minus, the value, plus, and the line under them: the speed's and the transpose's control. */
@Composable
private fun Stepped(
    value: Float, from: Float, to: Float, step: Float, normal: Float, enabled: Boolean,
    label: String, text: String, less: String, more: String, ring: Color, onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.38f }, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Ytm.text, style = tight(15.sp, FontWeight.SemiBold), modifier = Modifier.weight(1f))
            SmallButton(less, "−", enabled = enabled && value > from + step / 2f) { onChange((value - step).coerceAtLeast(from)) }
            Text(
                text, color = Ytm.text, textAlign = TextAlign.Center,
                style = tight(15.sp, FontWeight.Bold).copy(fontFeatureSettings = "tnum"), modifier = Modifier.widthIn(min = 60.dp).padding(horizontal = 6.dp),
            )
            SmallButton(more, "+", enabled = enabled && value < to - step / 2f) { onChange((value + step).coerceAtMost(to)) }
        }
        LineSlider(value, from, to, step, normal, enabled, label, text, ring, onChange = onChange)
    }
}

/** The speed and the transpose, as Settings and Now Playing's sheet both show them ([ring]: the color they sit on). */
@Composable
private fun SpeedControls(enabled: Boolean, ring: Color) {
    val prefs = YtmServices.get(LocalContext.current).playbackPrefs
    val speed by prefs.speed.collectAsState()
    val keep by prefs.keepPitch.collectAsState()
    val transpose by prefs.transpose.collectAsState()
    Column(Modifier.padding(horizontal = 14.dp)) {
        Stepped(
            speed, Tempo.MIN_SPEED, Tempo.MAX_SPEED, Tempo.STEP, 1f, enabled,
            stringResource(R.string.speed), Tempo.times(speed), stringResource(R.string.slower), stringResource(R.string.faster), ring,
        ) { prefs.setSpeed(Tempo.snap(it)) }
        Spacer(Modifier.height(6.dp))
        // Fast with the pitch kept, the transpose only goes so low.
        val lowest = Tempo.lowestSemitones(speed, keep).toFloat()
        Stepped(
            transpose.toFloat(), -Tempo.MAX_SEMITONES.toFloat(), Tempo.MAX_SEMITONES.toFloat(), 1f, 0f, enabled,
            stringResource(R.string.transpose), Tempo.semitones(transpose), stringResource(R.string.lower), stringResource(R.string.higher), ring,
        ) { prefs.setTranspose(it.coerceAtLeast(lowest).roundToInt()) }
    }
}

/** Settings › Playback's "Speed and effects" group. */
@Composable
internal fun SpeedGroup(model: AppModel) {
    val ui = LocalUi.current
    val prefs = model.services.playbackPrefs
    val on by prefs.tempoOn.collectAsState()
    val keep by prefs.keepPitch.collectAsState()
    val jam by ui.player.jam.state.collectAsState()
    val enabled = on && !jam.active
    Group(stringResource(R.string.grp_speed)) {
        Toggle(stringResource(R.string.speed_and_effects), stringResource(R.string.speed_and_effects_detail), on) { prefs.setTempoOn(it) }
        if (jam.active) {
            Text(stringResource(R.string.speed_jam_note), color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp))
        }
        Divider()
        Spacer(Modifier.height(12.dp))
        SpeedControls(enabled, Ytm.surface)
        Text(
            stringResource(R.string.transpose_detail), color = Ytm.dim, fontSize = 12.5.sp, lineHeight = 1.35.em,
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f },
        )
        Divider()
        Toggle(stringResource(R.string.keep_pitch), stringResource(R.string.keep_pitch_detail), keep, enabled = enabled) { prefs.setKeepPitch(it) }
    }
}

/** Now Playing's menu: the speed, shown while "Speed and effects" is on, for the song that plays. */
@Composable
internal fun SpeedMenuItem(ui: Ui, track: Track) {
    val prefs = YtmServices.get(LocalContext.current).playbackPrefs
    val on by prefs.tempoOn.collectAsState()
    val state by ui.player.state.collectAsState()
    if (!on || state.mediaId != track.id) return
    val speed by prefs.speed.collectAsState()
    val jam by ui.player.jam.state.collectAsState()
    MenuItem(
        Icons.Gauge, stringResource(R.string.speed_and_effects),
        trailing = { Text(Tempo.times(if (jam.active) 1f else speed), color = Ytm.dim, style = tight(14.sp, FontWeight.SemiBold).copy(fontFeatureSettings = "tnum")) },
    ) {
        ui.closeAll()
        ui.show(Sheet.Speed)
    }
}

/** The speed and the transpose, from Now Playing's menu. */
@Composable
internal fun SpeedSheet(ui: Ui) {
    val prefs = YtmServices.get(LocalContext.current).playbackPrefs
    val speed by prefs.speed.collectAsState()
    val transpose by prefs.transpose.collectAsState()
    val jam by ui.player.jam.state.collectAsState()
    Column(Modifier.padding(bottom = sheetBottom())) {
        SheetTitle(stringResource(R.string.speed_and_effects))
        if (jam.active) {
            Text(stringResource(R.string.speed_jam_note), color = Ytm.dim, fontSize = 13.5.sp, lineHeight = 1.35.em, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
        }
        Box(Modifier.padding(horizontal = 6.dp)) { SpeedControls(enabled = !jam.active, ring = Ytm.menu) }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.End) {
            SheetButton(stringResource(R.string.back_to_normal), filled = false, enabled = !jam.active && Tempo.changed(speed, transpose)) {
                prefs.setSpeed(1f)
                prefs.setTranspose(0)
            }
        }
    }
}
