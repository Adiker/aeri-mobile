package io.github.grapedjuice.ytmrs.player

import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.TrackJson
import io.github.grapedjuice.ytmrs.innertube.scrobble.Credentials
import io.github.grapedjuice.ytmrs.innertube.scrobble.Stored
import io.github.grapedjuice.ytmrs.innertube.sources.UserSource
import kotlinx.serialization.json.JsonObject
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeSettings(vararg files: Pair<String, Map<String, Any>>) : SettingsFiles {
    val files = files.toMap().toMutableMap()
    override fun names() = files.keys.sorted()
    override fun read(name: String) = files[name].orEmpty()
    /** The settings file there is no room for. */
    var full: String? = null
    override fun write(name: String, values: Map<String, Any>) {
        if (name == full) throw IOException("No space left on device")
        files[name] = values
    }
}

private class FakeSecrets(vararg given: Pair<String, String>) : Credentials {
    val all = given.associate { it.first to it.second.toByteArray() }.toMutableMap()
    var unreadable = false
    override fun get(name: String): Stored<ByteArray> = if (unreadable) Stored.Unreadable else all[name]?.let { Stored.Found(it) } ?: Stored.None
    override fun set(name: String, secret: ByteArray): Boolean {
        all[name] = secret
        return true
    }

    override fun delete(name: String) {
        all.remove(name)
    }

    fun text(name: String) = all[name]?.let { String(it) }
}

/** One phone: its folder, its settings and its secrets. */
private class Phone(val home: File, val settings: FakeSettings, val secrets: FakeSecrets) {
    val store = BackupStore(home, settings, secrets, "1.2.3", now = { 5_000 })
    val log get() = ListenLog({ home })
    fun file(name: String) = File(home, name).takeIf { it.isFile }?.readText()
}

class BackupStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun song(id: String) = Track(id, "Song $id", listOf(Link("Artist", "UC1")))
    private fun play(id: String, at: Long) = Play(song(id), startedMs = at, utcOffsetMin = 60, heardMs = 60_000, lengthMs = 200_000, ended = PlayEnd.Done)
    private fun json(vararg ids: String) = TrackJson.write(TrackJson.encodeList(ids.map(::song)))

    private val open = UserSource("https://music.example", "Open", "a.open", enabled = true)
    private val secret = UserSource("https://box.example/s3cr3t-t0ken", "Box", "b.box", enabled = true, allowDownloads = true)

    private fun full(): Phone = Phone(
        tmp.newFolder(),
        FakeSettings(
            "playback" to mapOf("quality" to 2, "eqOn" to true, "gain" to 1.5f, "at" to 12L, "preset" to "Rock", "bands" to setOf("a", "b")),
            "queue" to mapOf("banned" to setOf("UC9")),
            "updates" to mapOf("found" to "x"),
            "casting" to mapOf("recent" to "192.168.1.50"),
            "WebViewChromiumPrefs" to mapOf("n" to 1),
            "lyrics" to mapOf("size" to 3, "apiKey" to "hush"),
        ),
        FakeSecrets("session" to """{"cookie":"SID=1"}""", "lastfm" to "me\nkey", "sources" to UserSource.write(listOf(open, secret)), "other" to "mine"),
    ).apply {
        File(home, "likes.json").writeText(json("l1", "l2"))
        File(home, "playlists.json").writeText("""[{"id":"local-1","name":"Mine","created":1,"updated":2,"tracks":[]}]""")
        File(home, "history.json").writeText(json("p2", "p1"))
        File(home, "play_counts.json").writeText("""{"p1":4,"p2":1}""")
        File(home, "recognized.json").writeText("""[{"title":"Heard","artist":"Somewhere"}]""")
        File(home, "queue.json").writeText("{}")
        File(home, "lyrics").mkdirs()
        File(home, "lyrics/abc_-1.json.gz").writeText("words")
        File(home, "themes").mkdirs()
        File(home, "themes/minimal.json").writeText("{}")
        File(home, "themes/minimal.json.part").writeText("{")
        log.finish(play("p1", 1_000))
        log.finish(play("p2", 2_000))
    }

    private fun empty() = Phone(tmp.newFolder(), FakeSettings(), FakeSecrets())

    private fun zip(phone: Phone, signIns: Boolean = false): ByteArray {
        val dir = tmp.newFolder()
        val given = phone.store.collect(dir, signIns)
        return ByteArrayOutputStream().also { BackupZip.write(dir, given, it) }.toByteArray()
    }

    private fun restore(bytes: ByteArray, to: Phone): BackupInfo {
        val dir = tmp.newFolder()
        val signIns = BackupZip.read(ByteArrayInputStream(bytes), dir)
        val info = to.store.check(dir, signIns)
        assertTrue(to.store.apply(dir, to.store.prepare(dir, signIns)))
        return info
    }

    private fun names(bytes: ByteArray): List<String> = ZipInputStream(ByteArrayInputStream(bytes)).use { z -> generateSequence { z.nextEntry }.map { it.name }.toList() }

    private fun problem(bytes: ByteArray): BackupProblem = assertFailsWith<BackupError> {
        val dir = tmp.newFolder()
        empty().store.check(dir, BackupZip.read(ByteArrayInputStream(bytes), dir))
    }.problem

    @Test
    fun everythingComesBackOnAnotherPhone() {
        val old = full()
        val new = empty()
        val info = restore(zip(old), new)
        assertEquals(BackupInfo(5_000, "1.2.3", signIns = false, plays = 2, liked = 2, playlists = 1, withoutAddress = listOf("Box"), addsSources = listOf("music.example")), info)
        assertEquals(old.settings.files["playback"], new.settings.files["playback"])
        assertEquals(old.settings.files["queue"], new.settings.files["queue"])
        assertEquals(old.log.read().plays, new.log.read().plays)
        for (f in listOf("likes.json", "playlists.json", "history.json", "play_counts.json", "recognized.json")) assertEquals(TrackJson.read(old.file(f)!!), TrackJson.read(new.file(f)!!), f)
        assertEquals("words", new.file("lyrics/abc_-1.json.gz"))
        assertEquals("{}", new.file("themes/minimal.json"))
        assertNull(new.file("themes/minimal.json.part"))
        // What belongs to the phone stays with it.
        assertNull(new.settings.files["updates"])
        assertNull(new.settings.files["casting"])
        assertNull(new.settings.files["WebViewChromiumPrefs"])
        assertNull(new.file("queue.json"))
    }

    @Test
    fun signInsAndPrivateAddressesOnlyGoWhenAskedFor() {
        val plain = zip(full())
        // Read as text, entry by entry: nothing private is in any of them.
        ZipInputStream(ByteArrayInputStream(plain)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val text = String(z.readBytes())
                for (s in listOf("s3cr3t", "SID=1", "hush", "me\\nkey")) assertFalse(s in text, "${e.name} has $s")
            }
        }
        val without = empty()
        restore(plain, without)
        assertNull(without.secrets.text("session"))
        assertEquals(listOf(open), UserSource.read(without.secrets.all["sources"]!!))

        val with = empty()
        val info = restore(zip(full(), signIns = true), with)
        assertTrue(info.signIns)
        assertEquals(emptyList(), info.withoutAddress)
        // Named before anything is restored, by host alone.
        assertEquals(listOf("music.example", "box.example"), info.addsSources)
        assertEquals("""{"cookie":"SID=1"}""", with.secrets.text("session"))
        assertEquals("me\nkey", with.secrets.text("lastfm"))
        assertEquals(listOf(open, secret), UserSource.read(with.secrets.all["sources"]!!))
        // A secret that no backup takes along.
        assertNull(with.secrets.text("other"))
    }

    @Test
    fun aRestoreKeepsWhatThisPhoneKnowsBetter() {
        val bytes = zip(full())
        val here = Phone(tmp.newFolder(), FakeSettings("lyrics" to mapOf("size" to "three", "token" to "mine"), "playback" to mapOf("preset" to 7), "sound" to mapOf("new" to true)), FakeSecrets("session" to "me", "sources" to UserSource.write(listOf(secret))))
        here.log.finish(play("p2", 2_000))
        here.log.finish(play("p3", 9_000))
        File(here.home, "history.json").writeText(json("p3", "p2"))
        File(here.home, "play_counts.json").writeText("""{"p2":7,"p3":1}""")
        // The source this phone has already isn't added.
        assertEquals(listOf("music.example"), restore(bytes, here).addsSources)
        // Plays are joined, each once.
        assertEquals(listOf("p1", "p2", "p3"), here.log.read().plays.map { it.song.id })
        assertEquals(listOf("p3", "p2", "p1"), TrackJson.decodeList(TrackJson.read(here.file("history.json")!!)).map { it.id })
        assertEquals("""{"p1":4,"p2":7,"p3":1}""", TrackJson.write(JsonObject((TrackJson.read(here.file("play_counts.json")!!) as JsonObject).toSortedMap())))
        // The sign-in here stays, and a source known here gets its address from here.
        assertEquals("me", here.secrets.text("session"))
        assertEquals(listOf(open, secret), UserSource.read(here.secrets.all["sources"]!!))
        // A setting that is another kind of thing here is left out, but for one the app knows the kind of; what the backup knows nothing of stays.
        assertFalse("preset" in here.settings.files["playback"]!!)
        assertEquals(mapOf<String, Any>("size" to 3, "token" to "mine"), here.settings.files["lyrics"])
        assertEquals(mapOf<String, Any>("new" to true), here.settings.files["sound"])
    }

    @Test
    fun aRestoreCanBeUndone() {
        val here = Phone(tmp.newFolder(), FakeSettings("motion" to mapOf("reduceMotion" to true)), FakeSecrets("lastfm" to "here"))
        File(here.home, "likes.json").writeText(json("h1"))
        here.log.finish(play("h1", 3_000))
        val dir = tmp.newFolder()
        val signIns = BackupZip.read(ByteArrayInputStream(zip(full(), signIns = true)), dir)
        val given = here.store.prepare(dir, signIns)
        val copy = tmp.newFolder()
        assertNull(here.store.collect(copy, signIns = false, whole = true))
        val before = here.store.secretsNow(given.keys)
        here.store.apply(dir, given)
        assertEquals(3, here.log.read().plays.size)

        here.store.apply(copy, before)
        assertEquals(mapOf<String, Any>("reduceMotion" to true), here.settings.files["motion"])
        // What was not there before is empty or gone again.
        assertEquals(emptyMap(), here.settings.files["playback"])
        assertNull(here.file("playlists.json"))
        assertNull(here.file("lyrics/abc_-1.json.gz"))
        assertNull(here.file("themes/minimal.json"))
        assertEquals(json("h1"), here.file("likes.json"))
        assertEquals(listOf("h1"), here.log.read().plays.map { it.song.id })
        assertEquals("here", here.secrets.text("lastfm"))
        assertNull(here.secrets.text("session"))
        assertNull(here.secrets.text("sources"))
    }

    @Test
    fun anUndoThatRanOutOfRoomIsFinishedLater() {
        val here = full()
        val copy = tmp.newFolder()
        here.store.collect(copy, signIns = false, whole = true)
        val before = here.settings.files.toMap()
        here.settings.files["playback"] = mapOf("quality" to 0)
        here.settings.files["queue"] = mapOf("autoplay" to false)
        File(here.home, "likes.json").writeText(json("other"))
        here.settings.full = "queue"
        assertFailsWith<IOException> { here.store.apply(copy, emptyMap()) }

        here.settings.full = null
        assertTrue(here.store.apply(copy, emptyMap()))
        assertEquals(before["playback"], here.settings.files["playback"])
        assertEquals(before["queue"], here.settings.files["queue"])
        assertEquals(json("l1", "l2"), here.file("likes.json"))
    }

    @Test
    fun aRestoreCutOffHalfWayCanBeRunAgain() {
        val new = empty()
        val dir = tmp.newFolder()
        BackupZip.read(ByteArrayInputStream(zip(full())), dir)
        val given = new.store.prepare(dir, null)
        // The first try got as far as the liked songs.
        File(dir, "likes.json").renameTo(File(new.home, "likes.json"))
        assertTrue(new.store.apply(dir, given))
        assertTrue(new.store.apply(dir, given))
        assertEquals(json("l1", "l2"), new.file("likes.json"))
        assertEquals(2, new.log.read().plays.size)
    }

    @Test
    fun whatIsNoWholeBackupIsRefused() {
        val good = zip(full())
        assertEquals(BackupProblem.NotABackup, problem("not a zip".toByteArray()))
        assertEquals(BackupProblem.NotABackup, problem(ByteArray(0)))
        assertEquals(BackupProblem.NotABackup, problem(made("photo.jpg" to "x")))
        assertEquals(BackupProblem.NotABackup, problem(made("backup.json" to """{"app":"other","format":1,"parts":[]}""")))
        assertEquals(BackupProblem.Newer, problem(made("backup.json" to """{"app":"aeri-android","format":2,"parts":[]}""")))
        assertEquals(BackupProblem.Damaged, problem(good.copyOf(good.size * 3 / 10)))
        // Cut short at any point it is refused, unless only the zip's own table at the end is gone: never half restored.
        for (part in 1..19) {
            val dir = tmp.newFolder()
            try {
                val info = empty().store.check(dir, BackupZip.read(ByteArrayInputStream(good.copyOf(good.size * part / 20)), dir))
                assertEquals(listOf(2, 2, 1), listOf(info.plays, info.liked, info.playlists), "$part")
            } catch (e: BackupError) {
                assertTrue(e.problem == BackupProblem.Damaged || e.problem == BackupProblem.NotABackup, "$part: ${e.problem}")
            }
        }
        // A part that is missing, or not what it should be.
        assertEquals(BackupProblem.Damaged, problem(made("backup.json" to """{"app":"aeri-android","format":1,"parts":["likes.json"]}""")))
        assertEquals(BackupProblem.Damaged, problem(made("backup.json" to """{"app":"aeri-android","format":1,"parts":["likes.json"]}""", "likes.json" to "{oops")))
        assertEquals(BackupProblem.Damaged, problem(made("backup.json" to """{"app":"aeri-android","format":1,"parts":["plays.jsonl"]}""", "plays.jsonl" to "no plays\n")))
        assertEquals(BackupProblem.Damaged, problem(made("backup.json" to """{"app":"aeri-android","format":1,"parts":["recognized.json"]}""", "recognized.json" to "{}")))
        assertEquals(BackupProblem.Damaged, problem(made("backup.json" to """{"app":"aeri-android","format":1,"parts":["settings/queue.json"]}""", "settings/queue.json" to "[]")))
    }

    @Test
    fun nothingLandsOutsideItsFolder() {
        val dir = tmp.newFolder()
        BackupZip.read(ByteArrayInputStream(made("backup.json" to """{"app":"aeri-android","format":1,"parts":[]}""", "../evil.json" to "x", "settings/../../evil.json" to "x", "session.bin" to "x", "settings/updates.json" to "{}", "themes/../../evil.json" to "x")), dir)
        assertEquals(listOf("backup.json"), dir.walk().filter { it.isFile }.map { it.name }.toList())
        assertFalse(File(dir.parentFile, "evil.json").exists())
    }

    @Test
    fun aMadeUpPathReachesNoOtherFile() {
        val phone = empty()
        val own = File(phone.home, "own.json").apply { writeText("[]") }
        val dir = File(phone.home, "restore").apply { mkdirs() }
        // Only in the zip, and in its list as well: opening it touches nothing either way.
        BackupZip.read(ByteArrayInputStream(made("backup.json" to """{"app":"aeri-android","format":1,"parts":[]}""", "../own.json" to "x")), dir)
        assertTrue(own.exists())
        BackupZip.read(ByteArrayInputStream(made("backup.json" to """{"app":"aeri-android","format":1,"parts":["../own.json","settings/../../own.json"]}""", "../own.json" to "x", "settings/../../own.json" to "x")), dir)
        phone.store.check(dir, null)
        phone.store.apply(dir, phone.store.prepare(dir, null))
        assertEquals("[]", own.readText())
        assertEquals(emptyMap(), phone.settings.files.toMap())
    }

    @Test
    fun aMadeUpSettingOfTheWrongKindIsLeftOut() {
        val new = empty()
        restore(
            made(
                "backup.json" to """{"app":"aeri-android","format":1,"parts":["settings/playback.json","settings/look.json","settings/motion.json"]}""",
                "settings/playback.json" to """{"quality":{"text":"high"},"eq":{"int":1},"listenedAt":{"int":5},"eqGains":{"texts":["0"]},"tempo":{"bool":true},"later":{"int":9}}""",
                "settings/look.json" to """{"theme":{"bool":true}}""",
                "settings/motion.json" to """{"durationScale":{"float":1e99},"effects":{"int":1}}""",
            ),
            new,
        )
        // One this version doesn't know stays, for the version that does.
        assertEquals(mapOf<String, Any>("tempo" to true, "later" to 9), new.settings.files["playback"])
        assertEquals(emptyMap(), new.settings.files["look"])
        assertEquals(mapOf<String, Any>("effects" to 1), new.settings.files["motion"])
    }

    @Test
    fun aPartOfALaterVersionIsLeftOut() {
        val bytes = made("backup.json" to """{"app":"aeri-android","format":1,"parts":["likes.json","moods.json"]}""", "likes.json" to json("l1"), "moods.json" to "[1]")
        val new = empty()
        assertEquals(1, restore(bytes, new).liked)
        assertNull(new.file("moods.json"))
    }

    @Test
    fun signInsThatCantBeReadStopABackupThatAsksForThem() {
        val phone = full().apply { secrets.unreadable = true }
        assertEquals(BackupProblem.SignIns, assertFailsWith<BackupError> { zip(phone, signIns = true) }.problem)
    }

    @Test
    fun theFirstEntrySaysWhatTheOthersAre() {
        val n = names(zip(full(), signIns = true))
        assertEquals("backup.json", n.first())
        assertTrue("sign-ins.json" in n && "settings/playback.json" in n && "plays.jsonl" in n)
        assertFalse(n.any { "updates" in it || "queue.json" == it })
    }

    @Test
    fun onlyAServersBareAddressIsPlain() {
        for (u in listOf("https://a.example", "https://a.example/", "http://192.168.1.4:8080")) assertTrue(BackupSources.plain(u), u)
        for (u in listOf("https://a.example/key", "https://a.example?k=1", "https://me:pw@a.example", "https://a.example/#x", "nonsense")) assertFalse(BackupSources.plain(u), u)
    }

    private fun made(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            for ((n, t) in entries) {
                z.putNextEntry(ZipEntry(n))
                z.write(t.toByteArray())
                z.closeEntry()
            }
        }
    }.toByteArray()
}

