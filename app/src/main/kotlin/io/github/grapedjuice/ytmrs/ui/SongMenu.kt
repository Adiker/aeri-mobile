package io.github.grapedjuice.ytmrs.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.episode
import io.github.grapedjuice.ytmrs.player.DownloadStatus
import io.github.grapedjuice.ytmrs.ui.home.pinSongItem
import kotlin.math.roundToInt

/**
 * A row of a song's menu. [row] draws it: the song, and its list index when the menu was opened
 * on a row of Up next (null for a song from anywhere else). [show] says whether this song has it.
 */
internal class SongMenuItem(
    /** Its place, lowest first. The rows here are ten apart, so one from a feature's own file fits between any two. */
    val order: Int,
    val show: (ui: Ui, track: Track, queued: Int?) -> Boolean = { _, _, _ -> true },
    val row: @Composable (ui: Ui, track: Track, queued: Int?) -> Unit,
)

/** Every row of a song's menu. */
internal val songMenuItems: List<SongMenuItem> = listOf(
    SongMenuItem(10) { ui, track, queued ->
        if (queued != null) {
            MenuItem(Icons.ListStart, stringResource(R.string.play_next)) { ui.closeSheet(); ui.queuedPlayNext(queued, track) }
        } else {
            MenuItem(Icons.ListStart, stringResource(R.string.play_next)) { ui.closeSheet(); ui.playNext(track) }
        }
    },
    SongMenuItem(20) { ui, track, queued ->
        if (queued != null) {
            MenuItem(Icons.ListX, stringResource(R.string.remove_from_queue)) { ui.closeSheet(); ui.queuedRemove(queued, track) }
        } else {
            MenuItem(Icons.ListPlus, stringResource(R.string.add_to_queue)) { ui.closeSheet(); ui.addToQueue(track) }
        }
    },
    SongMenuItem(30) { ui, track, _ ->
        MenuItem(Icons.PlaylistAdd, stringResource(R.string.add_to_playlist)) { ui.closeSheet(); ui.addToPlaylist(track) }
    },
    pinSongItem,
    SongMenuItem(40) { _, _, _ ->
        Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(Ytm.line))
    },
    SongMenuItem(50) { ui, track, _ -> LikeRow(ui, track) },
    SongMenuItem(60) { ui, track, _ ->
        val album = track.album?.takeIf { it.id != null }
        MenuItem(Icons.Disc, stringResource(R.string.go_to_album), enabled = album != null) { ui.closeAll(); ui.goToAlbum(track) }
    },
    SongMenuItem(70) { ui, track, _ ->
        val artist = track.artists.firstOrNull { it.id != null }
        MenuItem(if (track.episode) Icons.ListMusic else Icons.User, stringResource(if (track.episode) R.string.go_to_podcast else R.string.go_to_artist), enabled = artist != null) { ui.closeAll(); ui.goToArtist(track) }
    },
    SongMenuItem(80, show = { _, track, _ -> !track.episode }) { ui, track, _ ->
        MenuItem(Icons.Radio, stringResource(R.string.start_radio)) {
            ui.closeSheet()
            ui.player.play(track)
            ui.toast(ui.string(R.string.toast_radio, track.title))
        }
    },
    SongMenuItem(90, show = { _, track, _ -> track.artists.isNotEmpty() && !track.episode }) { ui, track, _ ->
        MenuItem(Icons.Ban, stringResource(R.string.dont_recommend_artist)) { ui.closeSheet(); ui.banArtist(track) }
    },
    hideSongItem,
    hideArtistItem,
    SongMenuItem(100) { ui, track, _ -> DownloadMenuItem(ui, track) },
    SongMenuItem(110, show = { ui, track, _ -> track.uploadEntity != null && ui.library.signedIn }) { ui, track, _ ->
        MenuItem(Icons.Trash, stringResource(R.string.delete_upload)) { ui.closeSheet(); ui.deleteUpload(track) }
    },
    SongMenuItem(120) { ui, track, _ -> SpeedMenuItem(ui, track) },
    SongMenuItem(125) { ui, track, _ -> RepeatPartMenuItem(ui, track) },
    SongMenuItem(130) { ui, track, _ ->
        MenuItem(Icons.Info, stringResource(R.string.song_info)) { ui.openSongInfo(track) }
    },
    SongMenuItem(140, show = { _, track, _ -> !track.uploaded }) { ui, track, _ ->
        MenuItem(Icons.Share, stringResource(R.string.share)) { ui.closeSheet(); ui.share(track) }
    },
).sortedBy { it.order }

/**
 * A song's menu: Play next, Add to queue, Add to playlist, Like and Dislike, Go to album and artist (on the
 * way), Start radio, Don't recommend this artist, Download (or its progress, or Remove
 * download), Share. An upload has Delete upload instead of Download and Share.
 *
 * Opened on a row of Up next ([queued], its list index), the song is in the queue already:
 * Play next moves that row up instead of adding the song again, and Remove from queue stands
 * where Add to queue would.
 */
@Composable
internal fun SongMenu(ui: Ui, track: Track, queued: Int? = null) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = sheetBottom())) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(track.thumbs, 56.dp, Modifier.size(56.dp), Ytm.corners.thumb(12))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Ytm.text, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(track.artistLine.takeIf { it.isNotEmpty() }, track.album?.name).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, color = Ytm.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ytm.line))
        Spacer(Modifier.height(6.dp))
        for (item in songMenuItems) {
            if (item.show(ui, track, queued)) item.row(ui, track, queued)
        }
    }
}

/** Like and Dislike, side by side. */
@Composable
private fun LikeRow(ui: Ui, track: Track) {
    val liked by ui.library.liked.collectAsState()
    val disliked by ui.library.disliked.collectAsState()
    val isLiked = track.id in liked
    val isDisliked = track.id in disliked
    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MenuToggle(if (isLiked) Icons.HeartFilled else Icons.Heart, stringResource(if (isLiked) R.string.liked else R.string.like), isLiked, Modifier.weight(1f)) { ui.toggleLike(track) }
        MenuToggle(if (isDisliked) Icons.ThumbsDownFilled else Icons.ThumbsDown, stringResource(R.string.dislike), isDisliked, Modifier.weight(1f)) { ui.toggleDislike(track) }
    }
}

/** Download, its progress while it runs, or Remove download. */
@Composable
private fun DownloadMenuItem(ui: Ui, track: Track) {
    val downloads by ui.offline.states.collectAsState()
    val dl = downloads[track.id]
    when {
        dl == null -> MenuItem(Icons.Download, stringResource(R.string.download)) { ui.closeSheet(); ui.download(listOf(track)) }
        dl.status == DownloadStatus.Done -> MenuItem(Icons.CircleCheck, stringResource(R.string.remove_download)) { ui.closeSheet(); ui.removeDownload(track) }
        else -> {
            val label = when (dl.status) {
                DownloadStatus.Downloading -> stringResource(R.string.downloading_percent, (dl.fraction * 100).roundToInt())
                DownloadStatus.Failed -> stringResource(R.string.download_failed_retry)
                else -> stringResource(R.string.download_queued)
            }
            if (dl.status == DownloadStatus.Failed) {
                MenuItem(Icons.Download, label) { ui.closeSheet(); ui.download(listOf(track)) }
            } else {
                MenuItem(Icons.Download, label, trailing = { DownloadMark(dl, Modifier.size(22.dp)) }) { ui.closeSheet(); ui.removeDownload(track) }
            }
        }
    }
}
