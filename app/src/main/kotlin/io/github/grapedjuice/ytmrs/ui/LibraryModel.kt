package io.github.grapedjuice.ytmrs.ui

import android.content.Context
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.AddResult
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.HistoryShelf
import io.github.grapedjuice.ytmrs.innertube.Dedupe
import io.github.grapedjuice.ytmrs.innertube.Podcasts
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.savedPodcasts
import io.github.grapedjuice.ytmrs.player.YtmServices
import io.github.grapedjuice.ytmrs.ui.home.HomePrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The signed-in account's library, each part loaded on its own (one failing leaves the others). */
data class RemoteLibrary(
    val liked: Load<List<Track>> = Load.Loading,
    val playlists: Load<List<Card>> = Load.Loading,
    val albums: Load<List<Card>> = Load.Loading,
    val artists: Load<List<Card>> = Load.Loading,
    val history: Load<List<HistoryShelf>> = Load.Loading,
    /** Saved shows: read only once they are looked at ([LibraryModel.loadPodcasts]). */
    val podcasts: Load<List<Card>> = Load.Loading,
)

/**
 * Loads the five parts of the account's library side by side into [into]. Each part is set
 * once its own load is done, on the library as it is then: a part that finished first is not
 * put back to loading by one that finishes later.
 */
internal suspend fun loadRemoteParts(
    into: MutableStateFlow<RemoteLibrary>,
    liked: suspend () -> Load<List<Track>>,
    playlists: suspend () -> Load<List<Card>>,
    albums: suspend () -> Load<List<Card>>,
    artists: suspend () -> Load<List<Card>>,
    history: suspend () -> Load<List<HistoryShelf>>,
) = coroutineScope {
    launch { val l = liked(); into.update { it.copy(liked = l) } }
    launch { val l = playlists(); into.update { it.copy(playlists = l) } }
    launch { val l = albums(); into.update { it.copy(albums = l) } }
    launch { val l = artists(); into.update { it.copy(artists = l) } }
    launch { val l = history(); into.update { it.copy(history = l) } }
}

/** Where a song can be added: a playlist on the phone or on the account. */
data class PlaylistChoice(val id: String, val name: String, val local: Boolean)

/**
 * The library both ways: on the phone while signed out (likes, history, playlists), the
 * account's while signed in. Likes, dislikes and "Add to playlist" go to the account when
 * signed in, else stay on the phone.
 */
