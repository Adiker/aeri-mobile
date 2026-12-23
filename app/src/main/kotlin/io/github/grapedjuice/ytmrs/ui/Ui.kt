package io.github.grapedjuice.ytmrs.ui

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.coverUrl
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.net.toUri
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.AlbumPage
import io.github.grapedjuice.ytmrs.innertube.ArtistPage
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.YtLink
import io.github.grapedjuice.ytmrs.innertube.YtLinks
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.player.DownloadStatus
import io.github.grapedjuice.ytmrs.player.Offline
import io.github.grapedjuice.ytmrs.player.PlaySource
import io.github.grapedjuice.ytmrs.player.PlayerController
import io.github.grapedjuice.ytmrs.player.SourceKind
import io.github.grapedjuice.ytmrs.player.banKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A song's cover flying from its row ([from], in the root) into the queue badge. */
class Fly(val id: Long, val url: String?, val from: Rect)

/** A message at the bottom, with Undo when [undo] is set. */
class ToastMessage(val id: Long, val text: String, val undo: (() -> Unit)?)

enum class Sheet { None, Queue, Menu, Sleep, LyricsOptions, Actions, AddTo, Name, Choice, Confirm, Jam, SongInfo, Related, EditPlaylist, Speed, Notes }

/** One option of a [ChoiceMenu]. */
class Choice(val label: String, val detail: String? = null, val on: Boolean = false)

/** A list to pick one from (a language, a country, a channel). */
class ChoiceMenu(val title: String, val options: List<Choice>, val pick: (Int) -> Unit)

/** A name to type: a new playlist's, or a new one for a playlist. [done] gets the trimmed text. */
class NameAsk(val title: String, val initial: String, val confirm: String, val done: (String) -> Unit)

/** A question before something that cannot be undone, or is big: [run] on [confirm]. */
class ConfirmAsk(val title: String, val body: String, val confirm: String, val run: () -> Unit)

/** A text to read in a sheet (what's new in a version). */
class NotesPage(val title: String, val text: String)

/** What the Edit playlist sheet starts with, and what it hands back: [privacy] is null when it is left as it is. */
class EditAsk(val title: String, val description: String, val done: (title: String, description: String, privacy: io.github.grapedjuice.ytmrs.innertube.Privacy?) -> Unit)

/** One row of an [ActionMenu]. */
class Action(val icon: ImageVector, val label: String, val enabled: Boolean = true, val run: () -> Unit)

/** A menu for something that is not a song (an album, a playlist, an artist): its header and rows. */
class ActionMenu(val title: String, val subtitle: String, val thumbs: List<Thumb>, val round: Boolean, val actions: List<Action>)

/**
 * The app's overlays and the song actions every screen shares: Now Playing's open amount
 * ([np], 0 closed to 1 open), which sheet is up, the toast, and Play next and friends.
 */
