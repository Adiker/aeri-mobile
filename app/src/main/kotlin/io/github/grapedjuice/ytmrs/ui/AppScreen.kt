package io.github.grapedjuice.ytmrs.ui

import androidx.compose.ui.graphics.TransformOrigin
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.activity.BackEventCompat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.max
import io.github.grapedjuice.ytmrs.player.QueueItem
import io.github.grapedjuice.ytmrs.player.QueueView
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import kotlin.math.sign
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.grapedjuice.ytmrs.R
import io.github.grapedjuice.ytmrs.player.toTrack
import io.github.grapedjuice.ytmrs.player.PlayerController
import io.github.grapedjuice.ytmrs.player.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor

enum class Tab { Home, Search, Library }

/** How tall the floating dock (mini player, nav pill and the gaps and inset under them) is, as measured. */
private val LocalDockHeight = compositionLocalOf { 0.dp }

/** How far the mini player drops when the nav hides for a scroll down: the nav and the gap above it. */
val DOCK_DROP = 64.dp

/** How far the nav goes down when it hides, off the bottom of the screen. */
private val NAV_DROP = 110.dp

/** How far above the dock the page starts fading out behind it. */
private val DOCK_FADE = 28.dp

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
    if (whileLoading != null && known != artwork) return whileLoading
    return remember(colors) { Palette.tokens(colors) }
}

/** The sheets kept open when the activity is made again: they show nothing but the player's own state. */
private val KEPT_SHEETS = setOf(Sheet.Queue, Sheet.Sleep, Sheet.LyricsOptions)

