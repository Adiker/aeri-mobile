package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.AlbumPage
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track

/**
 * Adds [track] to [choice] and says so. On the account, a playlist that has the song already
 * asks first (Add anyway); cancelling leaves it out.
 */
fun Ui.addToChoice(choice: PlaylistChoice, track: Track) {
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

/** Asks, then deletes [track] from the account's uploads; [done] runs once it is gone. */
fun Ui.deleteUpload(track: Track, done: () -> Unit = {}) {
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
fun Ui.removeFromPlaylist(playlistId: String, name: String, track: Track) {
    editor.remove(playlistId, track) { toast(string(it)) }
    toast(string(R.string.toast_removed_from_playlist, name))
}

/** The Edit playlist sheet for one of the account's playlists. */
fun Ui.editPlaylist(playlistId: String, title: String, description: String) {
    askEdit(
        EditAsk(title, description) { newTitle, newDescription, privacy ->
            editor.edit(playlistId, newTitle, newDescription, privacy) { toast(string(it)) }
            toast(string(R.string.toast_playlist_updated))
        },
    )
}

/** Asks, then deletes the account's playlist [playlistId] ([name]); its page closes. */
fun Ui.deletePlaylist(playlistId: String, name: String) {
    ask(
        ConfirmAsk(string(R.string.delete_playlist_title), string(R.string.delete_playlist_body, name), string(R.string.delete_playlist)) {
            if ((nav.top.route as? Route.Playlist)?.id == playlistId) nav.pop()
            editor.delete(playlistId) { ok -> toast(string(if (ok) R.string.toast_playlist_deleted else R.string.delete_playlist_failed, name)) }
        },
    )
}

/** Saves the album [p] to the library, or takes it out. */
fun Ui.saveAlbum(id: String, p: AlbumPage, save: Boolean) {
    val list = p.playlistId
    if (list == null) {
        toast(string(R.string.error_generic))
        return
    }
    editor.save(Target.Album(id), list, editor.albumCard(id, p.title, p.thumbs, p.artists.joinToString(", ") { it.name }), save) { toast(string(it)) }
    toast(string(if (save) R.string.toast_library_saved else R.string.toast_library_removed))
}

/** Saves someone else's playlist to the library, or takes it out. */
fun Ui.savePlaylist(id: String, title: String, thumbs: List<Thumb>, owner: String, save: Boolean) {
    editor.save(Target.Playlist(id), id, editor.playlistCard(id, title, thumbs, owner), save) { toast(string(it)) }
    toast(string(if (save) R.string.toast_library_saved else R.string.toast_library_removed))
}

/** A new playlist, named in a sheet, holding [track] when given. */
fun Ui.newPlaylist(track: Track?) {
    askName(
        NameAsk(context.getString(R.string.new_playlist), "", context.getString(R.string.create)) { name ->
            library.createWith(name, track) { toast(it) }
        },
    )
}
