package io.github.grapedjuice.ytmrs.player.transfer

import io.github.grapedjuice.ytmrs.innertube.ApiError
import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.Track
import kotlin.test.assertFalse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun track(id: String, title: String, artist: String) = Track(id, title, listOf(Link(artist)), duration = 200)

/** Finds what shares the first four letters with the query, the very title first. */
private class FakeSearch(private val all: List<Track>) : SongSearch {
    override var signedIn = false
    var fail: IOException? = null
    val gone = HashSet<String>()
    val asked = ArrayList<String>()
    val idRequests = ArrayList<List<String>>()

    override suspend fun songs(query: String, asAccount: Boolean): List<Track> {
        asked += query
        fail?.let { throw it }
        return all.filter { !it.video && query.contains(it.title.take(4), ignoreCase = true) }.sortedByDescending { query.startsWith(it.title + " ") }
    }

    override suspend fun videos(query: String): List<Track> = all.filter { it.video && query.contains(it.title.take(4), ignoreCase = true) }

    override suspend fun byId(ids: List<String>): List<Track> {
        idRequests += ids
        if (ids.any { it in gone }) throw ApiError(404, "not found")
        return ids.mapNotNull { id -> all.firstOrNull { it.id == id } }
    }
}

private class FakeMaker : PlaylistMaker {
    override var account: String? = null
    val made = LinkedHashMap<String, MutableList<String>>()
    val names = ArrayList<String>()
    var createFails: IOException? = null
    var addFails = 0

    /** Set: a new playlist is asked for ([asking]), and made once this is complete. */
    var slow: CompletableDeferred<Unit>? = null
    val asking = MutableStateFlow(0)

    override suspend fun create(name: String, ids: List<String>): String {
        asking.value++
        slow?.await()
        createFails?.let { throw it }
        names += name
        return "PL${made.size}".also { made[it] = ids.toMutableList() }
    }

    override suspend fun add(id: String, ids: List<String>) {
        if (addFails-- > 0) throw IOException("cut off")
        val l = made.getValue(id)
        l += ids.filter { it !in l }
    }

    override suspend fun onPhone(name: String, tracks: List<Track>): String {
        names += name
        return "local-${made.size}".also { id -> made[id] = tracks.mapTo(ArrayList()) { it.id } }
    }
}

class ImporterTest {
    @get:Rule val tmp = TemporaryFolder()

    private val awake = MutableStateFlow(true)

    private fun file() = File(tmp.root, "import.jsonl")

    private fun lists(vararg songs: WantedSong) = ReadLists(listOf(WantedList("Mine", songs.toList())))

    /** Runs [test] with an importer whose own thread is this one. */
    private fun with(search: FakeSearch, maker: FakeMaker, read: ReadLists, test: suspend (Importer) -> Unit) = runBlocking {
        val own = Job(coroutineContext.job)
        val importer = Importer({ file() }, search, { read }, maker, awake, CoroutineScope(coroutineContext + own), Pace(0, { 0 }, {}))
        withTimeout(20_000) { test(importer) }
        own.cancel()
    }

    private suspend fun Importer.at(step: ImportStep) = state.first { it.step == step && !it.running }

    private val one = track("1", "Alpha", "Ann")
    private val two = track("2", "Bravo", "Bo")

    @Test
    fun aLinkFromOutsideLeavesAnImportAlone() {
        with(FakeSearch(listOf(one)), FakeMaker(), lists(WantedSong("Alpha", listOf("Ann")))) { i ->
            i.offerLink("x")
            i.at(ImportStep.Choosing)
            i.tick(0)
            i.state.first { !it.lists.single().chosen }
            // Read again, the playlist would be chosen again.
            i.offerLink("y")
            repeat(20) { yield() }
            assertFalse(i.state.value.lists.single().chosen)
        }
    }

    @Test
    fun sureSongsGoStraightIntoAPlaylist() {
        val search = FakeSearch(listOf(one, two))
        val maker = FakeMaker()
        with(search, maker, lists(WantedSong("Alpha", listOf("Ann")), WantedSong("Bravo", listOf("Bo")), WantedSong("Alpha", listOf("Ann")))) { i ->
            i.readLink("x")
            assertEquals(ImportTo.Phone, i.at(ImportStep.Choosing).to)
            i.start()
            val s = i.at(ImportStep.Done)
            assertEquals(2, s.found)
            assertEquals(listOf("local-0"), s.lists.single().made)
        }
        assertEquals(listOf("1", "2"), maker.made.values.single())
        // One song twice in the list is one search.
        assertEquals(2, search.asked.size)
    }