@Stable
class Ui(
    private val context: Context,
    val player: PlayerController,
    val library: LibraryModel,
    val nav: Nav,
    val lyrics: LyricsModel,
    /** Downloaded songs. */
    val offline: Offline,
    private val scope: CoroutineScope,
    /** A playlist's or mix's songs as the player would queue them; null when they did not load. */
    private val tracksOf: suspend (String) -> List<Track>?,
    /** Every song of a playlist (not only the first page), to download it; null when they did not load. */
    private val allTracksOf: suspend (String) -> List<Track>?,
    /** Album and artist pages, loaded once and kept: a card's Play loads the page it would open. */
    private val pages: PageData,
    /** Links, credits and Related. */
    private val lookup: Lookup,
    /** Changes to the account's playlists and library. */
    val editor: PlaylistEditor,
    private val motion: () -> Motion,
) {
    val np = Animatable(0f)

    /** The Lyrics screen inside Now Playing: 0 the player, 1 the lyrics. */
    val lyr = Animatable(0f)

    /**
     * How far the dock has hidden for a scroll down, 0 to 1: the nav goes down off the screen
     * and the mini player drops into its place ([DOCK_DROP]). With Reduce motion the nav only
     * fades and the mini player stays.
     */
    val dockHide = Animatable(0f)
    var sheet by mutableStateOf(Sheet.None)
        private set
    var menuTrack by mutableStateOf<Track?>(null)
        private set

    /** The list index of the Up next row [menuTrack]'s menu was opened on; null for a song from anywhere else. */
    var menuQueued by mutableStateOf<Int?>(null)
        private set

    /** A sheet stacked over [sheet] (a song's menu over Up next), or None. */
    var over by mutableStateOf(Sheet.None)
        private set
    var actions by mutableStateOf<ActionMenu?>(null)
        private set

    /** The song "Add to playlist" is for. */
    var addTrack by mutableStateOf<Track?>(null)
        private set
    var nameAsk by mutableStateOf<NameAsk?>(null)
        private set
    var choice by mutableStateOf<ChoiceMenu?>(null)
        private set
    var confirm by mutableStateOf<ConfirmAsk?>(null)
        private set
    var editAsk by mutableStateOf<EditAsk?>(null)
        private set
    var notes by mutableStateOf<NotesPage?>(null)
        private set

    /** The song whose info, or Related page, is up. */
    var infoTrack by mutableStateOf<Track?>(null)
        private set

    /** A page's floating Play is up above the mini player (toasts sit higher then). */
    var floatingPlay by mutableStateOf(false)
    var toast by mutableStateOf<ToastMessage?>(null)
        private set
    private var toastIds = 0L

    var fly by mutableStateOf<Fly?>(null)
        private set
    private var flyIds = 0L

    /** Bumped when the queue badge should give a little hop. */
    var queueBump by mutableLongStateOf(0L)
        private set

    // On their way out: closed from the moment they are told to, though [np] and [lyr] say so only
    // once their animation starts (or, with Reduce motion, once Now Playing has faded out). A Back
    // pressed right after the last one then closes the next thing.
    private var npLeaving by mutableStateOf(false)
    private var lyrLeaving by mutableStateOf(false)

    val nowPlayingOpen: Boolean get() = np.targetValue > 0.5f && !npLeaving
    val lyricsOpen: Boolean get() = lyr.targetValue > 0.5f && !lyrLeaving

    /**
     * With Reduce motion, Now Playing fades in and out in place instead of sliding: 0 hidden,
     * 1 shown. It stays 1 otherwise.
     */
    val npFade = Animatable(1f)

    fun openNowPlaying(velocity: Float = 0f) {
        val m = motion()
        npLeaving = false
        if (m.still) {
            scope.launch {
                if (np.value < 1f) npFade.snapTo(0f)
                np.snapTo(1f)
                npFade.animateTo(1f, m.fadeTween(220, ColorEase))
            }
            return
        }
        scope.launch { npFade.snapTo(1f) }
        scope.launch { np.animateTo(1f, m.spring(420f, 0.92f, 0.0008f), velocity) }
    }

    fun closeNowPlaying(velocity: Float = 0f) {
        val m = motion()
        npLeaving = true
        if (m.still) {
            scope.launch {
                try {
                    npFade.animateTo(0f, m.fadeTween(220, ColorEase))
                    lyr.snapTo(0f)
                    np.snapTo(0f)
                    npFade.snapTo(1f)
                } finally {
                    npLeaving = false
                }
            }
            return
        }
        scope.launch { lyr.snapTo(0f) }
        scope.launch {
            try {
                np.animateTo(0f, m.spring(420f, 0.92f, 0.0008f), velocity)
            } finally {
                npLeaving = false
            }
        }
    }

    /** Opens the Lyrics screen (and Now Playing under it). With Reduce motion it crossfades. */
    fun openLyrics() {
        if (!nowPlayingOpen) openNowPlaying()
        lyrLeaving = false
        val m = motion()
        scope.launch { lyr.animateTo(1f, if (m.still) m.fadeTween(250, ColorEase) else m.spring(300f, 0.92f, 0.001f)) }
    }

    fun closeLyrics() {
        val m = motion()
        lyrLeaving = true
        scope.launch {
            try {
                lyr.animateTo(0f, if (m.still) m.fadeTween(200, ColorEase) else m.spring(300f, 0.92f, 0.001f))
            } finally {
                lyrLeaving = false
            }
        }
    }

    /** Opens a page on the shown tab, out of Now Playing or a sheet if one is up. */
    fun go(route: Route, origin: Origin? = null) {
        closeAll()
        if (nowPlayingOpen) closeNowPlaying()
        nav.push(route, origin)
    }

    /** The page of [track]'s first linked artist; false when it has none. */
    fun goToArtist(track: Track): Boolean {
        val a = track.artists.firstOrNull { it.id != null } ?: return false
        go(routeFor(a) ?: return false)
        return true
    }

    fun goToAlbum(track: Track): Boolean {
        val a = track.album?.takeIf { it.id != null } ?: return false
        go(routeFor(a) ?: return false)
        return true
    }

    fun openActions(menu: ActionMenu) {
        actions = menu
        sheet = Sheet.Actions
    }

    /** The flying cover reached the badge: it hops. */
    fun flyLanded(id: Long) {
        if (fly?.id != id) return
        fly = null
        queueBump++
    }

    /** Follows a finger: [value] is the open amount. */
    fun dragNowPlaying(value: Float) {
        scope.launch { np.snapTo(value) }
    }

    /** The signed-in account's name: the name others in a jam see when none is typed. */
    var accountName by mutableStateOf<String?>(null)

    /** The code typed in the Jam sheet (kept while the sheet is closed). */
    var jamCode by mutableStateOf("")

    /**
     * Opens the Jam sheet; with [code] (from a link) it is filled in, and joining waits for
     * Join. Already in that room: just the sheet. In another one: it says to leave first.
     */
    fun openJam(code: String? = null) {
        closeAll()
        sheet = Sheet.Jam
        if (code == null) return
        val jam = player.jam
        val s = jam.state.value
        if (s.active && s.code == code) return
        jamCode = code
        jam.clearError()
        if (s.active) toast(context.getString(R.string.jam_leave_before_joining))
    }

    fun show(sheet: Sheet) {
        this.sheet = sheet
    }

    /** A song's info and credits (over Up next when that is up). */
    fun openSongInfo(track: Track) {
        infoTrack = track
        if (sheet == Sheet.Queue) over = Sheet.SongInfo else sheet = Sheet.SongInfo
    }

    /** The Related page of [track]: similar songs, playlists and artists (over Up next when that is up). */
    fun openRelated(track: Track) {
        infoTrack = track
        if (sheet == Sheet.Queue) over = Sheet.Related else sheet = Sheet.Related
    }

    suspend fun credits(track: Track) = lookup.credits(track.id)

    suspend fun related(track: Track) = lookup.related(track.id)

    /** Opens whatever [text] holds a link to (see [AppLinks]); false when it holds none. */
    fun openLink(text: String): Boolean {
        val link = AppLinks.parse(text) ?: return false
        openLink(link)
        return true
    }

    fun openLink(link: AppLink) {
        when (link) {
            is AppLink.Jam -> openJam(link.code)
            is AppLink.Yt -> when (val l = link.link) {
                is YtLink.Page -> goToTarget(l.target)
                is YtLink.Resolve -> scope.launch {
                    val target = try {
                        lookup.resolve(l.url)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        toast(string(AppModel.messageFor(e)))
                        return@launch
                    }
                    if (target == null) toast(string(R.string.link_not_found)) else goToTarget(target)
                }
                is YtLink.Song -> scope.launch { playLinkedSong(l) }
            }
        }
    }

    private fun goToTarget(target: Target) {
        go(AppLinks.route(target) ?: return)
    }

    /**
     * Plays the song a link names, through the same places a tap on one plays from, so a jam
     * guest's request goes to the host and a host keeps its queue's rules. In a playlist or
     * album the link names, it plays from there (just the song when that list is gone or does
     * not hold it). A guest only asks for the song; starting where the link says is the host's call.
     * The link's start time goes in with the song, so it holds when the app has only just started.
     */
    private suspend fun playLinkedSong(l: YtLink.Song) {
        // Opened from outside as the app starts: the player is not connected yet.
        kotlinx.coroutines.withTimeoutOrNull(8_000) { player.state.first { it.connected } }
        val guest = player.jam.guest
        try {
            val listId = l.list
            val inList = if (!guest && listId != null) listFor(listId, l.id) else null
            val startMs = (l.start ?: 0) * 1000L
            if (inList != null) {
                player.play(inList.tracks, inList.index, inList.source, startMs)
            } else {
                val track = lookup.song(l.id)
                if (track == null) {
                    toast(string(R.string.link_not_found))
                    return
                }
                player.play(track, startMs)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            toast(string(AppModel.messageFor(e)))
        }
    }

    private class LinkedList(val tracks: List<Track>, val index: Int, val source: PlaySource)

    /** The list [list] a link names, with the place of [songId] in it; null when it cannot be had or does not hold the song. */
    private suspend fun listFor(list: String, songId: String): LinkedList? = try {
        when (val l = YtLinks.playlist(list)) {
            is YtLink.Page -> when (val t = l.target) {
                is Target.Playlist -> {
                    val tracks = tracksOf(t.id).orEmpty()
                    val at = tracks.indexOfFirst { it.id == songId }
                    val name = playlistName(t.id)
                    if (at < 0) null else LinkedList(tracks, at, PlaySource(SourceKind.Playlist, name, t.id))
                }
                else -> null
            }
            is YtLink.Resolve -> when (val t = lookup.resolve(l.url)) {
                is Target.Album -> album(t.id)?.let { p ->
                    val at = p.tracks.indexOfFirst { it.id == songId }
                    if (at < 0) null else LinkedList(p.tracks, at, albumSource(p, t.id))
                }
                else -> null
            }
            is YtLink.Song -> null
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun playlistName(id: String): String =
        (pages.playlist(id).state.first { it !is Load.Loading } as? Load.Ready)?.value?.head?.title ?: string(R.string.kind_playlist)

    /** Closes the top sheet: the one stacked over another first. */
    fun closeSheet() {
        if (over != Sheet.None) over = Sheet.None else sheet = Sheet.None
    }

    /** Closes every sheet. */
    fun closeAll() {
        over = Sheet.None
        sheet = Sheet.None
    }

    /** A song's menu. From a row of Up next ([queued], its list index), Play next and Remove act on that row. */
    fun openMenu(track: Track, queued: Int? = null) {
        menuTrack = track
        menuQueued = queued
        if (sheet == Sheet.Queue) over = Sheet.Menu else sheet = Sheet.Menu
    }

    fun toast(text: String, undo: (() -> Unit)? = null) {
        toast = ToastMessage(++toastIds, text, undo)
    }

    fun dismissToast(id: Long) {
        if (toast?.id == id) toast = null
    }

    /** Plays [track] next. From a row's swipe ([from] its cover), the cover flies into the queue badge, which then hops. */
    fun playNext(track: Track, from: Rect? = null) {
        // A jam guest's song goes to the host, which says so itself.
        if (player.jam.guest) {
            player.playNext(track)
            return
        }
        val inserted = player.playNext(track)
        if (from != null && !motion().still && !nowPlayingOpen) {
            fly = Fly(++flyIds, coverUrl(track.thumbs, 256), from)
        } else {
            queueBump++
        }
        toast(context.getString(R.string.toast_playing_next, track.title), inserted?.let { { player.undoInsert(it) } })
    }

    /**
     * Play next on a song already in the queue (the row at list [index]): it moves to right after
     * the current song instead of going in a second time, with Undo. A jam guest is told the
     * queue is the host's.
     */
    fun queuedPlayNext(index: Int, track: Track) {
        if (player.jam.guest) {
            player.moveToNext(index)
            return
        }
        val at = player.queuedRow(index, track.id) ?: return
        val moved = player.moveToNext(at) ?: return
        toast(context.getString(R.string.toast_playing_next, track.title), { player.undoMoveToNext(moved) })
    }

    /** Takes the queued song at list [index] out of the queue, with Undo (a jam guest is told the queue is the host's). */
    fun queuedRemove(index: Int, track: Track) {
        if (player.jam.guest) {
            player.remove(index)
            return
        }
        val at = player.queuedRow(index, track.id) ?: return
        val removed = player.remove(at) ?: return
        toast(context.getString(R.string.toast_removed), { player.restore(removed) })
    }

    fun addToQueue(track: Track) {
        if (player.jam.guest) {
            player.addToQueue(track)
            return
        }
        val inserted = player.addToQueue(track)
        queueBump++
        toast(context.getString(R.string.toast_added_to_queue, track.title), inserted?.let { { player.undoInsert(it) } })
    }

    fun toggleLike(track: Track) {
        val on = library.toggleLike(track) { toast(context.getString(it)) }
        toast(context.getString(if (on) R.string.toast_liked else R.string.toast_unliked))
    }

    fun toggleDislike(track: Track) {
        val on = library.toggleDislike(track, { toast(context.getString(it)) }, saved = { skipDisliked(track) })
        if (on) toast(context.getString(R.string.toast_disliked), { library.toggleDislike(track, { toast(context.getString(it)) }) })
    }

    /**
     * Dislike skips to the next song (when that setting is on): once the dislike is kept, and
     * only if that song is the one still playing. A jam guest follows the host's playback.
     */
    private fun skipDisliked(track: Track) {
        if (!YtmServices.get(context).playbackPrefs.skipOnDislike.value) return
        if (track.id !in library.disliked.value || player.jam.guest || player.state.value.mediaId != track.id) return
        player.next()
    }

    /** Opens "Add to playlist" for [track] (over Up next when that is up). */
    fun addToPlaylist(track: Track) {
        addTrack = track
        if (sheet == Sheet.Queue) over = Sheet.AddTo else sheet = Sheet.AddTo
    }

    /**
     * Adds [track] to [choice] and says so. On the account, a playlist that has the song already
     * asks first (Add anyway); cancelling leaves it out.
     */
    fun addToChoice(choice: PlaylistChoice, track: Track) {
        library.addTo(
            choice, track,
            duplicate = {
                ask(ConfirmAsk(string(R.string.already_in_playlist_title), string(R.string.already_in_playlist_body, track.title, choice.name), string(R.string.add_anyway)) {
                    library.addAnyway(choice, track) { toast(it); pages.forgetPlaylist(choice.id) }
                })
            },
        ) {
            toast(it)
            if (!choice.local) pages.forgetPlaylist(choice.id)
        }
    }

    /** Asks for a name in a sheet with a text field. */
    fun askName(ask: NameAsk) {
        nameAsk = ask
        if (sheet == Sheet.Queue) over = Sheet.Name else sheet = Sheet.Name
    }

    /** The Edit playlist sheet: name, description and who can see it. */
    fun askEdit(ask: EditAsk) {
        editAsk = ask
        sheet = Sheet.EditPlaylist
    }

    fun openNotes(page: NotesPage) {
        notes = page
        sheet = Sheet.Notes
    }

    fun openChoice(menu: ChoiceMenu) {
        choice = menu
        sheet = Sheet.Choice
    }

    /** Asks before [ask]'s action (over Up next when that is up). */
    fun ask(ask: ConfirmAsk) {
        confirm = ask
        if (sheet == Sheet.Queue) over = Sheet.Confirm else sheet = Sheet.Confirm
    }

    /**
     * Downloads [tracks], as part of the album or playlist [listId] when given. More than
     * [BIG_DOWNLOAD] songs ask first. Uploads download only signed in (only the account plays
     * them): signed out they are left out, and a toast says why.
     */
    fun download(tracks: List<Track>, listId: String? = null, name: String? = null) {
        val states = offline.states.value
        val signedIn = library.signedIn
        val wanted = tracks.filter { states[it.id]?.status != DownloadStatus.Done }.distinctBy { it.id }
        val todo = wanted.filter { signedIn || !it.uploaded }
        if (todo.size < wanted.size) toast(string(R.string.upload_download_needs_sign_in))
        if (todo.isEmpty()) return
        val go = {
            offline.download(todo, listId)
            // Off Wi-Fi with Wi-Fi only on (or on a network without internet) they wait: say so.
            val waiting = when (io.github.grapedjuice.ytmrs.player.Offline.waitingText(offline.notMet.value)) {
                null -> null
                io.github.grapedjuice.ytmrs.player.R.string.download_waiting_wifi -> R.plurals.toast_download_waiting_wifi
                else -> R.plurals.toast_download_waiting_network
            }
            toast(plural(waiting ?: R.plurals.toast_downloading, todo.size, todo.size))
        }
        if (todo.size <= BIG_DOWNLOAD) {
            go()
            return
        }
        // About 3.5 MB a song (four minutes of 128 kbps AAC).
        val size = android.text.format.Formatter.formatShortFileSize(context, todo.size * 3_500_000L)
        ask(ConfirmAsk(plural(R.plurals.download_n_songs_title, todo.size, todo.size), string(R.string.download_large_body, size), string(R.string.download)) { go() })
    }

    init {
        // As songs finish downloading (online, then), their covers go in the image cache.
        scope.launch {
            offline.ready.first { it }
            var done: Set<String>? = null
            offline.states.collect { states ->
                val now = states.filterValues { it.status == DownloadStatus.Done }.keys
                val before = done
                done = now
                if (before != null) keepCovers((now - before).mapNotNull { offline.index[it]?.track })
            }
        }
    }

    /**
     * Puts the covers of [tracks] in the image cache, so a downloaded song shows its cover
     * offline: the one the player shows and the one a song row shows.
     */
    private fun keepCovers(tracks: List<Track>) {
        val urls = tracks.flatMap { listOfNotNull(coverUrl(it.thumbs, 1200), coverUrl(it.thumbs, 256)) }.distinct()
        if (urls.isEmpty()) return
        val loader = coil3.SingletonImageLoader.get(context)
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            for (url in urls) {
                val request = coil3.request.ImageRequest.Builder(context).data(url)
                    .memoryCachePolicy(coil3.request.CachePolicy.DISABLED).build()
                loader.execute(request)
            }
        }
    }

    /** Downloads every song of a list, fetched first by [all] (a playlist's beyond what is loaded). */
    fun downloadAll(listId: String?, all: suspend () -> List<Track>?) {
        scope.launch {
            val tracks = all()
            if (tracks == null) toast(string(R.string.error_generic)) else download(tracks, listId)
        }
    }

    /** Takes [track] off the phone (or stops its download). */
    fun removeDownload(track: Track) {
        val done = offline.states.value[track.id]?.status == DownloadStatus.Done
        offline.remove(listOf(track.id))
        toast(string(if (done) R.string.toast_download_removed else R.string.toast_download_canceled))
    }

    /** Asks, then takes [ids] (the songs of [name]) off the phone. */
    fun removeDownloads(ids: kotlin.collections.Collection<String>, name: String) {
        if (ids.isEmpty()) return
        ask(ConfirmAsk(string(R.string.remove_downloads_title), string(R.string.remove_downloads_body, name), string(R.string.remove_downloads)) {
            offline.remove(ids)
            toast(string(R.string.toast_download_removed))
        })
    }

    /** Stops the downloads of [ids] not finished yet; finished ones stay. */
    fun cancelDownloads(ids: kotlin.collections.Collection<String>) {
        offline.cancel(ids)
        toast(string(R.string.toast_download_canceled))
    }

    /** Asks, then deletes [track] from the account's uploads; [done] runs once it is gone. */
    fun deleteUpload(track: Track, done: () -> Unit = {}) {
        val entity = track.uploadEntity ?: return
        ask(ConfirmAsk(string(R.string.delete_upload_title), string(R.string.delete_upload_body, track.title), string(R.string.delete_upload)) {
            library.deleteUpload(track.id, entity) { ok ->
                if (ok) {
                    offline.remove(listOf(track.id))
                    toast(string(R.string.toast_upload_deleted))
                    done()
                } else {
                    toast(string(R.string.upload_delete_failed, track.title))
                }
            }
        })
    }

    /** Takes [track] out of the account's playlist [playlistId] ([name]): gone from the page at once, and put back if YouTube Music refuses. */
    fun removeFromPlaylist(playlistId: String, name: String, track: Track) {
        editor.remove(playlistId, track) { toast(string(it)) }
        toast(string(R.string.toast_removed_from_playlist, name))
    }

    /** The Edit playlist sheet for one of the account's playlists. */
    fun editPlaylist(playlistId: String, title: String, description: String) {
        askEdit(
            EditAsk(title, description) { newTitle, newDescription, privacy ->
                editor.edit(playlistId, newTitle, newDescription, privacy) { toast(string(it)) }
                toast(string(R.string.toast_playlist_updated))
            },
        )
    }

    /** Asks, then deletes the account's playlist [playlistId] ([name]); its page closes. */
    fun deletePlaylist(playlistId: String, name: String) {
        ask(
            ConfirmAsk(string(R.string.delete_playlist_title), string(R.string.delete_playlist_body, name), string(R.string.delete_playlist)) {
                if ((nav.top.route as? Route.Playlist)?.id == playlistId) nav.pop()
                editor.delete(playlistId) { ok -> toast(string(if (ok) R.string.toast_playlist_deleted else R.string.delete_playlist_failed, name)) }
            },
        )
    }

    /** Saves the album [p] to the library, or takes it out. */
    fun saveAlbum(id: String, p: AlbumPage, save: Boolean) {
        val list = p.playlistId
        if (list == null) {
            toast(string(R.string.error_generic))
            return
        }
        editor.save(Target.Album(id), list, editor.albumCard(id, p.title, p.thumbs, p.artists.joinToString(", ") { it.name }), save) { toast(string(it)) }
        toast(string(if (save) R.string.toast_library_saved else R.string.toast_library_removed))
    }

    /** Saves someone else's playlist to the library, or takes it out. */
    fun savePlaylist(id: String, title: String, thumbs: List<Thumb>, owner: String, save: Boolean) {
        editor.save(Target.Playlist(id), id, editor.playlistCard(id, title, thumbs, owner), save) { toast(string(it)) }
        toast(string(if (save) R.string.toast_library_saved else R.string.toast_library_removed))
    }

    /** A new playlist, named in a sheet, holding [track] when given. */
    fun newPlaylist(track: Track?) {
        askName(
            NameAsk(context.getString(R.string.new_playlist), "", context.getString(R.string.create)) { name ->
                library.createWith(name, track) { toast(it) }
            },
        )
    }

    /** "Don't recommend this artist": the song's first artist, kept out of autoplay from now on. */
    fun banArtist(track: Track) {
        val artist = track.artists.firstOrNull() ?: return
        val keys = banKeys(track.copy(artists = listOf(artist)))
        player.ban(keys)
        toast(context.getString(R.string.toast_banned, artist.name), { player.unban(keys) })
    }

    /**
     * Plays the mix [playlistId] (its songs fetched first), named [name]; when it does not
     * load, [fallback]'s own radio instead, and a toast when there is neither.
     */
    fun radioFrom(playlistId: String, name: String, fallback: Track?) {
        // In a jam, a guest adds songs one at a time.
        if (player.jam.guest) {
            if (fallback != null) player.startRadio(fallback) else player.jam.addOne()
            return
        }
        scope.launch {
            val tracks = tracksOf(playlistId)?.takeIf { it.isNotEmpty() }
            when {
                tracks != null -> player.play(tracks, 0, PlaySource(SourceKind.Radio, name))
                fallback != null -> player.startRadio(fallback)
                else -> toast(context.getString(R.string.error_generic))
            }
        }
    }

    /** Plays a playlist's songs from the start (or shuffled), named [name] in Now Playing. */
    fun playPlaylist(playlistId: String, name: String, shuffle: Boolean = false) {
        if (player.jam.guest) return player.jam.addOne()
        scope.launch { playPlaylistNow(playlistId, name, shuffle) }
    }

    private suspend fun playPlaylistNow(playlistId: String, name: String, shuffle: Boolean, source: PlaySource = PlaySource(SourceKind.Playlist, name, playlistId)) {
        val tracks = tracksOf(playlistId)?.takeIf { it.isNotEmpty() }?.let { if (shuffle) it.shuffled() else it }
        if (tracks != null) player.playAll(tracks, source) else toast(context.getString(R.string.error_generic))
    }

    /** An artist's Play (or Shuffle), as on their page: the artist's own mix, else their top songs. */
    fun playArtist(p: ArtistPage, shuffle: Boolean) {
        scope.launch { playArtistNow(p, shuffle) }
    }

    private suspend fun playArtistNow(p: ArtistPage, shuffle: Boolean) {
        val id = (if (shuffle) p.shuffle else p.play)?.playlistId ?: p.play?.playlistId
        // "Playing from artist", the name opening their page.
        val source = artistSource(p)
        when {
            id != null -> playPlaylistNow(id, p.name, shuffle, source)
            p.topSongs.isNotEmpty() -> player.playAll(if (shuffle) p.topSongs.shuffled() else p.topSongs, source)
            else -> toast(context.getString(R.string.error_generic))
        }
    }

    /** An artist's radio, as on their page: their mix, else their first top song's radio. */
    fun artistRadio(p: ArtistPage) {
        val id = p.radio?.playlistId
        if (id != null) radioFrom(id, p.name, p.topSongs.firstOrNull()) else p.topSongs.firstOrNull()?.let { player.startRadio(it) }
    }

    /** The card whose Play is loading what it plays (its button shows a spinner), or null. */
    var cardBusy by mutableStateOf<Target?>(null)
        private set

    /** Runs [block] with [target]'s Play showing that it loads; another tap on it meanwhile does nothing. */
    private fun busy(target: Target, block: suspend () -> Unit) {
        if (cardBusy == target) return
        cardBusy = target
        scope.launch {
            try {
                block()
            } finally {
                if (cardBusy == target) cardBusy = null
            }
        }
    }

    private suspend fun album(id: String): AlbumPage? = (pages.album(id).state.first { it !is Load.Loading } as? Load.Ready)?.value

    private suspend fun artist(id: String): ArtistPage? = (pages.artist(id).state.first { it !is Load.Loading } as? Load.Ready)?.value

    /** [block] with the album, or a toast when it did not load. */
    private suspend fun withAlbum(id: String, block: suspend (AlbumPage) -> Unit) {
        val p = album(id)
        if (p == null) toast(string(R.string.error_generic)) else block(p)
    }

    private suspend fun withArtist(id: String, block: suspend (ArtistPage) -> Unit) {
        val p = artist(id)
        if (p == null) toast(string(R.string.error_generic)) else block(p)
    }

    private fun albumSource(p: AlbumPage, id: String) = PlaySource(SourceKind.Album, p.title, id)

    /**
     * What a card's own Play does, the same as its page's Play: a song plays with its radio; a
     * playlist, album or artist loads its songs (the button shows a spinner meanwhile) and plays
     * them from the first.
     */
    fun playCard(card: Card) = playCard(card, shuffle = false)

    private fun playCard(card: Card, shuffle: Boolean) {
        when (val t = card.target) {
            is Target.Song -> player.play(t.track)
            is Target.Playlist -> busy(t) { playPlaylistNow(t.id, card.title, shuffle) }
            is Target.Album -> busy(t) {
                withAlbum(t.id) { p -> if (p.tracks.isNotEmpty()) player.playAll(if (shuffle) p.tracks.shuffled() else p.tracks, albumSource(p, t.id)) }
            }
            is Target.Artist -> busy(t) { withArtist(t.id) { p -> playArtistNow(p, shuffle) } }
        }
    }

    /** A card's radio: a playlist's or album's mix (else its first song's radio), an artist's radio. */
    private fun cardRadio(card: Card) {
        when (val t = card.target) {
            is Target.Song -> player.startRadio(t.track)
            is Target.Playlist -> radioFrom("RDAMPL${t.id}", card.title, null)
            is Target.Album -> scope.launch {
                withAlbum(t.id) { p ->
                    val mix = p.mix?.playlistId
                    if (mix != null) radioFrom(mix, p.title, p.tracks.firstOrNull()) else p.tracks.firstOrNull()?.let { player.startRadio(it) }
                }
            }
            is Target.Artist -> scope.launch { withArtist(t.id) { artistRadio(it) } }
        }
    }

    /** A playlist's or album's songs, then Play next or Add to queue with them, and a toast with Undo. */
    private fun queueCard(card: Card, next: Boolean) {
        scope.launch {
            val (tracks, source) = when (val t = card.target) {
                is Target.Playlist -> tracksOf(t.id) to PlaySource(SourceKind.Playlist, card.title, t.id)
                is Target.Album -> album(t.id).let { p -> p?.tracks to p?.let { albumSource(it, t.id) } }
                else -> return@launch
            }
            if (tracks.isNullOrEmpty()) {
                toast(string(R.string.error_generic))
                return@launch
            }
            queueTracks(tracks, source, card.title, next)
        }
    }

    /**
     * Plays [tracks] (an album's, a playlist's) next, or adds them to the queue, as part of
     * [source]; a toast naming [name], with Undo.
     */
    fun queueTracks(tracks: List<Track>, source: PlaySource?, name: String, next: Boolean) {
        if (tracks.isEmpty() || player.refuseList()) return
        val inserted = if (next) player.playNext(tracks, source) else player.addToQueue(tracks, source)
        queueBump++
        val undo = inserted.takeIf { it.isNotEmpty() }?.let { { player.undoInsertAll(it) } }
        toast(string(if (next) R.string.toast_playing_next else R.string.toast_added_to_queue, name), undo)
    }

    /**
     * The menu a long press on a card opens: a song's own menu, or for an album, playlist or
     * artist the actions its page has (Play, Shuffle, Start radio), with Play next, Add to queue
     * and Download for albums and playlists, the page itself, and Share.
     */
    fun openCardMenu(card: Card) {
        val t = card.target
        if (t is Target.Song) {
            openMenu(t.track)
            return
        }
        val collection = t is Target.Album || t is Target.Playlist
        val mix = t is Target.Playlist && io.github.grapedjuice.ytmrs.innertube.isEndlessMix(t.id)
        val uploaded = when (t) {
            is Target.Album -> io.github.grapedjuice.ytmrs.innertube.Uploads.isAlbum(t.id)
            is Target.Artist -> io.github.grapedjuice.ytmrs.innertube.Uploads.isArtist(t.id)
            else -> false
        }
        val shareUrl = when (t) {
            is Target.Album -> "https://music.youtube.com/browse/${t.id}"
            is Target.Playlist -> "https://music.youtube.com/playlist?list=${t.id}"
            is Target.Artist -> "https://music.youtube.com/channel/${t.id}"
            is Target.Song -> null
        }.takeIf { !uploaded }
        val pageLabel = when (t) {
            is Target.Album -> R.string.go_to_album
            is Target.Artist -> R.string.go_to_artist
            else -> R.string.go_to_playlist
        }
        openActions(
            ActionMenu(
                card.title, card.detail, card.thumbs, card.round,
                listOfNotNull(
                    Action(Icons.Play, string(R.string.play)) { playCard(card, shuffle = false) },
                    Action(Icons.Shuffle, string(R.string.shuffle)) { playCard(card, shuffle = true) },
                    Action(Icons.Radio, string(R.string.start_radio)) { cardRadio(card) },
                    if (collection) Action(Icons.ListStart, string(R.string.play_next)) { queueCard(card, next = true) } else null,
                    if (collection) Action(Icons.ListPlus, string(R.string.add_to_queue)) { queueCard(card, next = false) } else null,
                    if (collection && !mix) Action(Icons.Download, string(R.string.download)) { downloadCard(card) } else null,
                    albumSaveAction(card),
                    routeFor(card)?.let { r -> Action(when (t) { is Target.Artist -> Icons.User; is Target.Album -> Icons.Disc; else -> Icons.ListMusic }, string(pageLabel)) { go(r) } },
                    shareUrl?.let { url -> Action(Icons.Share, string(R.string.share)) { shareLink(card.title, url) } },
                ),
            ),
        )
    }

    /** Save to library (or Remove) for an album card, when the account's saved albums are known; signed out there is none. */
    private fun albumSaveAction(card: Card): Action? {
        val t = card.target as? Target.Album ?: return null
        if (io.github.grapedjuice.ytmrs.innertube.Uploads.isAlbum(t.id)) return null
        val saved = editor.saved(t, library.remote.value) ?: return null
        return Action(Icons.Library, string(if (saved) R.string.remove_from_library else R.string.save_to_library)) {
            scope.launch { withAlbum(t.id) { p -> saveAlbum(t.id, p, !saved) } }
        }
    }

    /** Downloads a playlist's or album's every song, as its page's Download does. */
    private fun downloadCard(card: Card) {
        when (val t = card.target) {
            is Target.Playlist -> downloadAll(t.id) { allTracksOf(t.id) }
            is Target.Album -> downloadAll(t.id) { album(t.id)?.tracks }
            else -> {}
        }
    }

    /** Copy as YouTube links is on. */
    private fun plainLinks(): Boolean = io.github.grapedjuice.ytmrs.player.YtmServices.get(context).playbackPrefs.youtubeLinks.value

    /** Shares a page's link (an album, a playlist, an artist). */
    fun shareLink(title: String, url: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, ShareLinks.apply(url, plainLinks()))
            putExtra(Intent.EXTRA_TITLE, title)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun share(track: Track) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, ShareLinks.apply("https://music.youtube.com/watch?v=${track.id}".toUri().toString(), plainLinks()))
            putExtra(Intent.EXTRA_TITLE, track.title)
        }
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun string(id: Int, vararg args: Any): String = context.getString(id, *args)

    fun plural(id: Int, count: Int, vararg args: Any): String = context.resources.getQuantityString(id, count, *args)
}

/** What playing from artist [p]'s page names in Now Playing: the artist, whose name opens their page. */
fun artistSource(p: ArtistPage) = PlaySource(SourceKind.Artist, p.name, p.id)

/** Downloads of more songs than this ask first. */
const val BIG_DOWNLOAD = 100

val LocalUi = staticCompositionLocalOf<Ui> { error("no Ui") }
