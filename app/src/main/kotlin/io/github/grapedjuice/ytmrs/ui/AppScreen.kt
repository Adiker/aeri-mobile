package io.github.grapedjuice.ytmrs.ui

import androidx.lifecycle.compose.currentStateAsState
import androidx.activity.BackEventCompat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.grapedjuice.ytmrs.player.PlayerController
import io.github.grapedjuice.ytmrs.player.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import io.github.grapedjuice.ytmrs.ui.np.NowPlayingLayer
import io.github.grapedjuice.ytmrs.ui.steps.FirstStepsLayer
import io.github.grapedjuice.ytmrs.ui.steps.LocalFirstSteps
import io.github.grapedjuice.ytmrs.ui.steps.LocalStepsPage
import io.github.grapedjuice.ytmrs.ui.steps.Spot
import io.github.grapedjuice.ytmrs.ui.steps.stepSpot

enum class Tab { Home, Search, Library }

/** How tall the floating dock (mini player, nav pill and the gaps and inset under them) is, as measured. */
private val LocalDockHeight = compositionLocalOf { 0.dp }

/** How far the mini player drops when the nav hides for a scroll down: the nav and the gap above it. */
val DOCK_DROP = 64.dp

/** How far the nav goes down when it hides, off the bottom of the screen. */
private val NAV_DROP = 110.dp

/** How far above the dock the page starts fading out behind it. */
internal val DOCK_FADE = 28.dp

/** How far a scroll down goes before the nav hides, and a scroll up before it comes back. */
private val HIDE_AFTER = 24.dp
private val SHOW_AFTER = 8.dp

/** The room the floating dock takes at the bottom, for lists to scroll past: the last item ends clear above it. */
@Composable
fun dockPadding(): PaddingValues = PaddingValues(bottom = LocalDockHeight.current + 16.dp)

/** The floating dock's measured height. */
@Composable
fun dockHeight(): Dp = LocalDockHeight.current

/**
 * Makes the whole node a touch target, so a touch anywhere on it (gaps included) never
 * reaches what is drawn under it: only the topmost thing hit gets a touch. It consumes
 * nothing, so the gestures inside it (taps, drags, a list's scrolling) work as usual;
 * consuming here would cancel them, as they check for that.
 */
fun Modifier.blockPointers(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent()
    }
}

/**
 * The tokens for a cover, worked out from a small copy of it: the untinted ones for a gray
 * cover or none, and [whileLoading] (when given) until the cover's colors are known.
 */
@Composable
fun rememberCoverTokens(artwork: Any?, whileLoading: Tokens? = null): Tokens {
    val (colors, known) = rememberCoverColors(artwork)
    if (whileLoading != null && !known) return whileLoading
    val spec = LocalSpec.current
    return remember(colors, spec) { Palette.tokens(colors, spec) }
}

/** A cover's colors (null for none), and whether they are this cover's yet. With covers hidden none is fetched, and there are none. */
@Composable
internal fun rememberCoverColors(cover: Any?): Pair<CoverColors?, Boolean> {
    val artwork = if (LocalHideCovers.current) null else cover
    val context = LocalContext.current
    var colors by remember { mutableStateOf<CoverColors?>(null) }
    var known by remember { mutableStateOf<Any?>(Unit) }
    val returns = remember { io.github.grapedjuice.ytmrs.player.YtmServices.get(context).networkReturns }
    LaunchedEffect(artwork) {
        if (artwork == null) {
            colors = null
            known = null
            return@LaunchedEffect
        }
        val request = ImageRequest.Builder(context).data(artwork).size(48).allowHardware(false).build()
        var result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
        if (result == null) {
            // Offline: the cover's colors come once the network is back.
            known = artwork
            val at = returns.value
            returns.first { it > at }
            result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
        }
        // A cover that does not load keeps the colors there were.
        if (result != null) {
            colors = withContext(Dispatchers.Default) {
                val bitmap = result.image.toBitmap()
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                Palette.fromPixels(pixels)
            }
        }
        known = artwork
    }
    return colors to (known == artwork)
}

