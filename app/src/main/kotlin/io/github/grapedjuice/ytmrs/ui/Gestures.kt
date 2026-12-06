package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

enum class Axis { X, Y }

/**
 * One drag at a time, locked to the axis it starts along (as the mockup's gesture tracker
 * does). [accept] can turn an axis down, leaving the touch to whatever else wants it.
 * [onDrag] gets the total offset since the touch went down; [onEnd] the release velocity
 * in px/s. A touch that does not move is a tap, or a long press after 480 ms.
 */
suspend fun PointerInputScope.axisDrags(
    onTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    accept: (Axis) -> Boolean = { true },
    onStart: (Axis) -> Unit = {},
    onDrag: (Axis, Offset) -> Unit,
    onEnd: (Axis, Velocity) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val tracker = VelocityTracker()
        tracker.addPosition(down.uptimeMillis, down.position)
        var axis: Axis? = null
        var total = Offset.Zero
        val deadline = down.uptimeMillis + LONG_PRESS_MS
        var last = down.uptimeMillis
        while (true) {
            val event = if (axis == null && onLongPress != null) {
                withTimeoutOrNull((deadline - last).coerceAtLeast(1)) { awaitPointerEvent() }
            } else {
                awaitPointerEvent()
            }
            if (event == null) {
                onLongPress?.invoke()
                // The rest of this touch belongs to the long press.
                do {
                    val e = awaitPointerEvent()
                    e.changes.forEach { it.consume() }
                } while (e.changes.any { it.pressed })
                return@awaitEachGesture
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            last = change.uptimeMillis
            if (!change.pressed) {
                val a = axis
                if (a == null) {
                    if (!change.isConsumed && onTap != null) {
                        change.consume()
                        onTap()
                    }
                } else {
                    change.consume()
                    onEnd(a, tracker.calculateVelocity())
                }
                return@awaitEachGesture
            }
            tracker.addPosition(change.uptimeMillis, change.position)
            total += change.positionChange()
            if (axis == null) {
                if (change.isConsumed) return@awaitEachGesture
                if (total.getDistance() > viewConfiguration.touchSlop) {
                    val a = if (abs(total.x) > abs(total.y)) Axis.X else Axis.Y
                    if (!accept(a)) return@awaitEachGesture
                    axis = a
                    onStart(a)
                }
            }
            val a = axis
            if (a != null) {
                change.consume()
                onDrag(a, total)
            }
        }
    }
}

const val LONG_PRESS_MS = 480L

/** The velocity along [axis]. */
fun Velocity.along(axis: Axis): Float = if (axis == Axis.X) x else y
