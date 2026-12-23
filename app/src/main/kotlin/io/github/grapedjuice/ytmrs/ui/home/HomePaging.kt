package io.github.grapedjuice.ytmrs.ui.home

import io.github.grapedjuice.ytmrs.innertube.HomePage
import io.github.grapedjuice.ytmrs.ui.Load
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** What the end of Home's feed is doing: nothing, loading more shelves, or they did not come. */
enum class HomeMore { Idle, Busy, Failed }

/** The first screens: this many shelves before the feed waits to be scrolled. */
private const val FIRST_SHELVES = 8

/** Pages asked for in one go at most, when they bring few shelves or none. */
private const val PAGES_AT_ONCE = 3

/**
 * Home's feed, a page at a time: [load] gets its start, [more] what comes after it. [first] and
 * [next] ask YouTube Music, and [message] says why that failed. Everything here runs on [scope]'s
 * one thread.
 */
internal class HomePaging(
    private val scope: CoroutineScope,
    private val first: suspend (String?) -> HomePage,
    private val next: suspend (String) -> HomePage,
    private val message: (Exception) -> Int,
) {
    private val _page = MutableStateFlow<Load<HomePage>>(Load.Loading)
    val page: StateFlow<Load<HomePage>> = _page.asStateFlow()

    private val _more = MutableStateFlow(HomeMore.Idle)
    val more: StateFlow<HomeMore> = _more.asStateFlow()

    private var job: Job? = null

    /** Nothing is left of the feed (someone else signed in): it shows as loading until [load]. */
    fun clear() {
        job?.cancel()
        _more.value = HomeMore.Idle
        _page.value = Load.Loading
    }

    /**
     * Home, or with [params] one of its mood chips' feeds, and as many pages as make it a few
     * screens long. Home loaded again stays as it is until the new one is there.
     */
    fun load(params: String? = null) {
        job?.cancel()
        _more.value = HomeMore.Idle
        if (_page.value !is Load.Ready || params != null) _page.value = Load.Loading
        job = scope.launch {
            try {
                _page.value = Load.Ready(first(params))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (_page.value !is Load.Ready) _page.value = Load.Failed(message(e))
                return@launch
            }
            follow(FIRST_SHELVES)
        }
    }

    /** The next shelves, unless some are loading or there are none; after a failure, tries again. */
    fun more() {
        val now = (_page.value as? Load.Ready)?.value ?: return
        if (now.continuation == null || job?.isActive == true) return
        job = scope.launch {
            follow(now.shelves.size + 1)
            // Page after page with nothing new in it: that is the end, or it would go on for ever.
            val then = (_page.value as? Load.Ready)?.value ?: return@launch
            if (_more.value == HomeMore.Idle && then.shelves.size == now.shelves.size) _page.value = Load.Ready(then.copy(continuation = null))
        }
    }

    /** Asks for pages until there are [enough] shelves, the feed ends, or it has asked for a few. */
    private suspend fun follow(enough: Int) {
        try {
            for (i in 1..PAGES_AT_ONCE) {
                val now = (_page.value as? Load.Ready)?.value ?: break
                val token = now.continuation
                if (token == null || now.shelves.size >= enough) break
                _more.value = HomeMore.Busy
                _page.value = Load.Ready(now.followedBy(next(token)))
            }
            _more.value = HomeMore.Idle
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _more.value = HomeMore.Failed
        }
    }
}

/**
 * This feed with the page [after] it. A shelf that is there already is not put there twice, and a
 * page whose token is the one that asked for it is the last.
 */
internal fun HomePage.followedBy(after: HomePage): HomePage {
    val had = shelves.toHashSet()
    return copy(shelves = shelves + after.shelves.filter { had.add(it) }, continuation = after.continuation?.takeIf { it != continuation })
}