/** "Hide explicit": lists leave explicit songs out. */
val LocalHideExplicit = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun AppScreen(model: AppModel, player: PlayerController) {
    val state by player.state.collectAsState()
    val motion by model.motionPrefs.motion.collectAsState()
    // The colors follow a new cover at the track change's +360 ms step (or when they are worked out, if later).
    var tintArt by remember { mutableStateOf(state.artworkUri) }
    LaunchedEffect(state.artworkUri) {
        if (tintArt != null) delay(motion.fade(360).toLong())
        tintArt = state.artworkUri
    }
    val hideExplicit by model.services.playbackPrefs.hideExplicit.collectAsState()
    CompositionLocalProvider(LocalMotion provides motion, LocalHideExplicit provides hideExplicit) {
        YtmTheme(rememberCoverTokens(tintArt)) {
            AppContent(model, player, state)
        }
    }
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = rememberUpdatedState(LocalMotion.current)
    val ui = remember { Ui(context, player, model.library, nav, model.lyrics, model.services.offline, scope, model::playlistTracks, model::allPlaylistTracks, model.pages, model.lookup, model.editor) { motion.value } }
    var dockHeight by remember { mutableStateOf(0.dp) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var miniCover by remember { mutableStateOf(Rect.Zero) }
    var bigCover by remember { mutableStateOf(Rect.Zero) }
    val theme = Ytm.theme

    // A queue brought in from another device says so, and that Play carries on.
    LaunchedEffect(player) {
        player.pickedUp.collect { ui.toast(ui.string(R.string.toast_picked_up, it.title)) }
    }

    // Playback that stopped on an error says why: offline (it starts again by itself once back online), or not.
    LaunchedEffect(state.failed) {
        if (!state.failed) return@LaunchedEffect
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val online = cm?.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        // An upload that failed after every way of asking for it as the account: say which kind of song it was.
        val upload = player.queue.value.current?.item?.toTrack()?.uploaded == true
        ui.toast(ui.string(if (upload && online) R.string.upload_failed else if (online) R.string.playback_failed else R.string.playback_offline))
    }

    // What the account has to say (signed out by Google, a sign-in that did not take).
    LaunchedEffect(Unit) { model.account.notes.collect { ui.toast(ui.string(it)) } }
    // Last.fm and ListenBrainz connecting (or not), and a newer version found.
    LaunchedEffect(Unit) { model.connections.notes.collect { ui.toast(it) } }
    LaunchedEffect(Unit) { model.updateNotes.collect { ui.toast(it) } }

    // Listen together: what the room has to say, a link's code for the Jam sheet, and the
    // account's name for others to see when none is typed.
    LaunchedEffect(Unit) { player.jam.notes.collect { ui.toast(jamNoteText(ui, it)) } }
    LaunchedEffect(Unit) {
        model.jamLink.collect { code ->
            if (code != null) {
                model.jamLink.value = null
                ui.openJam(code)
            }
        }
    }
    // A link from another app (opened, or shared to the app): a song plays, a page opens.
    LaunchedEffect(Unit) {
        model.openLink.collect { text ->
            if (text != null) {
                model.openLink.value = null
                ui.openLink(text)
            }
        }
    }
    LaunchedEffect(Unit) {
        model.account.state.collect { ui.accountName = (it as? AccountState.SignedIn)?.info?.name }
    }

    // Now Playing, Lyrics and the sheets that need nothing else (Up next, the sleep timer, the
    // lyrics options) stay open when the activity is made again. Menus close: their actions can't be kept.
    var npSaved by rememberSaveable { mutableStateOf(false) }
    var lyricsSaved by rememberSaveable { mutableStateOf(false) }
    var sheetSaved by rememberSaveable { mutableStateOf(Sheet.None) }
    LaunchedEffect(ui) {
        if (npSaved) ui.np.snapTo(1f)
        if (npSaved && lyricsSaved) ui.lyr.snapTo(1f)
        if (sheetSaved != Sheet.None) ui.show(sheetSaved)
        launch { snapshotFlow { ui.lyricsOpen }.collect { lyricsSaved = it } }
        launch { snapshotFlow { ui.sheet }.collect { sheetSaved = if (it in KEPT_SHEETS) it else Sheet.None } }
        snapshotFlow { ui.nowPlayingOpen }.collect { npSaved = it }
    }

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
    CompositionLocalProvider(LocalUi provides ui) {
        Box(Modifier.fillMaxSize().onSizeChanged { rootSize = it }.drawBehind { drawRect(theme.color { it.bg }) }) {
            // The drifting tint: only while something plays, the app is in view, Now Playing does
            // not cover it and the page shown lets it through (pages with their own cover tint don't).
            val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
            val visible by lifecycle.currentStateAsState()
            val npCovers by remember { derivedStateOf { ui.np.value > 0.98f } }
            val drifting = state.playWhenReady && !npCovers && !nav.top.route.ownBackdrop &&
                visible.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
            AmbientTint(theme, drifting)
            // While Now Playing covers them, the pages and the dock are hidden from screen readers too.
            val covered = Modifier.then(if (ui.nowPlayingOpen) Modifier.clearAndSetSemantics {} else Modifier)
            CompositionLocalProvider(LocalDockHeight provides dockHeight) {
                Box(covered.nestedScroll(hideScroll)) {
                    // At a tab's first page: Back clears a search, then goes to Home.
                    val rootBack: () -> Unit = {
                        if (nav.tab == Tab.Search && model.searched.value != null) model.clearResults() else nav.select(Tab.Home)
                    }
                    PageHost(nav, ui, rootBack) { e -> PageContent(e, model, player, state, homeList, searchList, libraryList) }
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
            // Fade the content out behind the dock, however tall it measures (large text makes it
            // taller): gone from the mini player's middle down, so no row reads through the gaps
            // around the bars. It drops with the mini player when the nav hides.
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(dockHeight + DOCK_FADE)
                    .graphicsLayer { if (!motion.value.still) translationY = ui.dockHide.value * DOCK_DROP.toPx() }
                    .drawBehind {
                        val fade = theme.color { it.fade }
                        val full = ((DOCK_FADE + 30.dp).toPx() / size.height).coerceIn(0f, 1f)
                        drawRect(Brush.verticalGradient(0f to fade.copy(alpha = 0f), full to fade, 1f to fade))
                    },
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
                    .graphicsLayer { alpha = (1f - ui.np.value * 2.5f).coerceIn(0f, 1f) }
                    .then(if (hideDock) Modifier else Modifier.blockPointers())
                    .then(covered),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Its touches go where it is drawn: blocked after the layer that drops it.
                Box(Modifier.graphicsLayer { if (!motion.value.still) translationY = ui.dockHide.value * DOCK_DROP.toPx() }.blockPointers()) {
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
            Sheets(ui, state, queue)
            val toastBottom = when {
                ui.sheet != Sheet.None -> navInset + 12.dp
                ui.nowPlayingOpen -> navInset + 232.dp
                ui.floatingPlay -> dockHeight + 8.dp + 58.dp - (if (hideDock && !motion.value.still) DOCK_DROP else 0.dp)
                else -> dockHeight + 8.dp - (if (hideDock && !motion.value.still) DOCK_DROP else 0.dp)
            }
            ToastHost(ui, toastBottom)
        }
    }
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
 * one from the top left and one from the right edge. Drawn from the eased tokens.
 */
fun Modifier.backdrop(theme: Theme) = drawBehind {
    drawRect(theme.color { it.bg })
    glowAt(Offset(0f, 0f), 0.9f * size.width, 0.45f * size.height, theme.color { it.glow1 })
    glowAt(Offset(size.width, size.height / 2), 0.8f * size.width, 0.4f * size.height, theme.color { it.glow2 })
}

/** An elliptical glow at [center], [color] in the middle fading out at 70% of its radii. */
private fun DrawScope.glowAt(center: Offset, rx: Float, ry: Float, color: Color) {
    scale(1f, ry / rx, pivot = center) {
        drawCircle(
            Brush.radialGradient(0f to color, 1f to color.copy(alpha = 0f), center = center, radius = rx * 0.7f),
            radius = rx * 0.7f,
            center = center,
        )
    }
}

/**
 * The mini player: always there, above the nav. With nothing loaded it says so and its
 * buttons are off. Tap it or drag it up to open Now Playing; long-press it for Up next;
 * swipe it sideways to skip (the song rides a shallow arc, the next one comes in behind it).
 */
@Composable
private fun MiniPlayer(state: PlayerState, queue: QueueView, ui: Ui, travel: () -> Float, onCoverPlaced: (Rect) -> Unit) {
    val theme = Ytm.theme
    val player = ui.player
    val motion = LocalMotion.current
    val scope = rememberCoroutineScope()
    val empty = state.mediaId == null
    // Held up with no network: the artist line says so until playback goes on by itself.
    val waiting by player.waitingForNetwork.collectAsState()
    val waitingText = stringResource(R.string.waiting_for_network)
    var position by remember { mutableLongStateOf(0L) }
    // The player does not push its position, so read it while playing.
    LaunchedEffect(state.isPlaying, state.mediaId, state.connected, state.jumps) {
        while (true) {
            position = player.positionMs()
            if (!state.isPlaying) break
            delay(500)
        }
    }
    val duration = state.durationMs
    val shape = RoundedCornerShape(24.dp)

    // The sideways swipe.
    val sx = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    // The cover and words' own width: the next song waits just past its right edge.
    var infoWidth by remember { mutableFloatStateOf(1f) }
    var peek by remember { mutableStateOf<QueueItem?>(null) }
    // After a landed swipe, what to show until the player catches up.
    var shownOverride by remember { mutableStateOf<QueueItem?>(null) }
    LaunchedEffect(state.mediaId) { if (shownOverride?.id == state.mediaId) shownOverride = null }
    LaunchedEffect(shownOverride) { if (shownOverride != null) { delay(1500); shownOverride = null } }
    val coverHidden by remember { derivedStateOf { ui.np.value > 0.003f } }
    val openLabel = stringResource(R.string.open_now_playing)
    val haptics = LocalHapticFeedback.current
    val queueNow by rememberUpdatedState(queue)

    // 60 tall, taller only when large text needs it (its lines are never cut).
    Box(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .dropShadow(shape, Shadow(radius = 30.dp, spread = (-14).dp, color = Color.Black.copy(alpha = 0.55f), offset = DpOffset(0.dp, 14.dp)))
            .blockPointers()
            .clip(shape)
            .tokenBackground(theme) { it.miniBg }
            .border(1.dp, Ytm.line, shape)
            .onSizeChanged { width = it.width.toFloat() }
            .pointerInput(empty) {
                axisDrags(
                    // With nothing loaded there is no Now Playing to open.
                    onTap = if (empty) null else ({ ui.openNowPlaying() }),
                    onLongPress = if (empty) null else ({ ui.show(Sheet.Queue) }),
                    accept = { !empty },
                    onStart = { axis -> if (axis == Axis.X) peek = null },
                    onDrag = { axis, d ->
                        if (axis == Axis.Y) {
                            ui.dragNowPlaying((-d.y / travel()).coerceIn(0f, 1f))
                        } else {
                            val sg = sign(d.x)
                            val want = if (sg < 0) queueNow.next else if (sg > 0) queueNow.previous else null
                            if (want?.id != peek?.id || want?.index != peek?.index) peek = want
                            val shown = if (peek == null) d.x * 0.3f else d.x
                            scope.launch { sx.snapTo(shown) }
                        }
                    },
                    onEnd = { axis, v ->
                        if (axis == Axis.Y) {
                            val pv = -v.y / travel()
                            if (ui.np.value > 0.3f || v.y < -450.dp.toPx()) ui.openNowPlaying(pv) else ui.closeNowPlaying(pv)
                            return@axisDrags
                        }
                        val x = sx.value
                        val sg = sign(x)
                        val target = peek
                        val flick = abs(v.x) > 450.dp.toPx() && sign(v.x) == sg
                        scope.launch {
                            if (target != null && sg != 0f && (abs(x) > 0.21f * infoWidth || flick)) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                // The neighbor waits one info width away: landing there puts it exactly in place.
                                sx.animateTo(sg * infoWidth, motion.spring(240f, 0.66f, 0.5f), v.x)
                                shownOverride = target
                                peek = null
                                sx.snapTo(0f)
                                if (sg < 0) player.next() else player.previousSong()
                            } else {
                                sx.animateTo(0f, motion.spring(380f, 0.6f, 0.5f), v.x)
                                peek = null
                            }
                        }
                    },
                )
            }
            .semantics {
                contentDescription = miniDescription(state, empty, if (waiting) waitingText else null)
                if (!empty) onClick(label = openLabel) { ui.openNowPlaying(); true }
            }
            // Progress: a 2 dp line along the bottom, inset 16, drawn without relayout as it moves.
            .drawWithContent {
                drawContent()
                val inset = 16.dp.toPx()
                val h = 2.dp.toPx()
                val w = size.width - 2 * inset
                val top = size.height - h
                val r = CornerRadius(1.dp.toPx())
                drawRoundRect(theme.color { it.ov2 }, Offset(inset, top), Size(w, h), r)
                val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                if (fraction > 0f) drawRoundRect(theme.color { it.accent }, Offset(inset, top), Size(w * fraction, h), r)
            },
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            // The cover and the words ride the swipe; the buttons stay.
            Box(
                Modifier.weight(1f).heightIn(min = 60.dp).onSizeChanged { infoWidth = it.width.toFloat() }.clipToBounds(),
                contentAlignment = Alignment.CenterStart,
            ) {
                val o = shownOverride
                val main = if (o != null) {
                    MiniInfo(o.title, o.artist, o.artwork)
                } else {
                    MiniInfo(state.title.orEmpty(), if (waiting) waitingText else state.artist.orEmpty(), state.artworkUri)
                }
                val p = peek
                if (p != null) {
                    MiniInfoRow(MiniInfo(p.title, p.artist, p.artwork), false, false, Modifier.miniArc { sx.value - sign(sx.value) * infoWidth }, null)
                }
                MiniInfoRow(main, empty && o == null, coverHidden, Modifier.miniArc { sx.value }, onCoverPlaced)
                QueueBadge(queue.user.size, ui.queueBump)
            }
            // Drawn 44 as in the mockup, each in a 48 wide cell so its touch area is 48 by 48.
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                PlayPauseButton(state.playWhenReady, onClick = player::togglePlayPause, enabled = !empty)
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                IconButton(Icons.Next, stringResource(R.string.next), onClick = player::next, enabled = !empty)
            }
        }
    }
}

private fun miniDescription(state: PlayerState, empty: Boolean, note: String?): String =
    if (empty) "" else listOfNotNull(state.title, state.artist, note).joinToString(", ")

private class MiniInfo(val title: String, val artist: String, val artwork: String?)

/** The mini player's swipe arc: it dips 6·t², tilts 3°·t and shrinks by 6%·|t|, t in mini player widths. */
private fun Modifier.miniArc(offset: () -> Float): Modifier = graphicsLayer {
    val x = offset()
    val t = (x / size.width.coerceAtLeast(1f)).coerceIn(-1.4f, 1.4f)
    translationX = x
    translationY = 6.dp.toPx() * t * t
    rotationZ = 3f * t
    val s = 1f - 0.06f * abs(t)
    scaleX = s
    scaleY = s
}

@Composable
private fun MiniInfoRow(info: MiniInfo, empty: Boolean, coverHidden: Boolean, modifier: Modifier, onCoverPlaced: ((Rect) -> Unit)?) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp)
                .then(if (onCoverPlaced != null) Modifier.onPlaced { onCoverPlaced(it.boundsInRoot()) } else Modifier)
                .graphicsLayer { alpha = if (coverHidden) 0f else 1f },
        ) {
            if (empty || info.artwork == null) {
                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Ytm.placeholder))
            } else {
                RetryImage { failed ->
                    AsyncImage(
                        model = info.artwork,
                        contentDescription = stringResource(R.string.artwork_description),
                        contentScale = ContentScale.Crop,
                        placeholder = ColorPainter(Ytm.placeholder),
                        error = ColorPainter(Ytm.placeholder),
                        onError = { failed() },
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Ytm.placeholder),
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        // Title and artist: two plain lines at a 1.3 line height, centered on the cover as one block.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text(
                if (empty) stringResource(R.string.nothing_playing) else info.title,
                color = if (empty) Ytm.dim else Ytm.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = lines(14.5.sp, FontWeight.Bold, letterSpacing = (-0.01).em),
            )
            if (!empty) {
                Text(
                    info.artist, color = Ytm.dim, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = lines(12.5.sp, FontWeight.Normal),
                )
            }
        }
    }
}

