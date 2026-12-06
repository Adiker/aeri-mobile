package io.github.grapedjuice.ytmrs.ui

import io.github.grapedjuice.ytmrs.innertube.ArtistPage
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.innertube.SearchResults
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.innertube.Track

/**
 * "Hide explicit", for every kind of list the app shows: each list of songs goes through one
 * of these before it is drawn. Playing a list goes through the player, which leaves them out
 * on its own (see `PlayerController.play`), as do autoplay's additions.
 */
object Explicit {
    fun shown(t: Track): Boolean = !t.explicit

    fun shown(c: Card): Boolean = (c.target as? Target.Song)?.track?.explicit != true

    fun tracks(l: List<Track>, hide: Boolean): List<Track> = if (hide) l.filter(::shown) else l

    fun cards(l: List<Card>, hide: Boolean): List<Card> = if (hide) l.filter(::shown) else l

    /**
     * How many songs of [l] "Hide explicit" leaves out when that is every one of them (a page
     * that would show nothing and play nothing, so it says why); 0 when any is left, or none hidden.
     */
    fun allHidden(l: List<Track>, hide: Boolean): Int = if (hide && l.isNotEmpty() && l.none(::shown)) l.size else 0

    /** A list of songs or cards, as a filtered search pages them. */
    fun items(l: List<*>, hide: Boolean): List<*> = if (hide) l.filter { x -> !(x is Track && !shown(x)) && !(x is Card && !shown(x)) } else l

    fun search(r: SearchResults, hide: Boolean): SearchResults =
        if (!hide) r else r.copy(songs = r.songs.filter(::shown), videos = r.videos.filter(::shown))

    fun artist(p: ArtistPage, hide: Boolean): ArtistPage =
        if (!hide) p else p.copy(topSongs = p.topSongs.filter(::shown), shelves = p.shelves.map { s -> s.copy(cards = s.cards.filter(::shown)) })

    fun home(page: HomePage, hide: Boolean): HomePage = if (!hide) page else page.copy(
        shelves = page.shelves.map { s ->
            when (val k = s.kind) {
                is ShelfKind.Songs -> s.copy(kind = k.copy(tracks = k.tracks.filter(::shown)))
                is ShelfKind.Cards -> s.copy(kind = ShelfKind.Cards(k.cards.filter(::shown)))
            }
        }.filter { s ->
            when (val k = s.kind) {
                is ShelfKind.Songs -> k.tracks.isNotEmpty()
                is ShelfKind.Cards -> k.cards.isNotEmpty()
            }
        },
    )
}