class BackupNamesTest {
    private val noon = LocalDateTime.of(2026, 12, 23, 12, 0, 5)

    @Test
    fun namesSortByTheirTime() {
        assertEquals("aeri-backup-20261223-120005.zip", BackupNames.name(noon, auto = false))
        assertEquals("aeri-backup-20261223-120005-auto.zip", BackupNames.name(noon, auto = true))
        assertTrue(BackupNames.isBackup("aeri-backup-20261223-120005-auto (1).zip"))
        assertFalse(BackupNames.isBackup("aeri-backup-20261223-120005-auto.zip.partial"))
        assertFalse(BackupNames.isBackup("notes.zip"))
    }

    @Test
    fun onlyTheOldestAutomaticOnesGo() {
        val auto = (1..7).map { BackupNames.name(noon.plusDays(it * 7L), auto = true) }
        val others = listOf(BackupNames.name(noon.minusYears(1), auto = false), "aeri-backup-20200101-000000-auto (1).zip", "holiday.jpg")
        assertEquals(auto.take(2), BackupNames.toDelete((auto + others).shuffled(), keep = 5))
        assertEquals(emptyList(), BackupNames.toDelete(auto.take(5) + others, keep = 5))
        // Never the one just written.
        assertEquals(auto.take(6), BackupNames.toDelete(auto, keep = 0))
    }