@Composable
fun AppScreen(model: AppModel, player: PlayerController) {
    val state by player.state.collectAsState()
    AppLook(model, state) { AppContent(model, player, state) }
}

/** What every screen of the app is drawn with: the playing cover's colors, the motion and touch settings, and what is hidden. */
@Composable
internal fun AppLook(model: AppModel, state: PlayerState, content: @Composable () -> Unit) {
    val motion by model.motionPrefs.motion.collectAsState()
    // The colors follow a new cover at the track change's +360 ms step (or when they are worked out, if later).
    var tintArt by remember { mutableStateOf(state.artworkUri) }
    LaunchedEffect(state.artworkUri) {
        if (tintArt != null) delay(motion.fade(360).toLong())
        tintArt = state.artworkUri
    }
    CompositionLocalProvider(
        LocalMotion provides motion, LocalContentFilter provides rememberContentFilter(model), LocalListedId provides state.listedId,
    ) {
        WithLook(model.look) { WithCoverArt(tintArt) { YtmTheme(rememberCoverTokens(tintArt), content) } }
    }
}

/** The overlays of one screen of the app, and what they act on. */
@Composable
internal fun rememberUi(model: AppModel, player: PlayerController): Ui {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = rememberUpdatedState(LocalMotion.current)
    return remember { Ui(context, player, model.library, model.nav, model.lyrics, model.services.offline, scope, model::playlistTracks, model::allPlaylistTracks, model.pages, model.lookup, model.editor) { motion.value } }
}

