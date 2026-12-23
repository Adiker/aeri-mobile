package io.github.grapedjuice.ytmrs.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.grapedjuice.ytmrs.innertube.ArtistPage
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.innertube.Link
import io.github.grapedjuice.ytmrs.innertube.SearchResults
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.Hidden
import io.github.grapedjuice.ytmrs.player.YtmServices

/**
 * What the lists leave out: explicit songs while those are hidden, and songs by a hidden artist.
 * Every list of songs or cards goes through it before it is drawn. Playing a list goes through
 * the player, which leaves them out on its own (`PlayerController.play`, `HiddenSkip`), as do
 * autoplay's additions. A song hidden itself (Hide song) stays in its lists, dimmed.
 */
@Immutable
data class ContentFilter(
    val explicit: Boolean = false,
    val hidden: Hidden = Hidden.NONE,
) {
    /** Nothing is left out. */
    val off: Boolean get() = !explicit && hidden.artists.isEmpty()

    fun shows(t: Track): Boolean = !(explicit && t.explicit) && !hidden.byArtist(t)

    /** [t] is drawn dimmed where it is listed: playback goes past it. */
    fun dims(t: Track): Boolean = hidden.hides(t)

    fun shows(c: Card): Boolean = (c.target as? Target.Song)?.let { shows(it.track) } ?: true

    /** For what YouTube Music offers by itself (Home, Related, moods): a hidden artist's albums and own card go too. */
    fun offers(c: Card): Boolean = shows(c) && when (val t = c.target) {
        is Target.Artist -> !hidden.artist(t.id)
        is Target.Album -> c.links.none { hidden.artist(it.id) }
        else -> true
    }

    fun tracks(l: List<Track>): List<Track> = if (off) l else l.filter(::shows)

    fun cards(l: List<Card>): List<Card> = if (off) l else l.filter(::shows)

    /** A list of songs or cards, as a filtered search pages them. */
    fun items(l: List<*>): List<*> = if (off) l else l.filter { x -> (x as? Track)?.let(::shows) ?: (x as? Card)?.let(::shows) ?: true }

    /** An artist or album searched for by name still shows, so a hidden artist's page can be reached. */
    fun search(r: SearchResults): SearchResults = if (off) r else r.copy(songs = tracks(r.songs), videos = tracks(r.videos))

    /** An artist's page. A hidden artist's own page still lists their songs ([forPageOf]). */
    fun artist(p: ArtistPage): ArtistPage =
        if (off) p else p.copy(topSongs = tracks(p.topSongs), shelves = p.shelves.map { s -> s.copy(cards = cards(s.cards)) })

    fun home(page: HomePage): HomePage = if (off) page else page.copy(shelves = shelves(page.shelves))

    /** Shelves of what YouTube Music offers; one left empty goes. */
    fun shelves(l: List<Shelf>): List<Shelf> = if (off) l else l.mapNotNull(::shelf)

    private fun shelf(s: Shelf): Shelf? = when (val k = s.kind) {
        is ShelfKind.Songs -> tracks(k.tracks).takeIf { it.isNotEmpty() }?.let { s.copy(kind = k.copy(tracks = it)) }
        is ShelfKind.Cards -> k.cards.filter(::offers).takeIf { it.isNotEmpty() }?.let { s.copy(kind = ShelfKind.Cards(it)) }
    }

    /** For a page by [by] with [tracks]: a hidden artist's own page, album or list shows their songs. */
    fun forPageOf(by: List<Link>, tracks: List<Track>): ContentFilter = if (hidden.owns(by, tracks)) withArtists() else this

    /** For an artist's own page, whichever of their ids is the hidden one. */
    fun forArtist(p: ArtistPage): ContentFilter = if (hiddenArtist(p)) withArtists() else this

    private fun withArtists() = copy(hidden = hidden.copy(artists = emptyMap()))

    fun hiddenArtist(p: ArtistPage): Boolean = hidden.artists.isNotEmpty() && idsOf(p).any(hidden::artist)

    /**
     * How many songs of [l] "Hide explicit" leaves out when that is every one of them (a page
     * that would show nothing and play nothing, so it says why); 0 when any is left, or none hidden.
     */
    fun allExplicit(l: List<Track>): Int = if (explicit && l.isNotEmpty() && l.all { it.explicit }) l.size else 0

    companion object {
        /** Every channel id artist [p] goes by. */
        fun idsOf(p: ArtistPage): List<String> = Hidden.artistIds(p.id, p.name, p.channelId, p.topSongs)
    }
}

/** What the lists leave out now. */
val LocalContentFilter = compositionLocalOf { ContentFilter() }

/** Follows the settings and the hidden list. */
@Composable
internal fun rememberContentFilter(services: YtmServices): ContentFilter {
    val explicit by services.playbackPrefs.hideExplicit.collectAsState()
    val hidden by services.hidden.state.collectAsState()
    return remember(explicit, hidden) { ContentFilter(explicit, hidden) }
}
