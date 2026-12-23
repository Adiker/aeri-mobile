package io.github.grapedjuice.ytmrs.ui

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One of the three short strikes a cue is made of. [ms] is about how long the motor needs for it. */
internal enum class Strike(val ms: Long) { Tick(8), LowTick(10), Click(14) }

/** [strike] at [strength] (0 to 1), [gapMs] after the strike before it. */
internal class Beat(val strike: Strike, val strength: Float, val gapMs: Int = 0)

/** What stands in for a cue on a motor that can't play its beats: one plain effect. */
internal enum class Plain(val ms: Long, val amplitude: Int) { Tick(10, 80), Click(18, 140), Heavy(28, 220) }

/**
 * What a touch meant. A control names its cue and [Haptics] decides what the motor does, so the
 * same thing feels the same everywhere. Every cue is over before the finger is gone: the longest
 * takes about 65 ms.
 */
enum class Cue(internal val plain: Plain, internal vararg val beats: Beat) {
    /** A button with nothing more to say. */
    Tap(Plain.Tick, Beat(Strike.Click, 0.5f)),

    /** Something switched on: it rises. */
    ToggleOn(Plain.Click, Beat(Strike.Tick, 0.4f), Beat(Strike.Click, 0.9f, 14)),

    /** Switched off: the same the other way round. */
    ToggleOff(Plain.Tick, Beat(Strike.Click, 0.75f), Beat(Strike.Tick, 0.3f, 14)),

    /** On to the next song: three quick steps up. */
    Next(Plain.Click, Beat(Strike.Tick, 0.4f), Beat(Strike.Tick, 0.55f, 16), Beat(Strike.Click, 0.7f, 16)),

    /** Back a song: [Next] backwards. */
    Previous(Plain.Click, Beat(Strike.Click, 0.7f), Beat(Strike.Tick, 0.55f, 16), Beat(Strike.Tick, 0.4f, 16)),

    /** The music starts. */
    Play(Plain.Click, Beat(Strike.LowTick, 0.5f), Beat(Strike.Click, 0.85f, 22)),

    /** The music stops. */
    Pause(Plain.Click, Beat(Strike.Click, 0.85f), Beat(Strike.LowTick, 0.4f, 22)),

    /** A step passed while a finger drags along a bar. The lightest, as it repeats. */
    ScrubTick(Plain.Tick, Beat(Strike.Tick, 0.35f)),

    /** The finger let go and what it dragged is set. */
    Release(Plain.Tick, Beat(Strike.Tick, 0.4f), Beat(Strike.Click, 0.6f, 18)),

    /** Held long enough: a menu opens. */
    LongPress(Plain.Heavy, Beat(Strike.Click, 1f), Beat(Strike.LowTick, 0.6f, 24)),

    /** It can't be done, as skipping past the last song: two dull knocks. */
    Refused(Plain.Heavy, Beat(Strike.LowTick, 0.8f), Beat(Strike.LowTick, 0.8f, 40)),
}

/** Plays a [Cue]. Read it with `LocalHaptics.current`, then `haptics.play(Cue.Next)` in the touch's handler. */
fun interface Haptics {
    fun play(cue: Cue)
}

val LocalHaptics = staticCompositionLocalOf { Haptics { } }

/**
 * The phone's motor, and the switch in Settings › Motion ([on]). A cue plays when the switch and
 * the phone's own touch feedback setting are both on, as rhythms where the motor has the parts for
 * them and as one plain effect where it does not.
 */
class PhoneHaptics(context: Context) : Haptics {
    private val app = context.applicationContext
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + disk)
    private val prefs by lazy { app.getSharedPreferences("haptics", Context.MODE_PRIVATE) }
    private val _on = MutableStateFlow(true)
    val on: StateFlow<Boolean> = _on.asStateFlow()

    private val _motor = MutableStateFlow<Motor?>(null)

    /** The phone's motor, or null when it has none (or it has not been looked up yet). */
    internal val motor: StateFlow<Motor?> = _motor.asStateFlow()

    private var lastAt = 0L

    init {
        scope.launch {
            _on.value = prefs.getBoolean(ON, true)
            _motor.value = runCatching { Motor.of(app) }.getOrNull()
        }
    }

    fun setOn(value: Boolean) {
        _on.value = value
        scope.launch { prefs.edit { putBoolean(ON, value) } }
    }

    override fun play(cue: Cue) {
        val motor = _motor.value ?: return
        if (!_on.value || !systemAllows()) return
        // A new buzz cuts off the one before it, so a fast drag's ticks would turn into a rattle.
        val now = SystemClock.uptimeMillis()
        val gap = if (cue == Cue.ScrubTick) TICK_GAP_MS else CUE_GAP_MS
        if (now - lastAt < gap) return
        lastAt = now
        motor.play(cue)
    }

    /**
     * The phone's "touch feedback" switch. From Android 13 the system also applies it (and its
     * strength) to what is marked as touch, but some phones only have this older one.
     */
    @Suppress("DEPRECATION")
    private fun systemAllows(): Boolean =
        runCatching { Settings.System.getInt(app.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0 }.getOrDefault(true)

    private companion object {
        const val ON = "on"
        const val TICK_GAP_MS = 24L
        const val CUE_GAP_MS = 12L
    }
}

