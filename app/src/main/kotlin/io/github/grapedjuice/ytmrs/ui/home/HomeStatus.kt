package io.github.grapedjuice.ytmrs.ui.home

import androidx.compose.runtime.getValue
import io.github.grapedjuice.ytmrs.ui.Failed
import io.github.grapedjuice.ytmrs.ui.Load

/** In the feed's place while it loads, and when it could not. */
internal val statusSection = HomeSection { feed ->
    val model = feed.model
    val online by feed.online
    when (val h = feed.home) {
        is Load.Loading -> item { ListenSkeleton() }
        // Offline, the notice above says why: one message, and Try again under it.
        is Load.Failed -> item { Failed(if (online) h.message else null, onRetry = { model.loadHome() }) }
        is Load.Ready -> Unit
    }
}
