package io.github.grapedjuice.ytmrs.ui.home

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.innertube.Card
import io.github.grapedjuice.ytmrs.innertube.Shelf
import io.github.grapedjuice.ytmrs.ui.Action
import io.github.grapedjuice.ytmrs.ui.ActionMenu
import io.github.grapedjuice.ytmrs.ui.HideIcons
import io.github.grapedjuice.ytmrs.ui.Icons
import io.github.grapedjuice.ytmrs.ui.Load
import io.github.grapedjuice.ytmrs.ui.PillButton
import io.github.grapedjuice.ytmrs.ui.Route
import io.github.grapedjuice.ytmrs.ui.SettingsPage
import io.github.grapedjuice.ytmrs.ui.Ui
import io.github.grapedjuice.ytmrs.ui.distinctKeys
import io.github.grapedjuice.ytmrs.ui.icon

internal object HomeIcons {
    val Up = icon("up", "M12 19V5", "M5 12l7-7 7 7")
    val Down = icon("down", "M12 5v14", "M19 12l-7 7-7-7")
}

/** What a part of Home is drawn as. */
internal enum class PartKind { Hero, Dial, Mixes, Followed, Forgotten, Artists, TopSongs, Shelf }

/**
 * One titled part of Home, which can be hidden and moved. It goes by [name]: a shelf of the feed
 * by the title YouTube Music gives it, the app's own by a word that stays the same.
 */
internal data class HomePart(
    val kind: PartKind,
    val name: String,
    val title: String,
    /** Its [name], numbered when two shelves have one title: what the order is kept by. */
    val key: String = name,
    val shelf: Shelf? = null,
    /** What the list on Home keeps [shelf]'s place by. */
    val shelfKey: String = "",
)

/** Which parts Home has, and in which order. */
internal object HomeParts {
    const val HERO = "quick_pick"
    const val DIAL = "speed_dial"
    const val FOLLOWED = "artists_you_follow"
    const val FORGOTTEN = "forgotten_favorites"
    const val ARTISTS = "from_your_artists"
    const val TOP_SONGS = "top_songs"

    /** The fewest songs or cards a row of the app's own is shown for. */
    private const val FEWEST = 4

    /** How many of the feed's shelves come before the rows of [ARTISTS] and [TOP_SONGS], which arrive last. */
    private const val BEFORE_LATE = 2

    /**
     * Everything there is to show, in the usual order. [main]: the feed is Home itself, not a
     * mood's. [loaded]: a song is, which the big cards begin with. [word] reads a string.
     */
    fun of(layout: HomeLayout?, main: Boolean, setup: HomeSetup, own: Own, top: TopSongs, followed: List<Card>, loaded: Boolean, word: (Int) -> String): List<HomePart> {
        val out = ArrayList<HomePart>()
        if (layout != null && (loaded || layout.hero.isNotEmpty())) out += HomePart(PartKind.Hero, HERO, word(R.string.quick_pick))
        if (layout?.dial?.isNotEmpty() == true || setup.pins.isNotEmpty()) {
            // Hiding Home's own speed dial leaves a mood's songs where they are.
            out += HomePart(PartKind.Dial, if (main) DIAL else layout?.dialShelf?.title ?: DIAL, word(R.string.speed_dial))
        }
        layout?.mixes?.let { out += HomePart(PartKind.Mixes, it.title, it.title) }
        if (layout != null && followed.isNotEmpty()) out += HomePart(PartKind.Followed, FOLLOWED, word(R.string.artists_you_follow))
        if (own.forgotten.size >= FEWEST) out += HomePart(PartKind.Forgotten, FORGOTTEN, word(R.string.forgotten_favorites))
        val rest = layout?.rest.orEmpty().mapIndexed { i, s -> HomePart(PartKind.Shelf, s.title, s.title, shelf = s, shelfKey = layout!!.restKeys[i]) }
        out += rest.take(BEFORE_LATE)
        if (own.artists.size >= FEWEST) out += HomePart(PartKind.Artists, ARTISTS, word(R.string.from_your_artists))
        // A chart goes by its own name: only the charts page's songs are the week's.
        if (layout != null && top.songs.size >= TopSongs.SHOWN) out += HomePart(PartKind.TopSongs, TOP_SONGS, top.list?.title ?: word(R.string.top_songs_week))
        out += rest.drop(BEFORE_LATE)
        val keys = distinctKeys(out) { it.name }
        return out.mapIndexed { i, p -> p.copy(key = keys[i]) }
    }

    /** [parts] in the listener's order, hidden ones too. */
    fun arranged(parts: List<HomePart>, order: List<String>): List<HomePart> {
        val byKey = parts.associateBy { it.key }
        return arrange(parts.map { it.key }, order).map(byKey::getValue)
    }