    @Test
    fun doubtfulSongsWaitForAnAnswer() {
        val other = track("9", "Alphabet", "Somebody")
        val video = Track("v", "Alpha live", listOf(Link("Ann")), video = true)
        val maker = FakeMaker()
        with(FakeSearch(listOf(other, two, video)), maker, lists(WantedSong("Alpha", listOf("Ann")), WantedSong("Bravo", listOf("Bo")), WantedSong("Zulu", listOf("Zed")))) { i ->
            i.readLink("x")
            i.at(ImportStep.Choosing)
            i.start()
            val s = i.at(ImportStep.Review)
            assertEquals(listOf("Alpha"), s.doubtful.map { it.song.title })
            assertEquals(listOf("9" to false, "v" to true), s.doubtful.single().answer.candidates.map { it.track.id to it.video })
            assertEquals(listOf("Zulu"), s.missing.map { it.title })
            i.decide(s.doubtful.single().place, Decision.Use(video))
            i.state.first { it.found == 2 }
            i.save()
            i.at(ImportStep.Done)
        }
        assertEquals(listOf("v", "2"), maker.made.values.single())
    }

    @Test
    fun songsWithIdsNeedNoSearchAndOneGoneDoesNotSinkTheRest() {
        val search = FakeSearch(listOf(one, two, track("3", "Charlie", "Cy"))).apply { gone += "x" }
        val maker = FakeMaker()
        with(search, maker, lists(WantedSong("Alpha", videoId = "1"), WantedSong("Bravo", listOf("Bo"), videoId = "x"), WantedSong("", videoId = "3"))) { i ->
            i.readLink("x")
            i.at(ImportStep.Choosing)
            i.start()
            i.at(ImportStep.Done)
        }
        assertEquals(listOf("1", "2", "3"), maker.made.values.single())
        assertEquals(listOf("Bravo Bo"), search.asked)
    }

    @Test
    fun stopsWhenNothingGetsThroughAndGoesOnFromTheFile() {
        val songs = (0 until 12).map { WantedSong("Song$it", listOf("Ann")) }
        val search = FakeSearch((0 until 12).map { track("$it", "Song$it", "Ann") })
        val maker = FakeMaker()
        with(search, maker, lists(*songs.toTypedArray())) { i ->
            i.readLink("x")
            i.at(ImportStep.Choosing)
            search.fail = IOException("offline")
            i.start()
            assertEquals(ImportProblem.Offline, i.at(ImportStep.Searching).problem)
        }
        search.fail = null
        with(search, maker, lists()) { i ->
            i.load()
            assertEquals(12, i.at(ImportStep.Done).found)
        }
        assertEquals((0 until 12).map { "$it" }, maker.made.values.single())
    }

    @Test
    fun onTheAccountInBatchesOnceEach() {
        val songs = (100 until 550).map { track("$it", "Song$it", "Ann") }
        val maker = FakeMaker().apply { account = "me"; addFails = 1 }
        with(FakeSearch(songs), maker, lists(*songs.map { WantedSong(it.title, videoId = it.id) }.toTypedArray())) { i ->
            i.readLink("x")
            assertEquals(ImportTo.Account, i.at(ImportStep.Choosing).to)
            i.start()
            assertEquals(450, i.at(ImportStep.Done).lists.single().found)
        }
        assertEquals(songs.map { it.id }, maker.made.values.single())
    }

    @Test
    fun aPlaylistThatWasNotMadeIsNotTriedTwiceByItself() {
        val maker = FakeMaker().apply { account = "me"; createFails = IOException("no answer") }
        with(FakeSearch(listOf(one)), maker, lists(WantedSong("Alpha", listOf("Ann")))) { i ->
            i.readLink("x")
            i.at(ImportStep.Choosing)
            i.start()
            assertEquals(ImportProblem.NotSaved, i.at(ImportStep.Saving).problem)
            // Another account since: only when the listener goes on.
            maker.createFails = null
            maker.account = "other"
            i.goOn()
            i.at(ImportStep.Done)
        }
        assertEquals(1, maker.made.size)
    }

