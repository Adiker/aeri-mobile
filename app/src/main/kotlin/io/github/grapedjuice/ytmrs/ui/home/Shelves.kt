package io.github.grapedjuice.ytmrs.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.ItemKind
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Target
import io.github.grapedjuice.ytmrs.player.PlayerController
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.CardRow
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.SectionTitle
import io.github.grapedjuice.ytmrs.ui.openCard

/** The feed's other shelves, one after another. */
internal val shelvesSection = HomeSection { feed ->
    val layout = feed.layout ?: return@HomeSection
    val model = feed.model
    val player = feed.player
    val cardMenu = feed.cardMenu
    for (shelf in layout.rest) {
        val m = feed.next()
        item { SectionTitle(shelf.title, m.padding(top = 24.dp, bottom = 10.dp)) }
        item { Box(m) { ShelfRow(shelf, model, player, cardMenu) } }
    }
}

@Composable
private fun ShelfRow(shelf: Shelf, model: AppModel, player: PlayerController, onLongPress: (Card) -> Unit) {
    val ui = LocalUi.current
    when (val k = shelf.kind) {
        is ShelfKind.Cards -> CardRow(k.cards, onLongPress = onLongPress) { c, o -> openCard(c, ui, o) }
        is ShelfKind.Songs -> {
            val cards = remember(k) { k.tracks.map { t -> Card(t.title, t.artistLine, t.thumbs, Target.Song(t), round = false, kind = ItemKind.Song, detail = t.artistLine) } }
            CardRow(cards, onLongPress = onLongPress) { c, o -> openCard(c, ui, o) }
        }
    }
}
