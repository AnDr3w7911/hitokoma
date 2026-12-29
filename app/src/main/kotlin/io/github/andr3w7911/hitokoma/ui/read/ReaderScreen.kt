package io.github.andr3w7911.hitokoma.ui.read

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.areNavigationBarsVisible
import androidx.compose.foundation.layout.areStatusBarsVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.repeatOnLifecycle
import coil3.network.HttpException
import io.github.andr3w7911.hitokoma.PageThumbnails
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.reader.PagedReader
import io.github.andr3w7911.hitokoma.reader.arrowKeys
import io.github.andr3w7911.hitokoma.reader.rememberPanelSteps
import io.github.andr3w7911.hitokoma.ui.Action
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.FADE_MILLIS
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.MoreButton
import io.github.andr3w7911.hitokoma.ui.ReaderRoute
import io.github.andr3w7911.hitokoma.ui.ScreenDirection
import io.github.andr3w7911.hitokoma.ui.TitleBar
import io.github.andr3w7911.hitokoma.ui.markActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.math.abs

/** How long the clock and Android's buttons stay when the user swipes them in at a panel. */
private const val BARS_MILLIS = 3_000L

/** How long the screen stays on without a touch. */
private const val SCREEN_ON_MILLIS = 5 * 60_000L

/** What the title covers, and the slider with the room around it. A button to go back adds to that. */
private val TitleHeight = 64.dp
private val SliderHeight = 80.dp
private val GoBackHeight = 56.dp

@Composable
internal fun ReaderScreen(
    route: ReaderRoute,
    onGoOn: (ReaderRoute) -> Unit,
    onBack: () -> Unit,
    model: ReaderViewModel = koinViewModel { parametersOf(route.bookId, route.incognito) },
    next: NextBookViewModel = koinViewModel {
        parametersOf(route.bookId, route.readListId, route.inSeries, route.incognito)
    },
    panels: PanelsViewModel = koinViewModel(),
    thumbnails: PageThumbnails = koinInject(),
) {
    LifecycleStartEffect(model) {
        onStopOrDispose { model.onStop() }
    }
    val state by model.state.collectAsStateWithLifecycle()
    val book = (state as? Load.Ready)?.value
    if (book != null && book.pages.isNotEmpty()) {
        // Marking the book also closes it, because turning another page would undo that.
        val actions = markActions(
            model.saved,
            onMarkRead = dropUnlessResumed { model.markRead(); onBack() },
            onMarkUnread = dropUnlessResumed { model.markUnread(); onBack() },
        )
        Book(book, route, actions, onGoOn, onBack, model, next, panels, thumbnails)
        return
    }
    if (state !is Load.Loading) ScreenDirection() // Meanwhile, it stays as it was when Android stopped the app.
    Scaffold(topBar = { TitleBar(route.title, onBack) }) { insets ->
        val modifier = Modifier.padding(insets)
        when (val now = state) {
            Load.Loading -> CenteredProgress(modifier)
            is Load.Failed -> CenteredError(now.error, modifier, onRetry = model::retry)
            is Load.Ready -> CenteredMessage(stringResource(R.string.book_no_pages), modifier)
        }
    }
}

/**
 * The pages, with the title on top and a slider below to go to another one. Beside it, a button shows all of them. A tap
 * on the page hides or shows both bars. In guided view, the whole page is shown together with them, and hiding them goes
 * back to the panel and also hides the system bars. A book that was left in guided view opens without them, at the panel
 * the user was at. So does one that comes after another that was read that way.
 *
 * The pager has one more item after the last page, which is the end of the book. For everything but the pager, the user
 * is still at the last page there.
 */