    fun shown(parts: List<HomePart>, setup: HomeSetup): List<HomePart> = arranged(parts, setup.order).filterNot { setup.hides(it.name) }

    /** [keys] with those that were ever put in an [order] standing in it. A key that never was stays where it is. */
    fun arrange(keys: List<String>, order: List<String>): List<String> {
        val here = keys.toHashSet()
        val placed = order.filter { it in here }.distinct()
        val slots = placed.toHashSet()
        val next = placed.iterator()
        return keys.map { if (it in slots) next.next() else it }
    }

    /**
     * The order to keep once [key] is moved [by] one place up (-1) or down (1) among [shown], all
     * of them being in [keys] (which has the hidden ones too, in their order). What [order] had
     * that is not here today keeps its place behind the one before it.
     */
    fun move(keys: List<String>, shown: List<String>, order: List<String>, key: String, by: Int): List<String> {
        val at = shown.indexOf(key)
        val other = shown.getOrNull(at + by)
        if (at < 0 || other == null) return order
        val now = keys.toMutableList()
        now.remove(key)
        val beside = now.indexOf(other)
        now.add(if (by < 0) beside else beside + 1, key)
        order.forEachIndexed { i, k ->
            if (k !in now) {
                val before = order.subList(0, i).lastOrNull { it in now }
                now.add(if (before == null) 0 else now.indexOf(before) + 1, k)
            }
        }
        return now.take(KEPT)
    }

    /** How many sections' places are remembered. */
    private const val KEPT = 150
}

/** Home's parts, one after another. */
internal val partsSection = HomeSection { feed ->
    for (p in feed.parts) {
        feed.part = p
        when (p.kind) {
            PartKind.Hero -> heroSection.items(this, feed)
            PartKind.Dial -> speedDialSection.items(this, feed)
            PartKind.Mixes -> mixesSection.items(this, feed)
            PartKind.Followed -> artistsSection.items(this, feed)
            PartKind.Forgotten -> forgottenSection.items(this, feed)
            PartKind.Artists -> fromArtistsSection.items(this, feed)
            PartKind.TopSongs -> topSongsSection.items(this, feed)
            PartKind.Shelf -> p.shelf?.let { shelf(feed, it, p.shelfKey) }
        }
    }
    feed.part = null
}

/** At the end of the feed, the way to hide and move its parts. */
internal val editSection = HomeSection { feed ->
    val page = (feed.home as? Load.Ready)?.value ?: return@HomeSection
    if (page.continuation != null || feed.layout?.empty != false) return@HomeSection
    val ui = feed.ui
    item(key = "edit") {
        Box(Modifier.fillMaxWidth().padding(top = 28.dp), contentAlignment = Alignment.Center) {
            PillButton(stringResource(R.string.edit_home), onClick = { ui.go(Route.Settings(SettingsPage.HomeSections)) })
        }
    }
}

/** A part's heading opens its [menu] on a long press, and as an action of its own for a screen reader. */
internal fun Modifier.partOptions(part: HomePart, label: String, menu: (HomePart) -> Unit): Modifier =
    pointerInput(part.key) { detectTapGestures(onLongPress = { menu(part) }) }
        .semantics { customActions = listOf(CustomAccessibilityAction(label) { menu(part); true }) }

/** What a long press on a part's title offers: moving it, and hiding it (with Undo). */
internal fun Ui.openPartMenu(part: HomePart, all: List<HomePart>, shown: List<HomePart>) {
    val home = library.home
    val at = shown.indexOfFirst { it.key == part.key }
    openActions(
        ActionMenu(
            part.title, string(R.string.section_on_home), emptyList(), false,
            listOf(
                Action(HomeIcons.Up, string(R.string.move_up), enabled = at > 0) { home.move(all, part, -1) },
                Action(HomeIcons.Down, string(R.string.move_down), enabled = at < shown.lastIndex) { home.move(all, part, 1) },
                Action(HideIcons.EyeOff, string(R.string.hide_section)) {
                    home.hide(part.name, part.title, true)
                    toast(string(R.string.toast_section_hidden, part.title), { home.hide(part.name, part.title, false) })
                },
                Action(Icons.Sliders, string(R.string.home_sections)) { go(Route.Settings(SettingsPage.HomeSections)) },
            ),
        ),
    )
}

/** Moves [part] one place up (-1) or down (1) among what Home shows of [all]. */
internal fun HomePrefs.move(all: List<HomePart>, part: HomePart, by: Int) {
    val now = setup.value
    val keys = HomeParts.arranged(all, now.order)
    setOrder(HomeParts.move(keys.map { it.key }, keys.filterNot { now.hides(it.name) }.map { it.key }, now.order, part.key, by))
}
