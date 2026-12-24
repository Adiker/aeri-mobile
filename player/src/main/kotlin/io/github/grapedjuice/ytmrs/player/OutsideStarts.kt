package io.github.grapedjuice.ytmrs.player

import io.github.grapedjuice.ytmrs.link.LinkCmd
import io.github.grapedjuice.ytmrs.player.link.LinkQueues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What plays in the phone's place, as far as something started outside the app's screens needs it. */
internal interface PlaysInstead {
    /** It is picked: the app shows what it plays, and not the phone. */
    val picked: Boolean

    /** Connects to it. False when it can't be reached: the app then shows the phone again. */
    suspend fun reach(): Boolean

    /** Goes on with what it has, or else with the phone's queue. False when there is neither. */
    fun goOn(): Boolean

    fun play(found: CarFound)
}

/**
 * What is started outside the app's own screens (the notification, a headset, a widget, the car,
 * the phone's assistant) while a computer is picked. It plays where the app says it does: on the
 * computer, which may have to be connected to first, or on the phone when the computer can't be
 * reached and the app shows the phone again. Never on the phone with the computer shown.
 *
 * Main thread, as is [scope]. [changed] is told when [holds] is another.
 */
internal class OutsideStarts(
    private val there: PlaysInstead,
    private val scope: CoroutineScope,
    private val holdMs: Long = HOLD_MS,
    private val changed: () -> Unit,
) {
    /** Something is on its way to the computer: the service stays up for it, with nothing playing on the phone. */
    var holds = false
        private set(v) {
            if (field == v) return
            field = v
            changed()
        }

    private var holding: Job? = null

    /** Play was pressed, and the computer is being connected to. */
    private var pressed: Job? = null

    val picked: Boolean get() = there.picked

    /** Play was pressed. True when that is for the computer; [here] then plays on the phone if there is no reaching it. */
    fun play(here: () -> Unit): Boolean {
        if (!there.picked) return false
        // Pressed again while it connects, it still starts once.
        if (pressed?.isActive != true) pressed = scope.launch { if (reach()) there.goOn() else here() }
        return true
    }

    /** Pause was pressed: what has not started yet doesn't. */
    fun pause() {
        pressed?.cancel()
    }

    /** Whether what is asked for now plays on the computer. False with none picked, or once it can't be reached. */
    suspend fun reach(): Boolean {
        if (!there.picked) return false
        hold()
        return there.reach()
    }

    /** After [reach]: plays [found] there. */
    fun play(found: CarFound) {
        pressed?.cancel()
        there.play(found)
    }

    /** After [reach]: "play some music". False when there is nothing to go on with. */
    fun goOn(): Boolean = there.goOn()

    private fun hold() {
        holding?.cancel()
        holds = true
        holding = scope.launch {
            delay(holdMs)
            holds = false
        }
    }

    private companion object {
        /** Long enough to connect, to fetch a song's radio and to hear that it plays. */
        const val HOLD_MS = 15_000L
    }
}

/** The computer picked in "Play on". In a jam none is: everyone's phone follows the room. */
internal class PickedComputer(private val services: YtmServices, scope: CoroutineScope) : PlaysInstead {
    private val link get() = services.link
    private val player = RemotePlayer(services, scope)

    override val picked: Boolean get() = player.on && !services.jam.active

    override suspend fun reach(): Boolean = link.reach()

    override fun goOn(): Boolean {
        val has = link.now.value.chosen?.remote?.playing?.state?.track != null
        val mine = if (has) null else link.host?.queue()
        if (mine != null) link.give(LinkQueues.toComputer(mine, playing = true)) else if (has) link.ask(LinkCmd.Play)
        return has || mine != null
    }

    override fun play(found: CarFound) {
        val song = found.tracks.getOrNull(found.index) ?: return
        if (found.radio) return player.play(song, 0)
        val hidden = services.hidden.state.value
        val from = if (found.whole) found.tracks.indexOfFirst { !hidden.hides(it) }.coerceAtLeast(0) else found.index
        player.play(found.tracks, from, found.source, 0)
    }
}