@Composable
private fun Book(
    book: OpenBook,
    route: ReaderRoute,
    actions: List<Action>,
    onGoOn: (ReaderRoute) -> Unit,
    onBack: () -> Unit,
    model: ReaderViewModel,
    next: NextBookViewModel,
    panels: PanelsViewModel,
    thumbnails: PageThumbnails,
) {
    val pages = book.pages
    val rightToLeft = book.rightToLeft
    val incognito = route.incognito
    val pager = rememberPagerState(initialPage = book.start) { pages.size + 1 }
    val currentPage = pager.currentPage.coerceAtMost(pages.lastIndex)
    var pagesBefore by rememberSaveable { mutableIntStateOf(pages.size) }
    // A page that's still moving may go back, so it doesn't count yet, unless the user let go of it and leaves meanwhile.
    // This starts with the page the book opens at, as `onPageShown` needs.
    LaunchedEffect(pager) {
        // If the book got shorter before Android restored the app, the user would be at its end without having read it.
        if (pages.size < pagesBefore && pager.currentPage > pages.lastIndex) pager.scrollToPage(pages.lastIndex)
        pagesBefore = pages.size
        snapshotFlow { pager.currentPage.takeIf { pager.isAtRest } }.filterNotNull().collect {
            if (it in pages.indices) model.onPageShown(it) else model.onEndShown()
        }
    }
    // If Android stopped the app while a page was moving, the pager comes back between two pages and stays there.
    LaunchedEffect(pager) {
        if (pager.currentPageOffsetFraction != 0f) pager.scrollToPage(pager.currentPage)
    }
    // The page on screen and the ones beside it, once their images are there.
    val loaded = remember { mutableStateSetOf<Int>() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pager, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            panels.lookAhead(pages, snapshotFlow { pager.currentPage.takeIf { pager.isAtRest && it in loaded } })
        }
    }
    val isGuided by panels.isGuided.collectAsStateWithLifecycle()
    var showBar by rememberSaveable { mutableStateOf(!isGuided || book.panel == null && !route.atPanels) }
    // Chosen with the button, and only for panels. The whole page is shown the way the phone is set.
    var direction by rememberSaveable { mutableIntStateOf(route.direction) }
    val goOn = dropUnlessResumed {
        when (val found = next.state.value) {
            Load.Loading -> {}
            is Load.Failed -> next.look()
            is Load.Ready -> found.value.book?.item?.let {
                val atPanels = isGuided && !showBar
                val list = found.value.readListId
                next.onGoOn()
                onGoOn(ReaderRoute(it.id, incognito, it.metadata.title, list, inSeries = list == null, atPanels, direction))
            }
        }
    }
    val steps = rememberPanelSteps(
        pager = pager,
        start = (book.panel ?: 0.takeIf { route.atPanels })?.let { book.start to it },
        isLoaded = { it in loaded },
        onPastEnd = goOn,
    ) { index ->
        pages.getOrNull(index)?.let { page ->
            panels.panelsOn(page, rightToLeft)?.map { Rect(it.left, it.top, it.right, it.bottom) }
        }
    }
    // The user may have turned guided view off only just now.
    fun panelOn(page: Int) = steps.savedStep(page) ?: if (isGuided) 0 else null
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val activity = LocalActivity.current
    // When going back, the reader stops before the list is shown, as `onLeave` needs.
    LifecycleStartEffect(pager) {
        model.onReturn()
        onStopOrDispose {
            // Android also stops the reader to turn the phone, and then starts it again at this page.
            if (activity?.isChangingConfigurations == true) return@onStopOrDispose
            // The swipe that goes on to the next book holds the end, but can't move it.
            val isAtEnd = pager.currentPage > pages.lastIndex && abs(pager.currentPageOffsetFraction) < 0.01f
            if (dragged && !isAtEnd) return@onStopOrDispose model.onLeave(null)
            if (pager.targetPage > pages.lastIndex) model.onEndShown()
            val page = pager.targetPage.coerceAtMost(pages.lastIndex)
            model.onLeave(page, panelOn(page))
        }
    }
    fun goTo(page: Int) {
        if (page == pager.targetPage) return
        val from = pager.targetPage.coerceAtMost(pages.lastIndex)
        if (page != from) {
            if (page != model.jump?.from) steps.startOver(page)
            model.onJump(from, page, panelOn(from))
        }
        // Right away, so that the page isn't taken for one the user turned to.
        pager.requestScrollToPage(page)
    }
    var showAll by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showAll) { showAll = false }
    val overview = updateTransition(showAll, label = "overview")
    // With a keyboard, the focus goes back to the button. Android would give it to the one that leaves the book.
    val showAllFocus = remember { FocusRequester() }
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(showAll) {
        if (wasOpen && !showAll && pages.size > 2) showAllFocus.requestFocus()
        wasOpen = showAll
    }
    val scope = rememberCoroutineScope()
    model.newer?.let { newer ->
        NewerPageDialog(
            page = newer + 1,
            onGo = {
                showAll = false
                steps.startOver(newer)
                scope.launch {
                    pager.scrollToPage(newer)
                    model.onWentToNewer(newer)
                }
            },
            onStay = model::onStay,
            onBack = dropUnlessResumed(block = onBack),
        )
    }
    val isAtPanels = isGuided && !showBar
    val panelSteps = steps.takeIf { isAtPanels }
    // Not while it fades out after the user went back or on. Then the next screen decides about the bars and the direction.
    val isOpen = lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    if (isOpen && !showBar) LightStatusIcons()
    if (isOpen && isAtPanels) HideSystemBars()
    val canTurn = isAtPanels && canTurnScreen()
    if (isOpen) ScreenDirection(if (canTurn) direction else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .keepScreenOnWhileReading(
                isPageLoaded = pager.currentPage in loaded, // Never at the end, where there's nothing left to read.
                shown = listOf(pager.currentPage, steps.savedStep(pager.currentPage), showBar, showAll, model.newer),
            )
            .ignoreInput { showAll != overview.currentState } // After the one above, for which it still counts.
            .arrowKeys(panelSteps, rightToLeft), // This one also keeps these keys to itself.
    ) {
        PagedReader(
            pages = pages,
            state = pager,
            rightToLeft = rightToLeft,
            explain = { explain(it) },
            tapLabel = stringResource(
                when {
                    isGuided && pager.currentPage <= pages.lastIndex ->
                        if (showBar) R.string.reader_show_panel else R.string.reader_show_page
                    showBar -> R.string.reader_hide_bar
                    else -> R.string.reader_show_bar
                },
            ),
            onTap = {
                // The page waits for a second tap before this. The user may have opened the overview meanwhile.
                if (!showAll) {
                    showBar = !showBar
                    if (!showBar) steps.goToPanel(pager.currentPage)
                }
            },
            onLoaded = { index, isLoaded -> if (isLoaded) loaded += index else loaded -= index },
            onPastEnd = goOn,
            modifier = if (showAll) Modifier.covered() else Modifier,
            steps = panelSteps,
        ) {
            val below = when {
                pages.size <= 2 -> 0.dp
                model.jump == null -> SliderHeight
                else -> SliderHeight + GoBackHeight
            }
            EndOfBook(
                title = route.title,
                rightToLeft = rightToLeft,
                isShown = pager.currentPage > pages.lastIndex,
                bars = if (showBar) PaddingValues(top = TitleHeight, bottom = below) else PaddingValues(),
                model = next,
                onGoOn = goOn,
                onClose = onBack,
            )
        }
        AnimatedVisibility(canTurn, Modifier.align(Alignment.BottomEnd), enter = fadeIn(), exit = fadeOut()) {
            TurnButton(onTurn = { direction = it })
        }
        AnimatedVisibility(showBar && !showAll, enter = fadeIn(), exit = fadeOut()) {
            TitleBar(route.title, onBack) {
                if (incognito) {
                    Icon(painterResource(R.drawable.ic_incognito), stringResource(R.string.incognito), Modifier.padding(end = 8.dp))
                }
                Text(stringResource(R.string.reader_position, currentPage + 1, pages.size))
                IconToggleButton(isGuided, onCheckedChange = { panels.setGuided(it); showBar = !it }) {
                    Icon(painterResource(R.drawable.ic_panels), stringResource(R.string.guided_view))
                }
                if (!incognito) MoreButton(actions)
            }
        }
        AnimatedVisibility(showBar && !showAll, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            if (pages.size > 2) SkimBar(
                page = currentPage,
                pageCount = pages.size,
                rightToLeft = rightToLeft,
                cameFrom = model.jump?.from,
                loadThumbnail = { thumbnails.load(book.thumbnails[it]) },
                onGo = ::goTo,
                onShowAll = { showAll = true },
                showAllFocus = showAllFocus,
                modifier = Modifier
                    .safeDrawingPadding() // Above Android's own buttons, and clear of a camera cutout.
                    .padding(16.dp),
            )
        }
        overview.AnimatedVisibility({ it }, enter = fadeIn(tween(FADE_MILLIS)), exit = fadeOut(tween(FADE_MILLIS))) {
            PageOverview(
                urls = book.thumbnails,
                current = currentPage,
                rightToLeft = rightToLeft,
                thumbnails = thumbnails,
                onGo = {
                    goTo(it)
                    showAll = false
                },
                onClose = { showAll = false },
            )
        }
    }
}

