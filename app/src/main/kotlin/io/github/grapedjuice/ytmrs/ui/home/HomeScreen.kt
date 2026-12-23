package io.github.grapedjuice.ytmrs.ui.home

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.Chip
import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.innertube.ShelfKind
import io.github.grapedjuice.ytmrs.innertube.Track
import io.github.grapedjuice.ytmrs.player.PlayerController
import io.github.grapedjuice.ytmrs.player.PlayerState
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.State
import io.github.grapedjuice.ytmrs.ui.AppModel
import io.github.grapedjuice.ytmrs.ui.Cascade
import io.github.grapedjuice.ytmrs.ui.Load
import io.github.grapedjuice.ytmrs.ui.LocalContentFilter
import io.github.grapedjuice.ytmrs.ui.LocalUi
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.cascade
import io.github.grapedjuice.ytmrs.ui.dockPadding
import io.github.grapedjuice.ytmrs.ui.openCardMenu
import io.github.grapedjuice.ytmrs.ui.rememberCascade

/** Home's parts, picked from the feed: the "Listen again" grid, the speed dial, and the other shelves. */
internal class HomeLayout(page: HomePage) {
    /** The first song shelf (Quick picks): the speed dial. */
    val dialShelf: Shelf? = page.shelves.firstOrNull { it.kind is ShelfKind.Songs }
    val dial: List<Track> = (dialShelf?.kind as? ShelfKind.Songs)?.tracks?.take(8).orEmpty()

    /** The first shelf of playable square cards ("Listen again"): the compact grid, up to 6 columns of 4. */
    val listenShelf: Shelf? = page.shelves.firstOrNull { s ->
        val k = s.kind
        k is ShelfKind.Cards && k.cards.count { !it.round } >= 3
    }
    val listen: List<Card> = (listenShelf?.kind as? ShelfKind.Cards)?.cards?.take(24).orEmpty()

    val rest: List<Shelf> = page.shelves.filter { it !== dialShelf && it !== listenShelf }

    /** The feed has nothing to show, and no more is on its way. */
    val empty: Boolean = dial.isEmpty() && listen.isEmpty() && rest.isEmpty() && page.continuation == null
}

/**
 * What Home's sections are made from: the feed as it stands, what plays, and what touches do.
 * Made afresh each time the list is built.
 */
internal class HomeFeed(
    val model: AppModel,
    val player: PlayerController,
    val state: PlayerState,
    val ui: Ui,
    val home: Load<HomePage>,
    /** The feed's parts, once it is there. */
    val layout: HomeLayout?,
    /** Read inside an item, so that only the item follows it. */
    val online: State<Boolean>,
    /** The mood chips, and whether they have cascaded in already. */
    val chips: List<Chip>,
    val chipsSettled: Boolean,
    val pick: (String?) -> Unit,
    /** Opens a song's menu, or an album's, playlist's or artist's. */
    val menu: (Track) -> Unit,
    val cardMenu: (Card) -> Unit,
    private val cascade: Cascade,
) {
    private var block = 0

    /** For a section's next block, heading and content alike: it comes in one step after the one before it. */
    fun next(): Modifier = Modifier.cascade(cascade, block++)
}

/**
 * One section of Home. [items] adds it to the list, or adds nothing when there is nothing to
 * show. It runs as the list is built, so it only picks; state is collected inside an `item`.
 */
internal class HomeSection(val items: LazyListScope.(HomeFeed) -> Unit)

/** Home, from the top. A new section goes in its place here, one line. */
private val homeSections: List<HomeSection> = listOf(
    headerSection,
    offlineSection,
    chipsSection,
    statusSection,
    listenAgainSection,
    speedDialSection,
    shelvesSection,
)

@Composable
fun HomeScreen(model: AppModel, player: PlayerController, state: PlayerState, list: LazyListState) {
    val home by model.home.collectAsState()
    val page = (home as? Load.Ready)?.value
    // Worked out once per page, not on every recomposition.
    val filter = LocalContentFilter.current
    val layout = remember(page, filter) { page?.let { HomeLayout(filter.home(it)) } }
    val ui = LocalUi.current
    val menu: (Track) -> Unit = { ui.openMenu(it) }
    // A song's menu, or an album's, playlist's or artist's.
    val cardMenu: (Card) -> Unit = { c -> ui.openCardMenu(c) }
    // The blocks (chips, listen again, speed dial, shelves) cascade in when a feed arrives.
    // Which feed shows (Home or a mood chip's) and how it starts: more shelves arriving under it, or
    // the same feed sent again, appear in place; another feed cascades in, once.
    val feedKey = remember(page) { page?.let { p -> listOf(p.chips.firstOrNull { it.selected }?.params, p.shelves.firstOrNull()?.title) } }
    val cascade = rememberCascade(feedKey)
    // The chips stay put while a mood loads, the tapped one lit; only the feed under them swaps.
    var chips by remember { mutableStateOf(page?.chips.orEmpty()) }
    if (page != null && page.chips.isNotEmpty() && page.chips != chips) chips = page.chips
    // They cascade in with the first feed only.
    var firstFeed by remember { mutableStateOf<Any?>(null) }
    var chipsSettled by remember { mutableStateOf(false) }
    if (feedKey != null) {
        if (firstFeed == null) firstFeed = feedKey else if (feedKey != firstFeed) chipsSettled = true
    }
    val pick: (String?) -> Unit = { params ->
        chips = chips.map { it.copy(selected = it.params == params && !it.selected) }
        model.loadHome(params)
    }
    val online = model.services.online.collectAsState()
    LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = dockPadding()) {
        val now = home
        val feed = HomeFeed(
            model, player, state, ui, now, if (now is Load.Ready) layout else null, online,
            chips, chipsSettled, pick, menu, cardMenu, cascade,
        )
        for (section in homeSections) section.items(this, feed)
    }
}