@Composable
private fun AppContent(model: AppModel, player: PlayerController, state: PlayerState) {
    val nav = model.nav
    val tab = nav.tab
    val queue by player.queue.collectAsState()
    val homeList = rememberLazyListState()
    val searchList = rememberLazyListState()
    val libraryList = rememberLazyListState()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val motion = rememberUpdatedState(LocalMotion.current)
    val ui = rememberUi(model, player)
    var dockHeight by remember { mutableStateOf(0.dp) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var miniCover by remember { mutableStateOf(Rect.Zero) }
    var bigCover by remember { mutableStateOf(Rect.Zero) }
    val theme = Ytm.theme
    SystemBarIcons(Ytm.light)

    AppEffects(model, player, state, ui)

    // Back closes the topmost thing first: a sheet (its own handler), Lyrics, Now Playing, then a
    // page or tab (PageHost's). Only one of them is on at a time, so their order never matters.
    val noSheet = ui.sheet == Sheet.None
    // Lyrics sit over Now Playing: Back closes them first, back to the player.
    // The back gesture scrubs their close (they fade and the cover starts home), up to 40%; let
    // go, they close the rest of the way, or come back if it is called off.
    val lyrSwipe = remember { BackSwipe() }
    val screenWidth = LocalWindowInfo.current.containerSize.width.toFloat().coerceAtLeast(1f)
    BackHandling(
        enabled = ui.nowPlayingOpen && noSheet,
        object : BackEvents {
            override fun started(e: BackEventCompat) = lyrSwipe.begin(e.touchX, e.swipeEdge)

            override fun moved(e: BackEventCompat) {
                if (!ui.lyricsOpen) return
                val finger = lyrSwipe.move(
                    e.touchX, e.progress, e.swipeEdge, System.nanoTime(), screenWidth, page = 0f, fling = 0f, busy = false, coasts = false,
                )
                val open = lyricsOpenness(e.progress, finger) ?: return
                scope.launch { ui.lyr.snapTo(open) }
            }

            override fun finished() = if (ui.lyricsOpen) ui.closeLyrics() else ui.closeNowPlaying()

            override fun cancelled() {
                if (ui.lyricsOpen && ui.lyr.value < 1f) scope.launch { ui.lyr.animateTo(1f, motion.value.spring(300f, 0.92f, 0.001f)) }
            }
        },
    )

    // The nav hides on a scroll down and comes back on a scroll up, at the top of a list, and on
    // any page or tab change. Not over Now Playing or a sheet, with the keyboard up, while a song
    // flies to the mini player, or with TalkBack on (it could not reach a hidden nav).
    var dockHidden by remember { mutableStateOf(false) }
    val touchExplore = rememberTouchExploration()
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val ime = WindowInsets.isImeVisible
    val canHide = !ui.nowPlayingOpen && ui.sheet == Sheet.None && !ime && ui.fly == null && !touchExplore
    LaunchedEffect(canHide) { if (!canHide) dockHidden = false }
    LaunchedEffect(nav.tab, nav.top.key) { dockHidden = false }
    val hideDock = dockHidden && canHide
    LaunchedEffect(hideDock) {
        val m = motion.value
        ui.dockHide.animateTo(if (hideDock) 1f else 0f, if (m.still) m.fadeTween(150, ColorEase) else m.moveTween(300, Settle))
    }
    val hideScroll = remember(density) {
        val down = with(density) { HIDE_AFTER.toPx() }
        val up = with(density) { SHOW_AFTER.toPx() }
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            // Travel in one direction so far: positive down the list, negative up.
            var run = 0f

            override fun onPostScroll(consumed: Offset, available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                val dy = -consumed.y
                if (dy > 0f) {
                    run = run.coerceAtLeast(0f) + dy
                    if (run > down) dockHidden = true
                } else if (dy < 0f) {
                    run = run.coerceAtMost(0f) + dy
                    if (-run > up) dockHidden = false
                }
                // Pulled down past the top of the list.
                if (available.y > 0f) dockHidden = false
                return Offset.Zero
            }
        }
    }

    val travel = { rootSize.height.toFloat().coerceAtLeast(1f) }
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    CompositionLocalProvider(LocalUi provides ui, LocalFirstSteps provides model.firstSteps) {
        Box(Modifier.fillMaxSize().onSizeChanged { rootSize = it }.drawBehind { drawRect(theme.color { it.bg }) }) {
            // The drifting tint: only while something plays, the app is in view, Now Playing does
            // not cover it and the page shown lets it through (pages with their own cover tint don't).
            val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
            val visible by lifecycle.currentStateAsState()
            val npCovers by remember { derivedStateOf { ui.np.value > 0.98f } }
            val drifting = state.playWhenReady && !npCovers && !nav.top.route.ownBackdrop &&
                visible.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            PagesBackdrop(theme, drifting)
            // While Now Playing covers them, the pages and the dock are hidden from screen readers too.
            val covered = Modifier.then(if (ui.nowPlayingOpen) Modifier.clearAndSetSemantics {} else Modifier)
            CompositionLocalProvider(LocalDockHeight provides dockHeight) {
                Box(covered.nestedScroll(hideScroll)) {
                    // At a tab's first page: Back clears a search, then goes to Home.
                    val rootBack: () -> Unit = {
                        if (nav.tab == Tab.Search && model.searched.value != null) model.clearResults() else nav.select(Tab.Home)
                    }
                    PageHost(nav, ui, rootBack) { e ->
                        CompositionLocalProvider(LocalStepsPage provides e.key) { PageContent(e, model, player, state, homeList, searchList, libraryList) }
                    }
                }
            }
            // The status bar's wash, once the page scrolls under it.
            val list = when {
                nav.top.route !is Route.Root -> null
                tab == Tab.Home -> homeList
                tab == Tab.Search -> searchList
                tab == Tab.Library -> libraryList
                else -> null
            }
            StatusWash(list, theme)
            // While songs are being picked the page has its own bar here ([PickBar]): the dock goes down off the screen.
            val away = animateFloatAsState(if (ui.picking) 1f else 0f, LocalMotion.current.moveTween(260), label = "dockAway")
            // Fade the content out behind the dock, however tall it measures (large text makes it
            // taller): gone from the mini player's middle down, so no row reads through the gaps
            // around the bars. It drops with the mini player when the nav hides.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(dockHeight + DOCK_FADE)
                    .graphicsLayer {
                        alpha = 1f - away.value
                        if (!motion.value.still) translationY = ui.dockHide.value * DOCK_DROP.toPx()
                    }
                    .dockFade(theme),
            )
            // The dock: the mini player and the nav. Shown, all of it takes touches, the gap between
            // them too. Hidden, only the mini player (dropped into the nav's place) does: the band
            // it left and the nav's old place pass taps to the page.
            val navGone by remember { derivedStateOf { ui.dockHide.value > 0.999f } }
            var navPx by remember { mutableIntStateOf(0) }
            Column(
                // Never wider than 480 (it stays a pill in landscape and on tablets).
                Modifier.align(Alignment.BottomCenter).widthIn(max = 504.dp).fillMaxWidth()
                    .onSizeChanged { dockHeight = with(density) { it.height.toDp() } }
                    .navigationBarsPadding().padding(bottom = 8.dp, start = 12.dp, end = 12.dp)
                    .graphicsLayer {
                        alpha = (1f - ui.np.value * 2.5f).coerceIn(0f, 1f)
                        translationY = away.value * (size.height + (navInset + 24.dp).toPx())
                    }
                    .then(if (hideDock) Modifier else Modifier.blockPointers())
                    .then(if (ui.picking) Modifier.clearAndSetSemantics {} else covered),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Its touches go where it is drawn: blocked after the layer that drops it.
                Box(Modifier.graphicsLayer { if (!motion.value.still) translationY = ui.dockHide.value * DOCK_DROP.toPx() }.blockPointers().stepSpot(Spot.MiniPlayer)) {
                    MiniPlayer(state, queue, ui, travel, onCoverPlaced = { miniCover = it })
                }
                Spacer(Modifier.height(8.dp))
                // Once faded out, the nav is not there to tap (or for a screen reader); its place is kept.
                if (navGone) Spacer(Modifier.height(with(density) { navPx.toDp() })) else NavPill(
                    tab,
                    Modifier.onSizeChanged { navPx = it.height }.graphicsLayer {
                        val h = ui.dockHide.value
                        alpha = 1f - h
                        if (!motion.value.still) translationY = h * NAV_DROP.toPx()
                    },
                ) { t ->
                    // The shown tab picked again at its first page: back to the top.
                    if (nav.select(t)) {
                        scope.launch {
                            when (t) {
                                Tab.Home -> homeList.animateScrollToItem(0)
                                Tab.Search -> searchList.animateScrollToItem(0)
                                Tab.Library -> libraryList.animateScrollToItem(0)
                            }
                        }
                    }
                }
            }
            FlyLayer(ui, miniCover)
            NowPlayingLayer(ui, state, queue, travel, onCoverSlot = { bigCover = it })
            val flying by remember { derivedStateOf { ui.np.value > 0.002f } }
            if (flying) CoverStage(ui, state, queue, miniCover, bigCover, rootSize.width.toFloat(), travel)
            FirstStepsLayer(model.firstSteps, ui, state, queue, dockHeight)
            Sheets(ui, state, queue)
            val toastBottom = when {
                ui.sheet != Sheet.None -> navInset + 12.dp
                ui.nowPlayingOpen -> navInset + 232.dp
                ui.floatingPlay -> dockHeight + 8.dp + 58.dp - (if (hideDock && !motion.value.still) DOCK_DROP else 0.dp)
                else -> dockHeight + 8.dp - (if (hideDock && !motion.value.still) DOCK_DROP else 0.dp)
            }
            ToastHost(ui, toastBottom)
            LookVeil(theme)
        }
    }
}