/** For what's under something that fills the screen. Neither a key nor a screen reader gets there. */
private fun Modifier.covered() = clearAndSetSemantics {}
    .focusProperties { onEnter = { cancelFocusChange() } }
    .focusGroup()

/**
 * For while something fades in or out where the user just tapped. The second tap of a double tap would count on what's
 * there now, and so would a key that's pressed twice. The back key isn't meant for something on the screen.
 */
private fun Modifier.ignoreInput(isIgnoring: () -> Boolean) = this
    .onPreviewKeyEvent { isIgnoring() && it.key != Key.Back }
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val touches = awaitPointerEvent(PointerEventPass.Initial).changes
                if (isIgnoring()) touches.forEach { it.consume() }
            }
        }
    }

/** A finger that touched, moved or left the screen, or a key press. Each one is new, also if it's the same as the last. */
private class Touch(val isDown: Boolean)

/**
 * Keeps the screen on while the page can be read, until it wasn't touched for a while. Then it's left to Android, so a
 * phone that was put down goes dark. The next touch keeps it on again, and so does coming back to the app.
 *
 * Another page or panel in [shown] counts as a touch, because a screen reader goes there without one. So does answering
 * a dialog, which gets its own touches.
 */
@Composable
private fun Modifier.keepScreenOnWhileReading(isPageLoaded: Boolean, shown: List<Any?>): Modifier {
    var lastTouch by remember { mutableStateOf(Touch(isDown = false)) }
    var isIdle by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, shown) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { lastTouch }.collectLatest { touch ->
                isIdle = false
                if (touch.isDown) return@collectLatest
                delay(SCREEN_ON_MILLIS)
                isIdle = true
            }
        }
    }
    return then(if (isPageLoaded && !isIdle) Modifier.keepScreenOn() else Modifier)
        .onPreviewKeyEvent {
            lastTouch = Touch(isDown = false)
            false
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    // Sees each touch before the pages and buttons do, and leaves it to them.
                    val touches = awaitPointerEvent(PointerEventPass.Initial).changes
                    lastTouch = Touch(isDown = touches.any { it.pressed })
                }
            }
        }
}

