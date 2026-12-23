package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.YtLink
import io.github.grapedjuice.ytmrs.innertube.YtLinks
import io.github.grapedjuice.ytmrs.player.PlaySource
import io.github.grapedjuice.ytmrs.player.SourceKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Opens whatever [text] holds a link to (see [AppLinks]); false when it holds none. */
fun Ui.openLink(text: String): Boolean {
    val link = AppLinks.parse(text) ?: return false
    openLink(link)
    return true
}

fun Ui.openLink(link: AppLink) {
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

private fun Ui.goToTarget(target: Target) {
    go(AppLinks.route(target) ?: return)
}

/**
 * Plays the song a link names, through the same places a tap on one plays from, so a jam
 * guest's request goes to the host and a host keeps its queue's rules. In a playlist or
 * album the link names, it plays from there (just the song when that list is gone or does
 * not hold it). A guest only asks for the song; starting where the link says is the host's call.
 * The link's start time goes in with the song, so it holds when the app has only just started.
 */
private suspend fun Ui.playLinkedSong(l: YtLink.Song) {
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
private suspend fun Ui.listFor(list: String, songId: String): LinkedList? = try {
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

private suspend fun Ui.playlistName(id: String): String =
    (pages.playlist(id).state.first { it !is Load.Loading } as? Load.Ready)?.value?.head?.title ?: string(R.string.kind_playlist)