/** The page fading out behind the dock, or what stands in its place. */
internal fun Modifier.dockFade(theme: Theme): Modifier = drawBehind {
    val fade = theme.color { it.fade }
    val full = ((DOCK_FADE + 30.dp).toPx() / size.height).coerceIn(0f, 1f)
    drawRect(Brush.verticalGradient(0f to fade.copy(alpha = 0f), full to fade, 1f to fade))
}

/**
 * The wash under the status bar: the page's color, solid for half of it, fading out 26 below
 * it, so the clock never sits on a cover. Fades in over 220 ms once [list] is scrolled.
 */
@Composable
private fun BoxScope.StatusWash(list: LazyListState?, theme: Theme) {
    val scrolled by remember(list) { derivedStateOf { list != null && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) } }
    val motion = LocalMotion.current
    val shown by animateFloatAsState(if (scrolled) 1f else 0f, motion.fadeTween(220, ColorEase), label = "wash")
    if (shown == 0f) return
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(top + 26.dp)
            .graphicsLayer { alpha = shown }
            .drawBehind {
                val bg = theme.color { it.bg }
                drawRect(Brush.verticalGradient(0f to bg, 0.52f to bg, 0.72f to bg.copy(alpha = 0.7f), 1f to bg.copy(alpha = 0f)))
            },
    )
}

