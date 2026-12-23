package io.github.grapedjuice.ytmrs.player

import io.github.grapedjuice.ytmrs.innertube.Track
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Songs remembered with a sound of their own ([SoundLayers]): puts it in the settings the player
 * and the controls read ([PlaybackPrefs], [SoundPrefs]) when one plays, and the usual sound back
 * after it. Meanwhile those settings are heard but not saved: the usual ones are.
 *
 * Everything runs on the main thread, but for the file.
 */
class SoundMemory(private val playback: PlaybackPrefs, private val sound: SoundPrefs, dir: () -> File) {
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val path = { File(dir(), "song_sounds.json") }
    private val file = JsonFile(path)
    private val layers = SoundLayers()
    private var ready = false
    private var playing: String? = null

    /** A sound is being put in, one setting after another: what they are meanwhile is nobody's. */
    private var putting = false

    /** What the speed sheet was at before a one-tap sound. */
    private var before: TempoSound? = null
    private val _songs = MutableStateFlow<List<SongSound>>(emptyList())

    /** The remembered songs, the one saved longest ago first. */
    val songs: StateFlow<List<SongSound>> = _songs.asStateFlow()
    private val _own = MutableStateFlow(false)

    /** The song that plays has a sound of its own. */
    val own: StateFlow<Boolean> = _own.asStateFlow()

    init {
        scope.launch {
            playback.loaded.await()
            sound.loaded.await()
            val saved = withContext(disk) { read() }
            layers.usual = now()
            layers.songs = saved
            _songs.value = saved
            layers.play(playing)
            ready = true
            settle()
            launch {
                // A slider being dragged is written once it rests.
                _songs.drop(1).collectLatest { list ->
                    delay(SAVE_MS)
                    withContext(disk) { if (list.isEmpty()) file.delete() else file.write(SongSounds.encode(list)) }
                }
            }
            merge(playback.eqOn, playback.eqGains, playback.speed, playback.keepPitch, playback.transpose, sound.reverb, sound.room).collect { if (!putting) note() }
        }
    }

    private fun read(): List<SongSound> {
        val f = path()
        val v = file.read()
        // Not to be read: kept aside, as the next save would overwrite it.
        if (v == null && f.exists()) f.renameTo(File(f.parentFile, f.name + ".bad"))
        return SongSounds.decode(v)
    }

    private fun now() = SoundSet(
        EqSound(playback.eqOn.value, playback.eqGains.value),
        TempoSound(playback.speed.value, playback.keepPitch.value, playback.transpose.value, sound.reverb.value, sound.room.value),
    )

    /** Takes in what the controls were changed to. */
    private fun note() {
        layers.change(now())
        _songs.value = layers.songs
    }

    /** Puts in the sound that belongs in now, and says so. */
    private fun settle() {
        val own = layers.own != null
        // Before the sound goes in, so that it is not saved as the usual one.
        if (own) saving(false)
        val live = layers.live
        if (live != now()) put(live)
        if (!own) saving(true)
        // What was there before was another sound's.
        if (own != _own.value) before = null
        _own.value = own
        _songs.value = layers.songs
    }

    private fun put(to: SoundSet) {
        putting = true
        playback.put(to.eq, to.tempo)
        sound.put(to.tempo)
        putting = false
    }

    private fun saving(on: Boolean) {
        playback.saving = on
        sound.saving = on
    }

    /** Song [id] plays now. */
    fun play(id: String?) {
        playing = id
        if (!ready) return
        // First, as the last change may have come just before the song did.
        note()
        layers.play(id)
        settle()
    }

    /** "Remember for this song" switched on, for [track], which plays; [tempoInUse]: the speed and effects are heard now. */
    fun remember(track: Track, tempoInUse: Boolean) {
        if (!ready || track.id != layers.song) return
        note()
        layers.remember(track.title, track.artists.joinToString(", ") { it.name }, tempoInUse)
        settle()
        saveUsual()
    }

    /** Forgets the songs [ids]: what they were, for [putBack]. */
    fun forget(ids: Set<String>): List<IndexedValue<SongSound>> {
        note()
        return layers.forget(ids).also { settle() }
    }

    fun putBack(gone: List<IndexedValue<SongSound>>) {
        note()
        layers.putBack(gone)
        settle()
    }

    /** The speed sheet's one-tap sounds: puts [q] in or, when it is in, what was there before it. Not saved, like the speed. */
    fun quick(q: QuickSound) {
        val now = now()
        val tempo = if (q.isIn(now.tempo)) {
            before ?: TempoSound(keepPitch = playback.savedKeepPitch, room = now.tempo.room)
        } else {
            if (QuickSound.of(now.tempo) == null) before = now.tempo
            q.over(now.tempo)
        }
        put(now.copy(tempo = tempo))
        if (ready) note()
    }

    /** The speed, the transpose and the reverb back to normal. */
    fun normal() {
        before = null
        val now = now()
        put(now.copy(tempo = TempoSound(keepPitch = playback.savedKeepPitch, room = now.tempo.room)))
        if (ready) note()
    }

    /** The sound of songs without one of their own, whatever is in now. */
    val usual: SoundSet get() = if (ready) layers.also { it.change(now()) }.usual else now()

    /** Sets the usual equalizer from elsewhere (another device's), whatever is in now. */
    fun setUsualEq(eq: EqSound) {
        if (!ready) return
        note()
        layers.usual = layers.usual.copy(eq = eq)
        settle()
        saveUsual()
    }

    private fun saveUsual() {
        val tempo = layers.usual.tempo
        // A one-tap sound's pitch and room are for now, not the settings'.
        val quick = QuickSound.of(tempo) != null
        playback.saveUsual(layers.usual.eq, if (quick) null else tempo.keepPitch)
        if (!quick) sound.saveUsual(tempo.room)
    }

    private companion object {
        const val SAVE_MS = 800L
    }
}