/** Apps can't turn a screen that two of them share, or since Android 16, one that's larger than a phone's. */
@Composable
private fun canTurnScreen() =
    LocalConfiguration.current.smallestScreenWidthDp < 600 && LocalActivity.current?.isInMultiWindowMode == false

/**
 * Turns the screen, also when the phone is locked to one direction. After that, panels no longer follow the phone until
 * the book is closed. That way, each press turns the screen, however the user holds it.
 */
@Composable
private fun TurnButton(onTurn: (direction: Int) -> Unit) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    IconButton(
        onClick = {
            onTurn(
                if (isLandscape) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, // With either side up.
            )
        },
        modifier = Modifier
            .safeDrawingPadding()
            .padding(8.dp)
            .background(Color.Black.copy(alpha = 0.6f), CircleShape),
    ) {
        Icon(
            painterResource(R.drawable.ic_turn),
            stringResource(R.string.reader_turn_screen),
            tint = Color.White.copy(alpha = 0.7f),
        )
    }
}

/**
 * Offers to go to the [page] another device got to. The user may be about to turn a page when this opens, so only the
 * buttons are an answer. A tap beside it does nothing, and going back leaves the book as it always does.
 */
@Composable
private fun NewerPageDialog(page: Int, onGo: () -> Unit, onStay: () -> Unit, onBack: () -> Unit) {
    AlertDialog(
        onDismissRequest = onBack,
        confirmButton = { TextButton(onGo) { Text(stringResource(R.string.newer_page_go)) } },
        dismissButton = { TextButton(onStay) { Text(stringResource(R.string.newer_page_stay)) } },
        title = { Text(stringResource(R.string.newer_page, page)) },
        text = { Text(stringResource(R.string.newer_page_help)) },
        properties = DialogProperties(dismissOnClickOutside = false),
    )
}

/** `settledPage` doesn't tell, because it also changes when the finger is lifted, before the page moves into place. */
private val PagerState.isAtRest get() = !isScrollInProgress && abs(currentPageOffsetFraction) < 0.01f

@Composable
private fun explain(error: Throwable): String? =
    if ((error as? HttpException)?.response?.code == 403) stringResource(R.string.error_not_allowed) else null

/**
 * Leaves more room for a panel. If the user swipes the clock and Android's buttons in, they hide again after a while.
 *
 * Android can do that by itself, but then it also turns its back swipe off, which would go to another panel instead.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    val bars = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    DisposableEffect(bars) {
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
    val areShown = WindowInsets.areStatusBarsVisible || WindowInsets.areNavigationBarsVisible
    LaunchedEffect(bars, areShown) {
        if (!areShown) return@LaunchedEffect
        delay(BARS_MILLIS)
        bars.hide(WindowInsetsCompat.Type.systemBars())
    }
}

/** Without the title bar, the clock and status icons are on black. In the light theme they'd be black too. */
@Composable
private fun LightStatusIcons() {
    val activity = LocalActivity.current as? ComponentActivity ?: return
    DisposableEffect(activity) {
        activity.enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        onDispose { activity.enableEdgeToEdge() }
    }
}
