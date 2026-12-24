package io.github.grapedjuice.ytmrs.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.ui.CardRow
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.MorePill
import io.github.grapedjuice.ytmrs.ui.Origin
import io.github.grapedjuice.ytmrs.ui.SectionTitle
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.openCard
import io.github.grapedjuice.ytmrs.ui.routeForMore

/** The mixes made for the listener. */
internal val mixesSection = HomeSection { feed -> feed.layout?.mixes?.let { shelf(feed, it, "mixes") } }

/** One shelf: its heading, with More when there is more of it, and its cards. */
internal fun LazyListScope.shelf(feed: HomeFeed, shelf: Shelf, key: String) {
    val ui = feed.ui
    val menu = feed.cardMenu
    val m = feed.next()
    val head = feed.heading(m)
    val look = shelf.look
    item(key = "title/$key", contentType = "title") { SectionTitle(shelf.title, head, trailing = moreOf(shelf, ui)) }
    item(key = key, contentType = look) { Box(m) { ShelfRow(shelf, look, feed.model.videoLengths, menu) } }
}

/** The heading's More, when YouTube Music has a page with the whole shelf. */
internal fun moreOf(shelf: Shelf, ui: Ui): (@Composable () -> Unit)? {
    val ref = shelf.more ?: return null
    return { MorePill { ui.go(routeForMore(ref, shelf.title, null)) } }
}

@Composable
private fun ShelfRow(shelf: Shelf, look: ShelfLook, lengths: VideoLengths, onLongPress: (Card) -> Unit) {
    val ui = LocalUi.current
    val cards = remember(shelf) { shelf.cards() }
    val open: (Card, Origin?) -> Unit = { c, o -> openCard(c, ui, o) }
    when (look) {
        ShelfLook.Mixes -> MixRow(cards, onLongPress, open)
        ShelfLook.Videos -> VideoRow(cards, lengths, onLongPress, open)
        ShelfLook.Covers -> CardRow(cards, onLongPress = onLongPress, onOpen = open)
    }
}