/** How many songs the user added, over the mini cover's corner; it hops when one is added. */
@Composable
private fun BoxScope.QueueBadge(count: Int, bump: Long) {
    if (count <= 0) return
    val motion = LocalMotion.current
    val hop = remember { Animatable(0f) }
    LaunchedEffect(bump) {
        if (bump == 0L || motion.still) return@LaunchedEffect
        hop.snapTo(1f)
        hop.animateTo(0f, motion.spring(500f, 0.45f, 0.01f))
    }
    // A band 4 above and below the cover (which is centered), so the badge's top sits 4 over the cover's.
    Box(Modifier.align(Alignment.CenterStart).height(52.dp)) {
    Box(
        Modifier.align(Alignment.TopStart).offset(x = 33.dp).wrapContentHeight(Alignment.Top, unbounded = true).heightIn(min = 15.dp)
            .graphicsLayer {
                val s = 1f + 0.25f * hop.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(8.dp)).background(Ytm.accent).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(count.toString(), color = Ytm.onAccent, style = tight(10.sp, FontWeight.ExtraBold))
    }
    }
}

/** Two or more plain lines at a 1.3 line height (no trimming, so the lines keep their spacing). */
fun lines(size: TextUnit, weight: FontWeight, letterSpacing: TextUnit = TextUnit.Unspecified) = TextStyle(
    fontSize = size,
    fontWeight = weight,
    letterSpacing = letterSpacing,
    lineHeight = 1.3.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** A one-line text style with a 1.3 line height and no extra room above or below the line. */
fun tight(size: TextUnit, weight: FontWeight, letterSpacing: TextUnit = TextUnit.Unspecified) = TextStyle(
    fontSize = size,
    fontWeight = weight,
    letterSpacing = letterSpacing,
    lineHeight = 1.3.em,
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

private class NavItem(val tab: Tab, val icon: ImageVector, val label: Int)

private val navItems = listOf(
    NavItem(Tab.Home, Icons.Home, R.string.nav_home),
    NavItem(Tab.Search, Icons.Search, R.string.nav_search),
    NavItem(Tab.Library, Icons.Library, R.string.nav_library),
)

/**
 * The floating nav: 312 by 56, three equal thirds. One pill in the selected-tab color sits
 * under the selected third, as wide as its icon and label plus 12 on each side, and slides
 * to another tab on a critically damped spring (no overshoot). Each third's icon moves
 * aside and its label fades in as the pill arrives; the others show only a dim icon.
 */
@Composable
private fun NavPill(selected: Tab, modifier: Modifier = Modifier, onSelect: (Tab) -> Unit) {
    val theme = Ytm.theme
    val pos = remember { Animatable(selected.ordinal.toFloat()) }
    val navMotion = LocalMotion.current
    LaunchedEffect(selected) {
        if (pos.targetValue != selected.ordinal.toFloat()) pos.animateTo(selected.ordinal.toFloat(), navMotion.spring(380f, 1f, 0.001f))
    }
    // Each label's width in pixels, measured; the pill and the icons follow them.
    val labelWidths = remember { mutableStateListOf(0f, 0f, 0f) }
    val shape = RoundedCornerShape(28.dp)
    val scope = rememberCoroutineScope()
    val motion = LocalMotion.current
    val spring = motion.spring(380f, 1f, 0.001f)
    // 312 wide; wider only when large text makes a label too long for its third (the
    // selected label and its icon need the label's width plus 30).
    val density = LocalDensity.current
    val wide = with(density) { (labelWidths.max() * 3).toDp() } + 98.dp
    Box(
        modifier.width(max(312.dp, wide)).height(56.dp)
            .dropShadow(shape, Shadow(radius = 30.dp, spread = (-12).dp, color = Color.Black.copy(alpha = 0.55f), offset = DpOffset(0.dp, 14.dp)))
            // Dragging across it moves the pill 1:1 (a little past the ends); letting go settles
            // on the tab it is heading for, carrying the finger's speed.
            .pointerInput(Unit) {
                var p0 = 0f
                val third = (size.width - 8.dp.toPx()) / 3f
                axisDrags(
                    accept = { it == Axis.X },
                    onStart = { p0 = pos.value },
                    onDrag = { _, d ->
                        var p = p0 + d.x / third
                        if (p < 0f) p *= 0.3f
                        if (p > 2f) p = 2f + (p - 2f) * 0.3f
                        scope.launch { pos.snapTo(p) }
                    },
                    onEnd = { _, v ->
                        val vt = v.x / third
                        val target = (pos.value + vt * 0.08f).roundToInt().coerceIn(0, 2)
                        scope.launch { pos.animateTo(target.toFloat(), spring, vt) }
                        onSelect(navItems[target].tab)
                    },
                )
            }
            .blockPointers()
            .clip(shape)
            .tokenBackground(theme) { it.navBg }
            .drawBehind {
                val p = pos.value
                val pad = 4.dp.toPx()
                val inner = size.width - 2 * pad
                val third = inner / 3
                val i0 = floor(p).toInt().coerceIn(0, 2)
                val i1 = (i0 + 1).coerceAtMost(2)
                val f = (p - i0).coerceIn(0f, 1f)
                val extra = 54.dp.toPx()
                val w = (extra + labelWidths[i0]) + ((extra + labelWidths[i1]) - (extra + labelWidths[i0])) * f
                val c = pad + third * (p + 0.5f)
                val left = (c - w / 2).coerceAtLeast(pad)
                val right = (c + w / 2).coerceAtMost(pad + inner)
                val top = 6.dp.toPx()
                drawRoundRect(
                    theme.color { it.navSel },
                    Offset(left, top),
                    Size(right - left, size.height - 2 * top),
                    CornerRadius(22.dp.toPx()),
                )
            }
            .border(1.dp, Ytm.line, shape),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            navItems.forEachIndexed { i, item -> NavTab(i, item, item.tab == selected, pos, labelWidths, theme, onSelect) }
        }
    }
}

@Composable
private fun RowScope.NavTab(
    index: Int,
    item: NavItem,
    on: Boolean,
    pos: Animatable<Float, AnimationVector1D>,
    labelWidths: SnapshotStateList<Float>,
    theme: Theme,
    onSelect: (Tab) -> Unit,
) {
    val text = stringResource(item.label)
    val painter = rememberVectorPainter(item.icon)
    // How selected this third looks right now: 1 under the pill, 0 a tab or more away.
    fun shown() = (1f - abs(pos.value - index)).coerceIn(0f, 1f)
    Box(
        Modifier.weight(1f).fillMaxHeight()
            .selectable(selected = on, interactionSource = null, indication = null, role = Role.Tab) { onSelect(item.tab) }
            .semantics { contentDescription = text },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(24.dp)
                .graphicsLayer { translationX = -(6.dp.toPx() + labelWidths[index]) / 2f * shown() }
                .drawBehind {
                    val color = lerp(theme.color { it.navFgDim }, theme.color { it.navSelFg }, shown())
                    val inset = 1.dp.toPx()
                    translate(inset, inset) {
                        with(painter) { draw(Size(size.width - 2 * inset, size.height - 2 * inset), colorFilter = ColorFilter.tint(color)) }
                    }
                },
        )
        Text(
            text,
            color = Ytm.navSelFg,
            style = tight(13.5.sp, FontWeight.Bold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.wrapContentWidth(unbounded = true)
                .onSizeChanged { labelWidths[index] = it.width.toFloat() }
                .graphicsLayer {
                    val s = shown()
                    alpha = s
                    // Centered 15 right of the third's center when selected, as the icon moves left.
                    translationX = (15.dp.toPx() - (1f - s) * 6.dp.toPx())
                }
                .clearAndSetSemantics {},
        )
    }
}

/** The page an entry shows: a tab's first page, or one opened from it. */
@Composable
private fun PageContent(e: Entry, model: AppModel, player: PlayerController, state: PlayerState, homeList: LazyListState, searchList: LazyListState, libraryList: LazyListState) {
    when (val r = e.route) {
        is Route.Root -> when (r.tab) {
            Tab.Home -> HomeScreen(model, player, state, homeList)
            Tab.Search -> SearchScreen(model, player, state, searchList)
            Tab.Library -> LibraryScreen(model, state, libraryList)
        }
        is Route.Album -> AlbumPage(e, r, model)
        is Route.Playlist -> PlaylistPage(e, r, model)
        is Route.Artist -> ArtistScreen(e, r, model)
        is Route.Mood -> MoodPage(r, model)
        is Route.Browse -> BrowseShelvesPage(r, model)
        is Route.Releases -> ReleasesPage(r, model)
        is Route.Cards -> CardsPage(r)
        Route.Charts -> ChartsPage(model)
        Route.Liked -> LikedPage(e, model)
        Route.History -> HistoryPage(e, model)
        is Route.LocalPlaylist -> LocalPlaylistPage(e, r, model)
        is Route.Settings -> SettingsScreen(r.page, model)
    }
}

/** The density-independent size of [px] pixels, for picking cover sizes. */
@Composable
fun pxFor(dp: Int): Int = with(LocalDensity.current) { dp.dp.roundToPx() }

private val FlyX = CubicBezierEasing(0.3f, 0f, 0.2f, 1f)
private val FlyY = CubicBezierEasing(0.6f, -0.45f, 0.7f, 1f)

/**
 * A row's cover flying on a 650 ms arc into the queue badge (by the mini player's cover) as
 * the song goes next: across on an ease-out, up on a curve that first dips, shrinking to
 * the badge's size. The badge hops when it lands.
 */
@Composable
private fun FlyLayer(ui: Ui, miniCover: Rect) {
    val f = ui.fly ?: return
    val density = LocalDensity.current
    val t = remember(f.id) { Animatable(0f) }
    val motion = LocalMotion.current
    LaunchedEffect(f.id) {
        t.animateTo(1f, motion.moveTween(650, LinearEasing))
        ui.flyLanded(f.id)
    }
    val to = with(density) { Offset(miniCover.left + 40.dp.toPx(), miniCover.top + 11.dp.toPx()) }
    val from = f.from
    val startSize = from.width
    val endSize = with(density) { 16.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = f.url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(with(density) { startSize.toDp() })
                .graphicsLayer {
                    val v = t.value
                    val size = startSize + (endSize - startSize) * v
                    val cx = from.center.x + (to.x - from.center.x) * FlyX.transform(v)
                    val cy = from.center.y + (to.y - from.center.y) * FlyY.transform(v)
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = cx - size / 2
                    translationY = cy - size / 2
                    scaleX = size / startSize
                    scaleY = size / startSize
                    alpha = if (v > 0.9f) 1f - (v - 0.9f) * 10f * 0.4f else 1f
                    shape = RoundedCornerShape(12.dp)
                    clip = true
                },
        )
    }
}

/** Whether TalkBack (or another screen reader that explores by touch) is on, kept up to date. */
@Composable
private fun rememberTouchExploration(): Boolean {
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