/** The motor and what it can do, looked up once. Each cue's effect is made on first use and kept. */
internal class Motor private constructor(private val vibrator: Vibrator, private val rhythms: Boolean) {
    private val made = arrayOfNulls<VibrationEffect>(Cue.entries.size)

    fun play(cue: Cue) {
        val effect = made[cue.ordinal] ?: make(cue).also { made[cue.ordinal] = it }
        // A motor that is busy or gone is not worth a crash.
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                AsTouch.play(vibrator, effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
            }
        }
    }

    private fun make(cue: Cue): VibrationEffect = when {
        rhythms && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> Rhythms.make(cue.beats)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> VibrationEffect.createPredefined(
            when (cue.plain) {
                Plain.Tick -> VibrationEffect.EFFECT_TICK
                Plain.Click -> VibrationEffect.EFFECT_CLICK
                Plain.Heavy -> VibrationEffect.EFFECT_HEAVY_CLICK
            },
        )
        else -> VibrationEffect.createOneShot(cue.plain.ms, if (vibrator.hasAmplitudeControl()) cue.plain.amplitude else VibrationEffect.DEFAULT_AMPLITUDE)
    }

    companion object {
        /** Null on a phone with no motor. */
        fun of(app: Context): Motor? {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                app.getSystemService(Vibrator::class.java)
            }
            if (vibrator == null || !vibrator.hasVibrator()) return null
            // Many motors have none of the parts, whatever the Android version: they would stay silent.
            return Motor(vibrator, Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Rhythms.playableOn(vibrator))
        }
    }
}

/** The calls that came with Android 11, in an object of their own so older phones never load them. */
@RequiresApi(Build.VERSION_CODES.R)
private object Rhythms {
    fun playableOn(v: Vibrator): Boolean = v.areAllPrimitivesSupported(*Strike.entries.map { primitive(it) }.distinct().toIntArray())

    fun make(beats: Array<out Beat>): VibrationEffect = VibrationEffect.startComposition()
        .apply { for (b in beats) addPrimitive(primitive(b.strike), b.strength, b.gapMs) }
        .compose()

    private fun primitive(s: Strike): Int = when (s) {
        Strike.Tick -> VibrationEffect.Composition.PRIMITIVE_TICK
        Strike.Click -> VibrationEffect.Composition.PRIMITIVE_CLICK
        // Its own from Android 12; a plain tick is the nearest before that.
        Strike.LowTick -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) VibrationEffect.Composition.PRIMITIVE_LOW_TICK else VibrationEffect.Composition.PRIMITIVE_TICK
    }
}

/** Marks a buzz as touch feedback, so the phone gives it the strength its owner picked for touches (or none). */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object AsTouch {
    private val touch = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    fun play(v: Vibrator, effect: VibrationEffect) = v.vibrate(effect, touch)
}

/**
 * Compose's own feedback (a long press on a card, a drag of a text handle) through the same cues,
 * so the switch covers it too. A kind without a cue goes to [platform].
 */
internal class CueFeedback(private val haptics: PhoneHaptics, private val platform: HapticFeedback) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        if (!haptics.on.value) return
        val cue = cueFor(hapticFeedbackType)
        if (cue != null) haptics.play(cue) else platform.performHapticFeedback(hapticFeedbackType)
    }
}

internal fun cueFor(type: HapticFeedbackType): Cue? = when (type) {
    HapticFeedbackType.LongPress -> Cue.LongPress
    HapticFeedbackType.TextHandleMove, HapticFeedbackType.SegmentTick, HapticFeedbackType.SegmentFrequentTick -> Cue.ScrubTick
    HapticFeedbackType.ToggleOn -> Cue.ToggleOn
    HapticFeedbackType.ToggleOff -> Cue.ToggleOff
    HapticFeedbackType.Confirm, HapticFeedbackType.GestureEnd -> Cue.Release
    HapticFeedbackType.Reject -> Cue.Refused
    HapticFeedbackType.VirtualKey, HapticFeedbackType.KeyboardTap, HapticFeedbackType.ContextClick -> Cue.Tap
    else -> null
}

/** Says when a finger dragging along a bar passes one of its [steps], so a tick can follow it. */
internal class ScrubTicks(start: Float, private val steps: Int = 50) {
    private var at = stepOf(start)

    /** Whether the finger, now at [fraction] of the bar, is on another step than when last asked. */
    fun passed(fraction: Float): Boolean {
        val now = stepOf(fraction)
        if (now == at) return false
        at = now
        return true
    }

    private fun stepOf(f: Float): Int = (f.coerceIn(0f, 1f) * steps).toInt()
}
