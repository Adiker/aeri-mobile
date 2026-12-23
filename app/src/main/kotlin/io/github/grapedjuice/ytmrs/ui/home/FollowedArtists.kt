package io.github.grapedjuice.ytmrs.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.ui.CardItem
import io.github.grapedjuice.ytmrs.ui.CardStrip
import io.github.grapedjuice.ytmrs.ui.MorePill
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SectionTitle
import io.github.grapedjuice.ytmrs.ui.openCard

/** How many are in the row; the rest are behind More. */
private const val ARTISTS_SHOWN = 12

/** The artists the account follows, from its library: on Home itself, not on a mood's feed. */
internal val artistsSection = HomeSection { feed ->
    val artists = feed.artists
    if (feed.layout == null || artists.isEmpty()) return@HomeSection
    val ui = feed.ui
    val menu = feed.cardMenu
    val m = feed.next()
    val top = feed.headingTop()
    item(key = "title/artists", contentType = "title") {
        val title = stringResource(R.string.artists_you_follow)
        val more: (@Composable () -> Unit)? = if (artists.size > ARTISTS_SHOWN) ({ MorePill { ui.go(Route.Cards(title, artists)) } }) else null
        SectionTitle(title, m.padding(top = top, bottom = 10.dp), trailing = more)
    }
    item(key = "artists") {
        val shown: List<Card> = remember(artists) { artists.take(ARTISTS_SHOWN) }
        val word = stringResource(R.string.kind_artist)
        Box(m) {
            CardStrip(shown) { c -> CardItem(c, onLongClick = { menu(c) }, under = word, onClick = { o -> openCard(c, ui, o) }) }
        }
    }
}
