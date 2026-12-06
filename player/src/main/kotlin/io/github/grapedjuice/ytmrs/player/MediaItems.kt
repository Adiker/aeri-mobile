package io.github.grapedjuice.ytmrs.player

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.Thumb
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.innertube.coverUrl

/** Request extra: when this song is played alone, its radio follows it. */
internal const val EXTRA_RADIO = "ytmrs.radio"

// Metadata extras: they travel with the item between the UI and the service.
private const val EXTRA_ORIGIN = "ytmrs.origin"
private const val EXTRA_EXPLICIT = "ytmrs.explicit"
private const val EXTRA_ARTIST_IDS = "ytmrs.artistIds"
private const val EXTRA_ARTIST_NAMES = "ytmrs.artistNames"
private const val EXTRA_ALBUM_ID = "ytmrs.albumId"
private const val EXTRA_VIDEO = "ytmrs.video"
private const val EXTRA_UPLOAD = "ytmrs.upload"

/**
 * Why a song is in the queue: the list that was played ([Context]), added by the person with
 * Play next or Add to queue ([User]), or the radio that goes on after the list ([Auto]).
 */
enum class Origin { Context, User, Auto }

/**
 * The player's item for a song: its id, and what the notification and lock screen show.
 * The stream itself is found when the song is prepared ([ResolvingMediaSource]).
 */
fun Track.toMediaItem(radio: Boolean = false, origin: Origin = Origin.Context): MediaItem {
    val extras = Bundle().apply {
        putInt(EXTRA_ORIGIN, origin.ordinal)
        putBoolean(EXTRA_EXPLICIT, explicit)
        putBoolean(EXTRA_VIDEO, video)
        putStringArray(EXTRA_ARTIST_IDS, artists.map { it.id.orEmpty() }.toTypedArray())
        putStringArray(EXTRA_ARTIST_NAMES, artists.map { it.name }.toTypedArray())
        album?.id?.let { putString(EXTRA_ALBUM_ID, it) }
        uploadEntity?.let { putString(EXTRA_UPLOAD, it) }
    }
    val meta = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artistLine)
        .setAlbumTitle(album?.name)
        .setArtworkUri(coverUrl(thumbs, 1200)?.toUri())
        .setDurationMs(duration?.let { it * 1000L })
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
        .setExtras(extras)
        .build()
    val request = MediaItem.RequestMetadata.Builder()
        .setExtras(Bundle().apply { putBoolean(EXTRA_RADIO, radio) })
        .build()
    return MediaItem.Builder()
        .setMediaId(id)
        .setUri(ChunkedDataSource.uriFor(id))
        .setMediaMetadata(meta)
        .setRequestMetadata(request)
        .build()
}

/** Why this item is in the queue; items from before origins existed count as the played list. */
val MediaItem.origin: Origin
    get() = mediaMetadata.extras?.getInt(EXTRA_ORIGIN, 0)?.let { Origin.entries.getOrNull(it) } ?: Origin.Context

/** The same item, marked as coming from [origin]. */
fun MediaItem.withOrigin(origin: Origin): MediaItem {
    val extras = Bundle(mediaMetadata.extras ?: Bundle()).apply { putInt(EXTRA_ORIGIN, origin.ordinal) }
    return buildUpon().setMediaMetadata(mediaMetadata.buildUpon().setExtras(extras).build()).build()
}

/** The artists' channel ids, where known (empty strings where not). */
val MediaItem.artistIds: List<String>
    get() = mediaMetadata.extras?.getStringArray(EXTRA_ARTIST_IDS)?.toList().orEmpty()

/** The song back from its queue item, as far as the item knows it. */
fun MediaItem.toTrack(): Track {
    val m = mediaMetadata
    val x = m.extras
    val names = x?.getStringArray(EXTRA_ARTIST_NAMES)?.toList()
        ?: listOfNotNull(m.artist?.toString()?.takeIf { it.isNotEmpty() })
    val ids = x?.getStringArray(EXTRA_ARTIST_IDS)?.toList().orEmpty()
    val artists = names.mapIndexed { i, n -> Link(n, ids.getOrNull(i)?.takeIf { it.isNotEmpty() }) }
    val album = m.albumTitle?.toString()?.let { Link(it, x?.getString(EXTRA_ALBUM_ID)) }
    return Track(
        id = mediaId,
        title = m.title?.toString().orEmpty(),
        artists = artists,
        album = album,
        duration = m.durationMs?.let { (it / 1000).toInt() },
        thumbs = listOfNotNull(m.artworkUri?.toString()?.let { Thumb(it, 1200, 1200) }),
        video = x?.getBoolean(EXTRA_VIDEO) ?: false,
        explicit = x?.getBoolean(EXTRA_EXPLICIT) ?: false,
        uploadEntity = x?.getString(EXTRA_UPLOAD),
    )
}

/** True when any of [track]'s artists is in [banned] (channel ids, or lowercased names for artists without one). */
fun isBanned(artistIds: List<String>, artistNames: List<String>, banned: Set<String>): Boolean {
    if (banned.isEmpty()) return false
    return artistIds.any { it.isNotEmpty() && it in banned } || artistNames.any { name(it) in banned }
}

/** The key a banned artist is kept under when it has no channel id. */
fun name(artist: String): String = "name:" + artist.trim().lowercase()

/** The keys [track]'s artists are banned under: their ids where known, and their names. */
fun banKeys(track: Track): List<String> = track.artists.flatMap { listOfNotNull(it.id, name(it.name)) }

fun Track.isBannedBy(banned: Set<String>): Boolean =
    isBanned(artists.map { it.id.orEmpty() }, artists.map { it.name }, banned)

fun MediaItem.isBannedBy(banned: Set<String>): Boolean {
    val names = mediaMetadata.extras?.getStringArray(EXTRA_ARTIST_NAMES)?.toList().orEmpty()
    return isBanned(artistIds, names, banned)
}
