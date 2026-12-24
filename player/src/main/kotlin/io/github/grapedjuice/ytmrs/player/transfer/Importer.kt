package io.github.grapedjuice.ytmrs.player.transfer

import io.github.grapedjuice.ytmrs.innertube.ApiError
import io.github.grapedjuice.ytmrs.innertube.NotSignedIn
import io.github.grapedjuice.ytmrs.innertube.Revoked
import io.github.grapedjuice.ytmrs.innertube.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream

/** Where imported playlists are made. */
interface PlaylistMaker {
    /** Which account is signed in, null when none is. */
    val account: String?

    /** A private playlist on the account with these songs in it: its id. */
    suspend fun create(name: String, ids: List<String>): String

    /** Adds songs to one, leaving out those it has. */
    suspend fun add(id: String, ids: List<String>)

    /** A playlist on the phone: its id. */
    suspend fun onPhone(name: String, tracks: List<Track>): String
}

/** One list of the import, as it is shown. [made] are the playlists it became. */
data class ListInfo(val name: String, val songs: Int, val whole: Boolean, val chosen: Boolean, val found: Int, val made: List<String>)

/** A song the listener has to look at. */
data class Doubt(val place: Int, val song: WantedSong, val answer: Answer)

/** The import, as it is shown. */
data class ImportState(
    val step: ImportStep = ImportStep.None,
    /** Something is being done now; else it waits for the listener. */
    val running: Boolean = false,
    /** Why it stopped, if something went wrong. */
    val problem: ImportProblem? = null,
    val lists: List<ListInfo> = emptyList(),
    val to: ImportTo = ImportTo.Phone,
    /** How far the step is. */
    val done: Int = 0,
    val total: Int = 0,
    /** Songs that go in a playlist so far, and those looked for in all. */
    val found: Int = 0,
    val songs: Int = 0,
    val doubtful: List<Doubt> = emptyList(),
    /** Songs nothing at all was found for. */
    val missing: List<WantedSong> = emptyList(),
    val skipped: Int = 0,
    /** Songs the source has that could not be read; [SpotifyPlaylist.UNKNOWN] when nobody knows how many. */
    val unread: Int = 0,
)

/**
 * Brings playlists in from other services: reads them, finds their songs on YouTube Music, has
 * the listener look at the doubtful ones, and makes the playlists. One at a time, kept in a file
 * ([ImportRun]) so that it can be gone on with after a stop.
 *
 * [scope] must run one thing at a time: all of this one's state is only touched there. Searching
 * waits while [awake] is false.
 */