    /** Pressed while the first of two playlists is being made. */
    private fun whileSaving(maker: FakeMaker, test: suspend (Importer, CompletableDeferred<Unit>) -> Unit) {
        val answer = CompletableDeferred<Unit>()
        maker.account = "me"
        maker.slow = answer
        val read = ReadLists(listOf(WantedList("A", listOf(WantedSong("Alpha", listOf("Ann")))), WantedList("B", listOf(WantedSong("Bravo", listOf("Bo"))))))
        with(FakeSearch(listOf(one, two)), maker, read) { i ->
            i.readLink("x")
            i.at(ImportStep.Choosing)
            i.start()
            maker.asking.first { it == 1 }
            test(i, answer)
        }
    }

    @Test
    fun aPlaylistBeingMadeAtAPauseIsNotMadeAgain() {
        val maker = FakeMaker()
        whileSaving(maker) { i, answer ->
            i.pause()
            i.at(ImportStep.Saving)
            // Before the answer is there: it waits for it.
            i.goOn()
            repeat(20) { yield() }
            assertEquals(1, maker.asking.value)
            answer.complete(Unit)
            assertEquals(listOf(listOf("PL0"), listOf("PL1")), i.at(ImportStep.Done).lists.map { it.made })
        }
        assertEquals(listOf("A", "B"), maker.names)
    }

    @Test
    fun noOtherPlaylistIsMadeAfterAPause() {
        val maker = FakeMaker()
        whileSaving(maker) { i, answer ->
            i.pause()
            i.at(ImportStep.Saving)
            answer.complete(Unit)
            assertEquals(listOf("PL0"), i.state.first { it.lists[0].made.isNotEmpty() }.lists[0].made)
            repeat(20) { yield() }
            assertEquals(listOf("A"), maker.names)
        }
        assertTrue(assertNotNull(ImportRun.resume(file())).held)
    }

    @Test
    fun anImportEndedWhileAPlaylistIsMadeLeavesNothingBehind() {
        val maker = FakeMaker()
        whileSaving(maker) { i, answer ->
            i.drop()
            i.at(ImportStep.None)
            answer.complete(Unit)
            repeat(20) { yield() }
            assertEquals(ImportState(), i.state.value)
            assertFalse(file().exists())
        }
        assertEquals(listOf("A"), maker.names)
    }

    @Test
    fun aLineCutShortCostsOneAnswer() {
        val run = ImportRun.begin(file(), lists(WantedSong("Alpha"), WantedSong("Bravo")))
        run.choose(setOf(0), ImportTo.Account, "me")
        run.enter(ImportStep.Searching)
        run.answered(0, Answer(Match(one, sure = true)))
        run.answered(1, Answer(Match(two, sure = false), listOf(Candidate(two, false), Candidate(one, true)), checked = true, decision = Decision.LeaveOut))
        run.saved(0, "PL1", 1)
        run.hold(true)
        val again = assertNotNull(ImportRun.resume(file()))
        assertEquals(run.songs, again.songs)
        assertEquals(setOf(0), again.chosen)
        assertEquals("me", again.account)
        assertEquals(ImportStep.Searching, again.step)
        assertEquals(run.answer(1), again.answer(1))
        assertEquals(listOf("PL1"), again.made(0))
        assertTrue(again.held)

        val text = file().readText()
        file().writeText(text.dropLast(12))
        val cut = assertNotNull(ImportRun.resume(file()))
        assertEquals(false, cut.held)
        cut.answered(1, Answer(Match(two, sure = true)))
        assertEquals(true, assertNotNull(ImportRun.resume(file())).answer(1)?.sure)
        file().writeText(text.take(20))
        assertNull(ImportRun.resume(file()))
    }

    @Test
    fun aRefusalMakesEveryoneWaitLongerEachTime() = runBlocking {
        var clock = 0L
        val waits = ArrayList<Long>()
        val pace = Pace(100, { clock }, { waits += it; clock += it })
        pace.turn { }
        pace.turn { }
        repeat(2) { runCatching { pace.turn { throw ApiError(429, "slow down") } } }
        pace.turn { }
        pace.turn { }
        assertEquals(listOf(100L, 100L, 10_000L, 20_000L, 100L), waits)
    }
}