    @Test
    fun whatABackupCutOffLeftGoesAfterAnHour() {
        val old = BackupNames.partial(BackupNames.name(noon.minusHours(2), auto = true))
        val young = BackupNames.partial(BackupNames.name(noon.minusMinutes(5), auto = true))
        assertEquals(listOf(old), BackupNames.leftovers(listOf(old, young, "x.partial"), noon))
    }

    @Test
    fun theNextIsAWeekAfterTheLast() {
        val now = 100 * BackupNames.DAY_MS
        assertEquals(0, BackupNames.waitMs(0, 0, now))
        assertEquals(BackupNames.WEEK_MS, BackupNames.waitMs(now, now, now))
        assertEquals(2 * BackupNames.DAY_MS, BackupNames.waitMs(now - 5 * BackupNames.DAY_MS, 0, now))
        assertEquals(0, BackupNames.waitMs(now - 30 * BackupNames.DAY_MS, 0, now))
        // One that failed is tried again the next day.
        assertEquals(BackupNames.DAY_MS, BackupNames.waitMs(now - 9 * BackupNames.DAY_MS, now, now))
        // The clock was set back.
        assertEquals(0, BackupNames.waitMs(now + BackupNames.WEEK_MS, now + BackupNames.WEEK_MS, now))
    }
}