/**
 * The backdrop every page sits on: the base color with two soft lights from the cover,
 * one from the top left and one from the right edge. Drawn from the eased tokens. In a look with
 * something else behind the pages, that: the accent from the top, or the blurred cover ([art]).
 */
internal fun Modifier.backdrop(theme: Theme, art: BlurredCover? = null) = drawBehind {
    drawRect(theme.color { it.bg })
    drawWash(theme.color { it.wash })
    if (art != null) drawPageStill(art)
    glowAt(Offset(0f, 0f), 0.9f * size.width, 0.45f * size.height, theme.color { it.glow1 })
    glowAt(Offset(size.width, size.height / 2), 0.8f * size.width, 0.4f * size.height, theme.color { it.glow2 })
}

/** An elliptical glow at [center], [color] in the middle fading out at 70% of its radii. */
internal fun DrawScope.glowAt(center: Offset, rx: Float, ry: Float, color: Color) {
    scale(1f, ry / rx, pivot = center) {
        drawCircle(
            Brush.radialGradient(0f to color, 1f to color.copy(alpha = 0f), center = center, radius = rx * 0.7f),
            radius = rx * 0.7f,
            center = center,
        )
    }
}

/** Two or more plain lines at a 1.3 line height (no trimming, so the lines keep their spacing). */
fun lines(size: TextUnit, weight: FontWeight, letterSpacing: TextUnit = TextUnit.Unspecified) = TextStyle(
    fontFamily = uiFont,
    fontSize = size,
    fontWeight = weight,
    letterSpacing = letterSpacing,
    lineHeight = 1.3.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** A one-line text style with a 1.3 line height and no extra room above or below the line. */
fun tight(size: TextUnit, weight: FontWeight, letterSpacing: TextUnit = TextUnit.Unspecified) = TextStyle(
    fontFamily = uiFont,
    fontSize = size,
    fontWeight = weight,
    letterSpacing = letterSpacing,
    lineHeight = 1.3.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

/** The density-independent size of [px] pixels, for picking cover sizes. */
@Composable
fun pxFor(dp: Int): Int = with(LocalDensity.current) { dp.dp.roundToPx() }

/** Whether TalkBack (or another screen reader that explores by touch) is on, kept up to date. */
@Composable
internal fun rememberTouchExploration(): Boolean {
    val context = LocalContext.current
    val am = remember { context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) }
    var on by remember { mutableStateOf(am?.isTouchExplorationEnabled == true) }
    androidx.compose.runtime.DisposableEffect(am) {
        val listener = android.view.accessibility.AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        am?.addTouchExplorationStateChangeListener(listener)
        onDispose { am?.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}