class Importer(
    private val file: () -> File,
    private val search: SongSearch,
    private val spotify: suspend (String) -> ReadLists,
    private val maker: PlaylistMaker,
    private val awake: Flow<Boolean>,
    private val scope: CoroutineScope,
    private val pace: Pace = Pace(),
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val finder = SongFinder(search, pace)
    private val place by lazy(file)
    private var run: ImportRun? = null
    private var job: Job? = null
    private var looked = false
    private var problem: ImportProblem? = null
    private var shownMs = 0L

    private val _state = MutableStateFlow(ImportState())
    val state: StateFlow<ImportState> = _state.asStateFlow()

    private val _stops = MutableSharedFlow<ImportState>(extraBufferCapacity = 4)

    /** Each time it needs the listener again: songs to look at, done, or something went wrong. */
    val stops: SharedFlow<ImportState> = _stops.asSharedFlow()

    /** Picks up an import that was cut off, the first time it is asked; one the listener stopped waits for them. */
    fun load() {
        scope.launch {
            if (looked) return@launch
            looked = true
            if (run != null || job?.isActive == true) return@launch
            val r = ImportRun.resume(place)
            run = r
            if (r != null && !r.held) work() else show()
        }
    }

    /** Reads a file. Both [name] and [open] are called off the main thread. */
    fun readFile(name: () -> String, open: () -> InputStream) = read { withContext(Dispatchers.IO) { open().use { ImportFile.read(it, name()) } } }

    /** Reads the Spotify playlist [link] goes to. */
    fun readLink(link: String) = read { spotify(link) }

    /** The same for a link from outside the import page: not when an import is there to go on with. */
    fun offerLink(link: String) {
        load()
        // After what that finds: one thing at a time here.
        scope.launch { if (run.let { it == null || it.step == ImportStep.Done }) readLink(link) }
    }

    private fun read(what: suspend () -> ReadLists) {
        scope.launch {
            looked = true
            ended()
            if (job?.isActive == true) return@launch
            problem = null
            _state.value = ImportState(ImportStep.Reading, running = true)
            job = scope.launch {
                try {
                    val read = what()
                    if (read.lists.sumOf { it.songs.size } == 0) throw ImportError(ImportProblem.NoSongs)
                    run = ImportRun.begin(place, read)
                    // One playlist needs no choice; a whole library is not what most people mean.
                    val lists = read.lists.indices.filter { read.lists.size == 1 || !read.lists[it].whole }.toSet()
                    run?.choose(lists, if (maker.account != null) ImportTo.Account else ImportTo.Phone, maker.account)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problem = (e as? ImportError)?.problem ?: ImportProblem.Unreadable
                } catch (e: OutOfMemoryError) {
                    problem = ImportProblem.TooBig
                }
                job = null
                show()
            }
        }
    }

    /** Ticks or unticks the list at [list]. */
    fun tick(list: Int) = change { r ->
        if (r.step == ImportStep.Choosing) r.choose(if (list in r.chosen) r.chosen - list else r.chosen + list, r.to, r.account)
    }

    /** Where the playlists go: until the first one is made. */
    fun put(to: ImportTo) = change { r -> if (r.step != ImportStep.Done && r.chosen.all { r.made(it).isEmpty() }) r.choose(r.chosen, to, maker.account) }

    /** The choice is made: looks for the songs. */
    fun start() = change { r ->
        if (r.step != ImportStep.Choosing || r.chosen.isEmpty()) return@change
        // Who is signed in now, which may have changed since the file was read.
        if (r.to == ImportTo.Account && maker.account == null) r.choose(r.chosen, ImportTo.Phone, null) else r.choose(r.chosen, r.to, maker.account)
        r.enter(ImportStep.Searching)
        work()
    }

    /** What the doubtful song at [place] is; null: not decided after all. */
    fun decide(place: Int, decision: Decision?) = change { r -> r.answer(place)?.let { r.answered(place, it.copy(decision = decision)) } }

    /** Takes the likeliest result for every song nothing was decided about. */
    fun useLikeliest() = change { r ->
        for (i in r.wanted) {
            val a = r.answer(i) ?: continue
            if (!a.sure && a.decision == null && a.match != null) r.answered(i, a.copy(decision = Decision.Use(a.match.track)))
        }
    }

    /** The doubtful songs are looked at: makes the playlists. What was not decided is left out. */
    fun save() = change { r ->
        if (r.step != ImportStep.Review) return@change
        r.enter(ImportStep.Saving)
        work()
    }

    /** Goes on after a stop. With another account signed in by now, it goes there, unless a part is on the first one already. */
    fun goOn() {
        scope.launch {
            ended()
            run?.let { r ->
                val a = maker.account
                if (r.to == ImportTo.Account && a != null && a != r.account && r.chosen.all { r.made(it).isEmpty() }) r.choose(r.chosen, r.to, a)
                r.hold(false)
                work()
            }
            show()
        }
    }

    /** Stops for now; [goOn] takes it up again. */
    fun pause() {
        scope.launch {
            val r = run ?: return@launch
            r.hold(true)
            val ending = job
            ending?.cancel()
            show()
            ending?.join()
            if (job === ending) job = null
            show()
        }
    }

    /** Ends the import: what was found is forgotten, playlists already made stay. */
    fun drop() {
        scope.launch {
            val ending = job.takeIf { run?.step == ImportStep.Saving }
            job?.cancel()
            run = null
            problem = null
            show()
            // One being made notes itself in the file, which goes after that.
            ending?.join()
            job = null
            place.delete()
        }
    }

    /** Waits for what was told to stop: a playlist being made just then is made first, and noted, so that it is not made again. */
    private suspend fun ended() {
        job?.takeIf { it.isCancelled }?.join()
    }

    private fun change(what: (ImportRun) -> Unit) {
        scope.launch {
            run?.let(what)
            show()
        }
    }

    /** Does what the import's step asks for, until it needs the listener. */
    private fun work() {
        val r = run ?: return show()
        if (job?.isActive == true) return
        if (r.step != ImportStep.Searching && r.step != ImportStep.Checking && r.step != ImportStep.Saving) return show()
        problem = null
        job = scope.launch {
            try {
                if (r.step == ImportStep.Searching) {
                    look(r)
                    r.enter(ImportStep.Checking)
                }
                if (r.step == ImportStep.Checking) {
                    check(r)
                    // Nothing to look at: straight on.
                    r.enter(if (r.wanted.any { undecided(r.answer(it)) }) ImportStep.Review else ImportStep.Saving)
                }
                if (r.step == ImportStep.Saving) {
                    make(r)
                    r.enter(ImportStep.Done)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Ended meanwhile: nobody waits for it.
                if (run !== r) throw CancellationException("dropped", e)
                problem = why(e)
            }
            job = null
            show()
            if (problem != null || r.step == ImportStep.Review || r.step == ImportStep.Done) _stops.tryEmit(_state.value)
        }
        show()
    }

    /** Something came up for the song, but not surely the song. */
    private fun undecided(a: Answer?): Boolean = a != null && !a.sure && a.decision == null && (a.match != null || a.candidates.isNotEmpty())

    private fun why(e: Exception): ImportProblem = when {
        e is ImportError -> e.problem
        e is NotSignedIn || e is Revoked || (e is ApiError && e.status == 401) -> ImportProblem.Account
        e is ApiError && (e.status == 403 || e.status == 429) -> ImportProblem.Refused
        else -> ImportProblem.Offline
    }

    // ------------------------------------------------------------------ searching

    private suspend fun look(r: ImportRun) {
        byId(r)
        for (pass in 0 until PASSES) {
            val left = r.wanted.filter { r.answer(it) == null }
            if (left.isEmpty()) return
            // What failed is tried again once the rest is through.
            if (pass > 0) delay(PASS_GAP_MS * pass)
            each(left) { i -> r.answered(i, if (r.songs[i].title.isEmpty()) Answer(null, checked = true) else Answer(finder.find(r.songs[i]))) }
        }
        if (r.wanted.any { r.answer(it) == null }) throw ImportError(ImportProblem.Offline)
    }

    /** Songs the list has the ids of are asked for as they are; one that is gone is searched for by its name. */
    private suspend fun byId(r: ImportRun) {
        val left = r.wanted.filter { r.answer(it) == null && r.songs[it].videoId != null }
        for (part in left.chunked(IDS)) {
            awake.first { it }
            val found = named(part.mapNotNull { r.songs[it].videoId }.distinct()).associateBy { it.id }
            for (i in part) r.songs[i].videoId?.let { found[it] }?.let { r.answered(i, Answer(Match(it, sure = true))) }
            show()
        }
    }

    /** One song that is gone has YouTube Music turn the whole request down: then each half is asked for by itself. */
    private suspend fun named(ids: List<String>): List<Track> = try {
        pace.turn { search.byId(ids) }
    } catch (e: ApiError) {
        when {
            e.status == 403 || e.status == 429 || e.status >= 500 -> throw e
            e.status != 404 || ids.size == 1 -> emptyList()
            else -> ids.chunked((ids.size + 1) / 2).flatMap { named(it) }
        }
    }

    /** Looks again for what is not surely found, among videos too. A search that fails leaves what there is. */
    private suspend fun check(r: ImportRun) {
        val left = r.wanted.filter { i -> r.answer(i).let { it != null && !it.sure && !it.checked && it.decision == null } }
        each(left) { i ->
            val song = r.songs[i]
            val before = r.answer(i)?.match
            val found = finder.candidates(song)
            val again = ImportMatch.best(found.filter { !it.video }.map { it.track }, song)
            // Results differ from one search to the next: the second often has the very song, or a likelier one.
            val best = if (again != null && (again.sure || before == null || ImportMatch.score(again.track, song) > ImportMatch.score(before.track, song))) again else before
            val offered = if (best == null || found.any { it.track.id == best.track.id }) found else listOf(Candidate(best.track, false)) + found
            r.answered(i, Answer(best, if (best?.sure == true) emptyList() else offered, checked = true))
        }
    }

    /** Does [what] for each of [places], a few at a time. Stops when nothing gets through any more. */
    private suspend fun each(places: List<Int>, what: suspend (Int) -> Unit) {
        val waiting = ArrayDeque(places)
        var failed = 0
        var last: Exception? = null
        coroutineScope {
            repeat(AT_ONCE) {
                launch {
                    while (true) {
                        awake.first { it }
                        val i = waiting.removeFirstOrNull() ?: break
                        try {
                            what(i)
                            failed = 0
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            last = e
                            if (++failed >= GIVE_UP) waiting.clear()
                        }
                        show(often = true)
                    }
                }
            }
        }
        if (failed >= GIVE_UP) throw last ?: IOException("no answer")
    }

    // ------------------------------------------------------------------ making the playlists

    private suspend fun make(r: ImportRun) {
        // The rest would go to another account than the part done.
        if (r.to == ImportTo.Account && maker.account != r.account) throw ImportError(ImportProblem.Account)
        for (l in r.chosen.sorted()) {
            val parts = r.found(l).chunked(MAX_SONGS)
            parts.forEachIndexed { n, part ->
                val before = n * MAX_SONGS
                val name = r.lists[l].name.let { if (parts.size > 1) "$it (${n + 1})" else it }
                if (r.to == ImportTo.Phone) {
                    if (r.made(l).size <= n) wholly { r.saved(l, maker.onPhone(name, part), before + part.size) }
                } else {
                    onAccount(r, l, n, before, name, part.map { it.id })
                }
                show()
            }
        }
    }

    /** Makes one playlist and adds its songs a batch at a time, each noted: no second playlist is made after a stop, and no batch is lost. */
    private suspend fun onAccount(r: ImportRun, list: Int, n: Int, before: Int, name: String, ids: List<String>) {
        val id = r.made(list).getOrNull(n) ?: try {
            // Not tried twice: one that got no answer may have been made all the same.
            wholly { maker.create(name, ids.take(BATCH)).also { r.saved(list, it, before + minOf(BATCH, ids.size)) } }
        } catch (e: IOException) {
            throw if (e is NotSignedIn || e is Revoked || (e is ApiError && e.status == 401)) e else ImportError(ImportProblem.NotSaved, e)
        }
        while (true) {
            val done = r.added(list) - before
            if (done >= ids.size) return
            val batch = ids.drop(done).take(BATCH)
            var tries = 0
            while (true) {
                try {
                    // Songs it has already are left out, so a batch sent again does no harm.
                    maker.add(id, batch)
                    break
                } catch (e: IOException) {
                    if (++tries >= TRIES || e is NotSignedIn || e is Revoked || (e is ApiError && e.status == 401)) throw e
                    delay(1_000L * tries)
                }
            }
            r.saved(list, id, before + done + batch.size)
            show()
        }
    }

    /** Makes a playlist and notes it, both or neither: a stop comes before or after. */
    private suspend fun <T> wholly(make: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) { make() }
    }

    // ------------------------------------------------------------------ showing it

    /** Tells the screen how things are; with [often] a few times a second at most. */
    private fun show(often: Boolean = false) {
        val t = now()
        if (often && t - shownMs < SHOW_MS) return
        shownMs = t
        _state.value = shown()
    }

    private fun shown(): ImportState {
        val r = run ?: return ImportState(problem = problem)
        val wanted = r.wanted
        val answers = wanted.map { it to r.answer(it) }
        val searching = r.step == ImportStep.Searching
        val saving = r.step == ImportStep.Saving
        val lists = r.lists.mapIndexed { i, l -> ListInfo(l.name, l.songs.size, l.whole, i in r.chosen, if (searching || r.step == ImportStep.Choosing) 0 else r.found(i).size, r.made(i)) }
        // Only a finished look says that a song is doubtful, or that there is nothing for it.
        val open = if (searching || r.step == ImportStep.Choosing) emptyList() else answers.mapNotNull { (i, a) -> if (a == null || a.sure) null else Doubt(i, r.songs[i], a) }
        return ImportState(
            step = r.step,
            running = job?.isActive == true,
            problem = problem,
            lists = lists,
            to = r.to,
            done = when {
                searching -> answers.count { it.second != null }
                saving -> r.chosen.sumOf { r.added(it) }
                else -> answers.count { (_, a) -> a != null && (a.sure || a.checked) }
            },
            total = if (saving) lists.filter { it.chosen }.sumOf { it.found } else wanted.size,
            found = answers.count { (_, a) -> a?.track != null },
            songs = wanted.size,
            doubtful = open.filter { it.answer.candidates.isNotEmpty() || it.answer.match != null },
            missing = open.filter { it.answer.candidates.isEmpty() && it.answer.match == null }.map { it.song },
            skipped = r.skipped,
            unread = r.unread,
        )
    }

    private companion object {
        /** Songs looked for at once. The [Pace] keeps their searches apart all the same. */
        const val AT_ONCE = 3
        const val PASSES = 3
        const val PASS_GAP_MS = 3_000L

        /** This many failures one after another: there is no connection, or YouTube has had enough. */
        const val GIVE_UP = 8
        const val TRIES = 3

        /** Songs asked for by id in one request. */
        const val IDS = 50

        /** Songs sent to the account at once, and the most a playlist there holds. */
        const val BATCH = 200
        const val MAX_SONGS = 5000
        const val SHOW_MS = 200L
    }
}