class LibraryModel(
    context: Context,
    private val services: YtmServices,
    private val account: AccountModel,
    private val scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val api = services.api
    private val likes = Likes.get(context)
    val local = likes.local
    val playlists = likes.playlists

    /** The order each song list was last put in. */
    val sorts = ListSorts(context)

    /** The Library page as it was left. */
    val view = LibraryViews(context)

    /** What is pinned to Home, hidden from it and moved on it. */
    val home = HomePrefs(context)
    val history: StateFlow<List<Track>> = services.history.tracks

    private val _remote = MutableStateFlow(RemoteLibrary())
    val remote: StateFlow<RemoteLibrary> = _remote.asStateFlow()
    private var remoteJob: Job? = null
    private var remoteLoaded = false
    private var podcastsJob: Job? = null

    val signedIn: Boolean get() = account.signedIn

    /** The account's uploaded songs: null until Library › Uploads is first opened. */
    private val _uploads = MutableStateFlow<Load<List<Track>>?>(null)
    val uploads: StateFlow<Load<List<Track>>?> = _uploads.asStateFlow()
    private var uploadsJob: Job? = null

    /** Songs liked on the account, as far as this run knows (the Liked list, and likes made here). */
    private val remoteLiked = likes.onAccount
    private val remoteDisliked = likes.dislikedOnAccount

    /** The liked song ids to show: the account's while signed in, else the phone's. */
    val liked: StateFlow<Set<String>> = combine(account.state, local.liked, remoteLiked) { s, l, r ->
        if (s is AccountState.SignedIn) r else l
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    val disliked: StateFlow<Set<String>> = combine(account.state, local.disliked, remoteDisliked) { s, l, r ->
        if (s is AccountState.SignedIn) r else l
    }.stateIn(scope, SharingStarted.Eagerly, emptySet())

    init {
        // Another account or channel: its library is another one.
        scope.launch {
            account.epoch.drop(1).collect {
                remoteJob?.cancel()
                podcastsJob?.cancel()
                remoteLoaded = false
                _remote.value = RemoteLibrary()
                likes.accountChanged()
                uploadsJob?.cancel()
                _uploads.value = null
                if (account.signedIn) loadRemote()
            }
        }
        scope.launch {
            account.state.collect { s -> if (s is AccountState.SignedIn && !remoteLoaded) loadRemote() }
        }
        // A like the account has taken, from here or the notification, shows in the Liked list.
        scope.launch {
            likes.taken.collect { (t, on) ->
                _remote.update { lib ->
                    val r = lib.liked as? Load.Ready ?: return@update lib
                    val list = if (on) listOf(t) + r.value.filter { it.id != t.id } else r.value.filter { it.id != t.id }
                    lib.copy(liked = Load.Ready(list))
                }
            }
        }
    }

    private suspend fun <T> io(block: suspend CoroutineScope.() -> T): T = withContext(Dispatchers.IO, block)

    private suspend fun <T> loadOf(block: suspend () -> T): Load<T> = try {
        Load.Ready(io { block() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Load.Failed(AppModel.messageFor(e))
    }

    /** Loads (or reloads) the account's library. */
    fun loadRemote() {
        if (!account.signedIn) return
        remoteLoaded = true
        remoteJob?.cancel()
        _remote.value = RemoteLibrary()
        remoteJob = scope.launch {
            loadRemoteParts(
                _remote,
                liked = {
                    val l = loadOf { api.playlist("LM").tracks }
                    (l as? Load.Ready)?.let { r -> likes.accountLists(r.value.map { t -> t.id }) }
                    l
                },
                playlists = { loadOf { api.savedPlaylists() } },
                albums = { loadOf { api.savedAlbums() } },
                artists = { loadOf { api.subscribedArtists() } },
                history = { loadOf { api.history() } },
            )
        }
    }

    /** Changes the loaded account library in place (a playlist deleted, an album saved) so the lists show it at once. */
    fun editRemote(f: (RemoteLibrary) -> RemoteLibrary) {
        _remote.update(f)
    }

    /** Asks for the saved playlists again, quietly: the lists keep what they show until the answer is there. */
    fun reloadPlaylists() {
        if (!account.signedIn) return
        scope.launch { val l = loadOf { api.savedPlaylists() }; if (l is Load.Ready) _remote.update { it.copy(playlists = l) } }
    }

    /** Asks for the saved albums again, quietly. */
    fun reloadAlbums() {
        if (!account.signedIn) return
        scope.launch { val l = loadOf { api.savedAlbums() }; if (l is Load.Ready) _remote.update { it.copy(albums = l) } }
    }

    /** Loads the saved podcasts when they are not there yet, or again with [again]; what is there stays until the answer. */
    fun loadPodcasts(again: Boolean = false) {
        if (!account.signedIn || (!again && (podcastsJob?.isActive == true || _remote.value.podcasts is Load.Ready))) return
        podcastsJob?.cancel()
        if (_remote.value.podcasts is Load.Failed) _remote.update { it.copy(podcasts = Load.Loading) }
        podcastsJob = scope.launch {
            val l = loadOf { api.savedPodcasts() }
            _remote.update { if (l is Load.Ready || it.podcasts !is Load.Ready) it.copy(podcasts = l) else it }
        }
    }

    /** Loads the uploads the first time they are asked for, or again with [again]. */
    fun loadUploads(again: Boolean = false) {
        if (!account.signedIn) return
        if (!again && _uploads.value != null) return
        uploadsJob?.cancel()
        _uploads.value = Load.Loading
        uploadsJob = scope.launch { _uploads.value = loadOf { api.uploads() } }
    }

    /** Deletes the upload [videoId] (its entity [entityId]) from the account; [done] hears whether it went. */
    fun deleteUpload(videoId: String, entityId: String, done: (Boolean) -> Unit) {
        scope.launch {
            val ok = try {
                io { api.deleteUpload(entityId) }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (ok) {
                _uploads.update { l -> (l as? Load.Ready)?.let { r -> Load.Ready(r.value.filter { it.id != videoId }) } ?: l }
            }
            done(ok)
        }
    }

    /** Fills in the titles of likes an older version kept as bare ids. */
    fun fillOldLikes() {
        val ids = local.bareIds.take(50)
        if (ids.isEmpty()) return
        scope.launch {
            for (id in ids) {
                val t = try {
                    io { api.next(id).let { n -> n.tracks.getOrNull(n.selected) ?: n.tracks.firstOrNull { it.id == id } } }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (t != null && t.id == id) local.fill(t)
            }
        }
    }

    // ------------------------------------------------------------------ ratings

    /** Likes or unlikes [t]; returns whether it is liked now. [onError] hears a failed account change. */
    fun toggleLike(t: Track, onError: (Int) -> Unit): Boolean {
        if (!account.signedIn) return local.toggleLike(t)
        return likes.toggleOnAccount(t, onError)
    }

    /**
     * Dislikes [t] or takes the dislike back; whether it is disliked now. [saved] hears that the
     * change is kept (on the account once it has said so; at once on the phone).
     */
    fun toggleDislike(t: Track, onError: (Int) -> Unit, saved: () -> Unit = {}): Boolean {
        if (!account.signedIn) return local.toggleDislike(t.id).also { saved() }
        val on = t.id !in remoteDisliked.value
        val wasLiked = t.id in remoteLiked.value
        setRemote(t.id, liked = if (on) false else null, disliked = on)
        scope.launch {
            try {
                io { if (on) api.dislike(t.id) else api.setLike(t.id, false) }
                saved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setRemote(t.id, liked = wasLiked, disliked = !on)
                onError(AppModel.messageFor(e))
            }
        }
        return on
    }

    private fun setRemote(id: String, liked: Boolean?, disliked: Boolean?) {
        liked?.let { remoteLiked.value = if (it) remoteLiked.value + id else remoteLiked.value - id }
        disliked?.let { remoteDisliked.value = if (it) remoteDisliked.value + id else remoteDisliked.value - id }
    }

    // ------------------------------------------------------------------ playlists

    /** The playlists a song can go into: the account's while signed in, else the phone's. */
    fun choices(): List<PlaylistChoice> = if (account.signedIn) {
        (_remote.value.playlists as? Load.Ready)?.value.orEmpty()
            .mapNotNull { c -> (c.target as? io.github.grapedjuice.ytmrs.innertube.Target.Playlist)?.let { PlaylistChoice(it.id, c.title, false) } }
            // Liked Music and the like are not edited by hand.
            .filter { it.id != "LM" && !it.id.startsWith("RD") && it.id != "SE" && !Podcasts.isShow(it.id) }
    } else {
        playlists.all.value.map { PlaylistChoice(it.id, it.name, true) }
    }

    /**
     * Adds [t] to [to]; [done] gets the toast's words. On the account, a playlist that has the
     * song already adds nothing and [duplicate] is called instead, for the listener to choose
     * ([addAnyway]); without [duplicate] the song is left out and the toast says so.
     */
    fun addTo(to: PlaylistChoice, t: Track, duplicate: (() -> Unit)? = null, done: (String) -> Unit) {
        if (to.local) {
            val added = playlists.add(to.id, t)
            done(app.getString(if (added) R.string.toast_added_to_playlist else R.string.toast_already_in_playlist, to.name))
            return
        }
        scope.launch {
            try {
                val how = if (duplicate != null) Dedupe.Check else Dedupe.Drop
                when (io { api.addToPlaylist(to.id, listOf(t.id), how) }) {
                    AddResult.Added -> done(app.getString(R.string.toast_added_to_playlist, to.name))
                    AddResult.HasDuplicates -> duplicate?.invoke() ?: done(app.getString(R.string.toast_already_in_playlist, to.name))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                done(app.getString(AppModel.messageFor(e)))
            }
        }
    }

    /**
     * Adds [tracks] to every one of [to], leaving out the ones a playlist has already; [done]
     * gets the toast's words: what went in, or why nothing did.
     */
    fun addAll(to: List<PlaylistChoice>, tracks: List<Track>, done: (String) -> Unit) {
        val songs = tracks.distinctBy { it.id }
        if (to.isEmpty() || songs.isEmpty()) return
        scope.launch {
            var took = 0
            var added = 0
            var why: Int? = null
            for (p in to) {
                val n = if (p.local) {
                    playlists.addAll(p.id, songs)
                } else {
                    try {
                        // YouTube Music does not say how many it had.
                        io { api.addToPlaylist(p.id, songs.map { it.id }, Dedupe.Drop) }
                        songs.size
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        why = AppModel.messageFor(e)
                        0
                    }
                }
                if (n > 0) took++
                added = maxOf(added, n)
            }
            val one = to.singleOrNull()?.name
            done(
                when {
                    took > 0 && one != null -> app.resources.getQuantityString(R.plurals.toast_n_added, added, added, one)
                    took > 0 -> app.resources.getQuantityString(R.plurals.toast_added_to_playlists, took, took)
                    why != null -> app.getString(why)
                    one != null -> app.getString(R.string.toast_already_in_playlist, one)
                    else -> app.getString(R.string.toast_all_in_playlists)
                },
            )
        }
    }

    /** Adds [t] to [to] again, though it has it (the listener said to). */
    fun addAnyway(to: PlaylistChoice, t: Track, done: (String) -> Unit) {
        scope.launch {
            try {
                io { api.addToPlaylist(to.id, listOf(t.id), Dedupe.Add) }
                done(app.getString(R.string.toast_added_to_playlist, to.name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                done(app.getString(AppModel.messageFor(e)))
            }
        }
    }

    /** A new playlist named [name] holding [t] (when given), on the account or the phone. */
    fun createWith(name: String, t: Track?, done: (String) -> Unit) = createWith(name, listOfNotNull(t), done)

    /** The same holding all of [tracks]. */
    fun createWith(name: String, tracks: List<Track>, done: (String) -> Unit) {
        if (PlaylistOps.cleanName(name).isEmpty()) return
        if (!account.signedIn) {
            playlists.create(name, tracks)
            done(app.getString(R.string.toast_playlist_created, PlaylistOps.cleanName(name)))
            return
        }
        scope.launch {
            try {
                io { api.createPlaylist(PlaylistOps.cleanName(name), tracks.map { it.id }) }
                done(app.getString(R.string.toast_playlist_created, PlaylistOps.cleanName(name)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                done(app.getString(AppModel.messageFor(e)))
            }
            // The new one shows in the list once YouTube Music has it. After a failure too: it may
            // have been made and only the answer lost, and then nobody has to make it again.
            reloadPlaylists()
        }
    }

    // ------------------------------------------------------------------ artists

    private val subs = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    /** Subscriptions changed in this run, by channel id (the page's own state is used otherwise). */
    val subscriptions: StateFlow<Map<String, Boolean>> = subs.asStateFlow()

    fun setSubscribed(channelId: String, on: Boolean, onError: (Int) -> Unit) {
        val before = subs.value[channelId]
        subs.value = subs.value + (channelId to on)
        scope.launch {
            try {
                io { api.setSubscribed(channelId, on) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                subs.value = if (before == null) subs.value - channelId else subs.value + (channelId to before)
                onError(AppModel.messageFor(e))
            }
        }
    }
}
