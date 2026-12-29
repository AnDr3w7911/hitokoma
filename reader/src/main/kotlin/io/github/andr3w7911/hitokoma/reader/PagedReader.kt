package io.github.andr3w7911.hitokoma.reader

import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.saket.telephoto.ExperimentalTelephotoApi
import me.saket.telephoto.zoomable.EnabledZoomGestures
import me.saket.telephoto.zoomable.HardwareShortcutsSpec
import me.saket.telephoto.zoomable.Viewport
import me.saket.telephoto.zoomable.ZoomFocalPoint
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.spatial.CoordinateSpace
import me.saket.telephoto.zoomable.spatial.SpatialOffset
import me.saket.telephoto.zoomable.zoomable
import java.util.UUID
import kotlin.math.abs
import kotlin.math.min
import coil3.size.Size as ImageSize

/** One page to show. [number] starts at 1. */
data class ReaderPage(val number: Int, val imageUrl: String)

/** How large a page can get, compared to when all of it fits on the screen. */
private const val MAX_ZOOM = 5f

private const val DOUBLE_TAP_ZOOM = 2.5f

/** Telephoto's own takes longer to end than it seems to. Until then, a swipe would move the page instead of turning it. */
private val ZoomOut = tween<Float>(durationMillis = 200)

private val WholePage = Rect(0f, 0f, 1f, 1f)

/** How much of the page is shown around a panel, on each side. */
private const val PANEL_MARGIN = 0.008f

/** Goes over the rest of the page while a panel is shown. */
private val Dimming = Color.Black.copy(alpha = 0.8f)

/** How much of the screen's width counts as its side, for a tap there. */
private const val SIDE = 0.3f

/** How much of the screen's width is left between its sides. A button has to fit in there. */
const val MIDDLE = 1 - 2 * SIDE

/** How far a finger has to move to go to another panel. With less, it may have slipped during a tap. */
private val MinSwipe = 24.dp

/**
 * Shows a book one whole page at a time. Swiping goes to the next page, in the direction the book is read. Pinching or
 * tapping twice zooms in, and then dragging moves the page until its edge is reached.
 *
 * After the last page comes the [end] of the book, for which the [state] needs one more page than there are. [onPastEnd]
 * is called when the user goes on from there, once it has moved into place.
 *
 * [explain] says why a page couldn't be loaded, or returns null if there's nothing to add. [tapLabel] says what [onTap]
 * does, for screen readers. [onLoaded] tells when the image of a page is there, and when it's gone again.
 *
 * With [steps], a panel fills the screen instead of the page, and the rest is dimmed. Swiping or tapping the left or
 * right side goes to the next one, and [arrowKeys] does that for a keyboard. Only a tap in between counts as [onTap]. A
 * page without panels is shown whole, and only that can be zoomed by hand or swiped to another page.
 */
@Composable
fun PagedReader(
    pages: List<ReaderPage>,
    state: PagerState,
    rightToLeft: Boolean,
    explain: @Composable (Throwable) -> String?,
    tapLabel: String,
    onTap: () -> Unit,
    onLoaded: (index: Int, isLoaded: Boolean) -> Unit,
    onPastEnd: () -> Unit,
    modifier: Modifier = Modifier,
    steps: PanelSteps? = null,
    end: @Composable () -> Unit,
) {
    // Images in memory are used without asking the server, so only for as long as the book is open. It may change later.
    val visit = rememberSaveable { UUID.randomUUID().toString() }
    // The arrow keys start from the page with the focus, so the one that Page Down or Page Up went to has to get it.
    var pageTurn by remember { mutableStateOf<PageTurn?>(null) }
    // The book decides the direction, not the phone's language. `reverseLayout` would do that too, but then the pager never
    // stops moving once a page beside the one on screen gets the focus, and screen readers go back instead of forward.
    CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        HorizontalPager(
            state = state,
            beyondViewportPageCount = 1,
            key = { pages.getOrNull(it)?.number ?: "end" },
            userScrollEnabled = steps?.isTurning != true,
            modifier = modifier
                .fillMaxSize()
                .pointerInput(steps, rightToLeft) {
                    if (steps != null) detectSideTaps { isRight -> steps.step(forward = isRight != rightToLeft) }
                }
                .pointerInput(steps, rightToLeft) {
                    if (steps != null) detectSwipes(steps, rightToLeft)
                }
                .pageKeys(
                    state,
                    isTurning = { steps?.isTurning == true },
                    onTurn = { pageTurn = PageTurn(it) },
                    // Keys that are pressed quickly mustn't go past the end before it's on screen.
                    onPastEnd = { if (pageTurn == null) onPastEnd() },
                )
                // Compose's "page left" and "page right" go the wrong way in manga. They can't be swapped, because its
                // "scroll forward" uses them too. With this role, screen readers only get the ones that scroll.
                .semantics { if (rightToLeft) role = Role.Carousel },
        ) { index ->
            val focus = remember { FocusRequester() }
            val turn = pageTurn
            if (index == turn?.index) LaunchedEffect(turn) {
                if (pageTurn != turn) return@LaunchedEffect // Another key was pressed since.
                focus.requestFocus()
                pageTurn = null
            }
            if (index == pages.size) {
                End(isCurrent = state.currentPage == index, state, rightToLeft, steps, focus, tapLabel, onTap, onPastEnd, end)
                return@HorizontalPager
            }
            // `settledPage` changes too early, when the finger is lifted and part of this page is still on screen.
            val isOffScreen = { abs(state.getOffsetDistanceInPages(index)) > 0.99f }
            val zoom = rememberZoom(isOffScreen)
            LaunchedEffect(steps) { snapshotFlow(isOffScreen).filter { it }.collect { steps?.goToPanel(index) } }
            Page(
                pages[index],
                visit,
                zoom,
                steps,
                index,
                isCurrent = state.currentPage == index,
                focus,
                explain,
                tapLabel,
                onTap,
                onLoaded = { onLoaded(index, it) },
            )
        }
    }
}

/**
 * Lets the arrow keys go from panel to panel. This is for what's around a [PagedReader], so that they also work while
 * something next to the page has the focus.
 */
fun Modifier.arrowKeys(steps: PanelSteps?, rightToLeft: Boolean) = onPreviewKeyEvent { event ->
    val isRight = event.key == Key.DirectionRight
    if (steps == null || !isRight && event.key != Key.DirectionLeft) return@onPreviewKeyEvent false
    // A key that's held down turns pages, but doesn't go on to another book.
    val goesTooFar = event.isRepeated && steps.isAtEnd
    if (event.type == KeyEventType.KeyDown && !goesTooFar) steps.step(forward = isRight != rightToLeft)
    true
}

private val KeyEvent.isRepeated get() = nativeKeyEvent.repeatCount > 0
private val KeyEvent.isFirstPress get() = type == KeyEventType.KeyDown && !isRepeated

/** What comes after the last page. Going on from there works like turning a page, also with a keyboard. */
@Composable
private fun End(
    isCurrent: Boolean,
    state: PagerState,
    rightToLeft: Boolean,
    steps: PanelSteps?,
    focus: FocusRequester,
    tapLabel: String,
    onTap: () -> Unit,
    onPastEnd: () -> Unit,
    content: @Composable () -> Unit,
) {
    val latestOnPastEnd by rememberUpdatedState(onPastEnd)
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(state, rightToLeft) {
                detectSwipesPast(state) { isLeft -> if (isLeft != rightToLeft) latestOnPastEnd() }
            }
            .onPreviewKeyEvent { event ->
                val goesOn = event.key == if (rightToLeft) Key.DirectionLeft else Key.DirectionRight
                if (!goesOn) return@onPreviewKeyEvent false
                if (state.isAtEnd) {
                    if (event.isFirstPress) onPastEnd()
                } else if (event.type == KeyEventType.KeyDown && !state.isScrollInProgress) {
                    // A swipe turns back without taking the focus along.
                    scope.launch { state.animateScrollToPage(state.currentPage + 1) }
                }
                true
            }
            .pointerInput(steps) {
                // While a step turns the page, the pager doesn't take swipes. One that starts just before that would count
                // as a tap here, or on the next book.
                if (steps != null) awaitPointerEventScope {
                    while (true) {
                        val touches = awaitPointerEvent(PointerEventPass.Initial).changes
                        if (steps.isTurning) touches.forEach { it.consume() }
                    }
                }
            }
            .focusWhile(isCurrent)
            .focusRequester(focus)
            .clickable(
                remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = tapLabel,
                onClick = onTap,
            )
            .stepActions(steps),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Lets a screen reader go from panel to panel. */
@Composable
private fun Modifier.stepActions(steps: PanelSteps?): Modifier {
    val nextPanel = stringResource(R.string.reader_next_panel)
    val previousPanel = stringResource(R.string.reader_previous_panel)
    return semantics {
        if (steps != null) customActions = listOf(
            CustomAccessibilityAction(nextPanel) { steps.step(forward = true); true },
            CustomAccessibilityAction(previousPanel) { steps.step(forward = false); true },
        )
    }
}

/** The arrow keys go to the pages beside the current one. Tab doesn't, or it would only leave the book at its end. */
private fun Modifier.focusWhile(isCurrent: Boolean) = this
    .focusProperties {
        onEnter = {
            val isTab = requestedFocusDirection in listOf(FocusDirection.Next, FocusDirection.Previous)
            if (isTab && !isCurrent) cancelFocusChange()
        }
    }
    .focusGroup()

/** A press of Page Down or Page Up. Each one is new, also if it leads to the same page as the last. */
private class PageTurn(val index: Int)

/** Page Down goes on, also past the end, and Page Up goes back. In manga, the pager itself would do the opposite. */
private fun Modifier.pageKeys(
    state: PagerState,
    isTurning: () -> Boolean,
    onTurn: (index: Int) -> Unit,
    onPastEnd: () -> Unit,
) = onPreviewKeyEvent { event ->
    val isDown = event.key == Key.PageDown
    if (!isDown && event.key != Key.PageUp || event.isCtrlPressed) return@onPreviewKeyEvent false
    if (isDown && state.isAtEnd) {
        if (event.isFirstPress) onPastEnd()
    } else if (event.type == KeyEventType.KeyDown && !isTurning()) {
        // While a page moves into place, it's the one to start from. `targetPage` is behind if keys are pressed quickly.
        val from = if (state.currentPageOffsetFraction == 0f) state.currentPage else state.targetPage
        val page = (from + if (isDown) 1 else -1).coerceIn(0, state.pageCount - 1)
        state.requestScrollToPage(page)
        onTurn(page)
    }
    true
}

/**
 * How far a page is zoomed in, and where. It's whole again once it's off the screen.
 *
 * When the phone is turned, the same part of the page stays in the middle. Telephoto saves that in pixels of a page that
 * fits the screen, and after turning, those are somewhere else on the page.
 */
@OptIn(ExperimentalTelephotoApi::class)
@Composable
private fun rememberZoom(isOffScreen: () -> Boolean): ZoomableState {
    val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_ZOOM), hardwareShortcutsSpec = HardwareShortcutsSpec.Disabled)
    // The page's `size`, and what's in the middle of the screen, from 0 to 1 across and down.
    // Nothing is saved of a page that went off the screen at once, because the user went to another part of the book.
    val saver = Saver<List<Float>?, List<Float>>(save = { seen -> seen.takeUnless { isOffScreen() } }, restore = { it })
    var lastSeen by rememberSaveable(stateSaver = saver) { mutableStateOf(null) }
    LaunchedEffect(zoom) {
        launch {
            // A touch can cancel the reset. With `collect`, that would also be the end of this.
            snapshotFlow(isOffScreen).filter { it }.collectLatest {
                lastSeen = null
                zoom.resetZoom(snap())
            }
        }
        snapshotFlow { zoom.contentTransformation.isSpecified }.first { isLoaded -> isLoaded }

        fun page() = with(zoom.coordinateSystem) { contentBounds(clipToViewport = false).rectIn(CoordinateSpace.Viewport) }
        val goBack = launch { // On its own, because a touch can cancel this too.
            zoom.resetZoom(snap())
            lastSeen?.let { (size, x, y) ->
                val middle = SpatialOffset(page().run { Offset(left + width * x, top + height * y) }, CoordinateSpace.Viewport)
                zoom.zoomBy(size, ZoomFocalPoint.moveToViewportCenter(middle), snap())
            }
        }
        goBack.join()
        snapshotFlow {
            val screen = zoom.coordinateSystem.viewportSize
            val page = page()
            val (_, x, y) = lastSeen.takeIf { zoom.isZoomedIn } ?: listOf(1f, 0.5f, 0.5f)
            listOf(
                zoom.size,
                // Where all of it fits, it's always in the middle, so this keeps where it was before turning the phone.
                if (page.width > screen.width) (screen.width / 2 - page.left) / page.width else x,
                if (page.height > screen.height) (screen.height / 2 - page.top) / page.height else y,
            )
        }.collect { lastSeen = it }
    }
    return zoom
}

@Composable
private fun Page(
    page: ReaderPage,
    visit: String,
    zoom: ZoomableState,
    steps: PanelSteps?,
    index: Int,
    isCurrent: Boolean,
    focus: FocusRequester,
    explain: @Composable (Throwable) -> String?,
    tapLabel: String,
    onTap: () -> Unit,
    onLoaded: (Boolean) -> Unit,
) {
    val panel = steps?.panelOn(index)
    val latestOnTap by rememberUpdatedState(onTap)
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalPlatformContext.current
    key(attempt) {
        val request = remember {
            ImageRequest.Builder(context)
                .data(page.imageUrl)
                .memoryCacheKeyExtra("visit", visit)
                // What failed may have been cached, so trying again asks the server.
                .diskCachePolicy(if (attempt == 0) CachePolicy.ENABLED else CachePolicy.WRITE_ONLY)
                .build()
        }
        SubcomposeAsyncImage(
            model = request,
            contentDescription = stringResource(R.string.reader_page_description, page.number),
            contentScale = ContentScale.Fit,
            loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
            error = { failure ->
                // The text has the direction of its language, not the book's. With another layout direction than the pager's,
                // a screen reader that asks for a page while it's turned would stop it halfway.
                ProvideTextStyle(LocalTextStyle.current.copy(textDirection = TextDirection.Content)) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(R.string.reader_page_failed, page.number), color = Color.White)
                        explain(failure.result.throwable)?.let { Text(it, color = Color.White, textAlign = TextAlign.Center) }
                        Box(Modifier.fillMaxWidth(MIDDLE), contentAlignment = Alignment.Center) {
                            Button({ attempt++ }) {
                                Text(stringResource(R.string.reader_retry), textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            },
            success = {
                DisposableEffect(Unit) {
                    onLoaded(true)
                    onDispose { onLoaded(false) }
                }
                val size = painter.intrinsicSize
                zoom.setContentLocation(ZoomableContentLocation.scaledInsideAndCenterAligned(size))
                val showsPanel = panel != null
                val latestShowsPanel by rememberUpdatedState(showsPanel)
                LaunchedEffect(steps, showsPanel) {
                    // Not only once, because `rememberZoom` may still zoom in after the phone was turned.
                    snapshotFlow { zoom.isChanged }.filter { it }.collectLatest {
                        if (showsPanel) zoom.resetZoom(ZoomOut) else steps?.stayWhole(index)
                    }
                }
                val taps = Modifier.pointerInput(zoom) {
                    coroutineScope {
                        detectTaps(
                            onlySingle = { latestShowsPanel },
                            onTap = {
                                latestOnTap()
                                // A touch stops a page that was pinched too small from getting its size back.
                                if (zoom.size < 0.99f) launch { zoom.resetZoom(ZoomOut) }
                            },
                            onDoubleTap = { tappedAt ->
                                launch {
                                    if (zoom.isZoomedIn) zoom.resetZoom(ZoomOut) else zoom.zoomBy(DOUBLE_TAP_ZOOM, tappedAt)
                                }
                            },
                        )
                    }
                }
                val gestures = if (showsPanel) EnabledZoomGestures.None else EnabledZoomGestures.ZoomAndPan
                Box(taps.zoomable(zoom, gestures, onDoubleClick = null)) {
                    Box(Modifier.fillMaxSize().fillWith(panel, size, isAnimated = isCurrent)) {
                        // The zoom makes a small page as large as the screen, so it's only made smaller here.
                        this@SubcomposeAsyncImage.SubcomposeAsyncImageContent(
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Inside,
                        )
                        val zoomedIn by remember(zoom) { derivedStateOf { zoom.isZoomedIn } }
                        if (zoomedIn || showsPanel && isCurrent) SharpPage(request)
                    }
                }
            },
            // `detectTaps` is for a loaded page. This is for one that isn't, and for screen readers.
            modifier = Modifier
                .fillMaxSize()
                .focusWhile(isCurrent)
                .focusRequester(focus)
                .clickable(
                    remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = tapLabel,
                    // While a step turns the page, the pager doesn't take swipes. One that starts just before that would
                    // count as a tap here.
                    onClick = { if (steps?.isTurning != true) onTap() },
                )
                .stepActions(steps),
        )
    }
}

/**
 * Moves and enlarges a page until [panel] fills the screen, or shows all of it if that's null. [image] is its size. The
 * rest of the page is dimmed.
 *
 * Unlike a whole page, a panel can't be moved out from under the camera or what Android shows, so it doesn't go there.
 */
@Composable
private fun Modifier.fillWith(panel: Rect?, image: Size, isAnimated: Boolean): Modifier {
    val animation = if (isAnimated) tween<Rect>(durationMillis = 300) else snap()
    val shown by animateRectAsState(panel?.inflate(PANEL_MARGIN) ?: WholePage, animation)
    val covered = with(WindowInsets.safeDrawing.asPaddingValues()) {
        with(LocalDensity.current) {
            Rect(
                calculateLeftPadding(LayoutDirection.Ltr).toPx(),
                calculateTopPadding().toPx(),
                calculateRightPadding(LayoutDirection.Ltr).toPx(),
                calculateBottomPadding().toPx(),
            )
        }
    }
    val margins by animateRectAsState(if (panel == null) Rect.Zero else covered, animation)

    /** How large the page is drawn in here, where a small one isn't enlarged. */
    fun drawnIn(box: Size) = image * min(min(box.width / image.width, box.height / image.height), 1f)

    return graphicsLayer {
        val fit = min(size.width / image.width, size.height / image.height)
        val width = size.width - margins.left - margins.right
        val height = size.height - margins.top - margins.bottom
        val scale = min(width / (shown.width * image.width), height / (shown.height * image.height)) / fit
        scaleX = min(scale, MAX_ZOOM)
        scaleY = scaleX
        val drawn = drawnIn(size)
        translationX = (0.5f - shown.center.x) * drawn.width * scaleX + (margins.left - margins.right) / 2
        translationY = (0.5f - shown.center.y) * drawn.height * scaleY + (margins.top - margins.bottom) / 2
    }.drawWithContent {
        drawContent()
        if (shown == WholePage) return@drawWithContent
        val drawn = drawnIn(size)
        val left = (size.width - drawn.width) / 2
        val top = (size.height - drawn.height) / 2
        clipRect(
            left + shown.left * drawn.width,
            top + shown.top * drawn.height,
            left + shown.right * drawn.width,
            top + shown.bottom * drawn.height,
            ClipOp.Difference,
        ) { drawRect(Dimming) }
    }
}

/**
 * The page in full size, up to Coil's limit of 4096 pixels a side. It goes over the one that was made to fit the screen,
 * which can be seen until this is loaded, and also if that fails.
 */
@Composable
private fun SharpPage(request: ImageRequest) {
    // The page was saved a moment ago. The server is only asked for it again if that file is gone.
    var savedOnly by remember { mutableStateOf(true) }
    key(savedOnly) { // Coil wouldn't load it again for another cache policy alone.
        AsyncImage(
            model = remember {
                request.newBuilder()
                    .size(ImageSize.ORIGINAL)
                    .memoryCachePolicy(CachePolicy.READ_ONLY) // It would push the other pages out.
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .networkCachePolicy(if (savedOnly) CachePolicy.DISABLED else CachePolicy.ENABLED)
                    .build()
            },
            contentDescription = null,
            onError = { savedOnly = false },
            contentScale = ContentScale.Inside,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Looks at each touch before the pages do, and keeps these taps from them. */
private suspend fun PointerInputScope.detectSideTaps(onTap: (isRight: Boolean) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown(pass = PointerEventPass.Initial)
    val isRight = down.position.x > size.width * (1 - SIDE)
    if (!isRight && down.position.x > size.width * SIDE) return@awaitEachGesture
    val up = waitForSingleTap(down) ?: return@awaitEachGesture
    up.consume()
    onTap(isRight)
}

/**
 * While a swipe is a step, this keeps all touches except taps from the pager, which would go to another page. The step
 * comes once the finger is lifted, because until then it may be Android's back swipe.
 */
private suspend fun PointerInputScope.detectSwipes(steps: PanelSteps, rightToLeft: Boolean) = awaitEachGesture {
    val down = awaitFirstDown(pass = PointerEventPass.Initial)
    if (!steps.takesSwipes) return@awaitEachGesture
    val page = steps.currentPage
    var isTap = true
    var hasOneFinger = true
    do {
        val touches = awaitPointerEvent(PointerEventPass.Initial).changes
        // This was a tap on a side, or Android took it over for its back swipe.
        if (touches.any { it.isConsumed }) return@awaitEachGesture
        hasOneFinger = hasOneFinger && touches.size == 1
        val moved = touches.first().position - down.position
        if (isTap && (!hasOneFinger || moved.getDistance() > viewConfiguration.touchSlop)) {
            isTap = false
            steps.keepTurningTo(page)
        }
        if (!isTap) touches.forEach { it.consume() }
        val isLifted = touches.none { it.pressed }
        if (isLifted && hasOneFinger && abs(moved.x) > maxOf(MinSwipe.toPx(), abs(moved.y))) {
            steps.step(forward = (moved.x < 0) != rightToLeft)
        }
    } while (!isLifted)
}

/**
 * For the end of the book, where the pager can't go any further. This only watches the touches, because the pager still
 * goes back. Like in [detectSwipes], it may be Android's back swipe until the finger is lifted.
 */
private suspend fun PointerInputScope.detectSwipesPast(state: PagerState, onSwipe: (isLeft: Boolean) -> Unit) =
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!state.isAtEnd) return@awaitEachGesture // This may be the swipe that goes there.
        while (true) {
            val touches = awaitPointerEvent(PointerEventPass.Initial).changes
            if (touches.size > 1 || touches.any { it.isConsumed }) return@awaitEachGesture
            if (touches.any { it.pressed }) continue
            val moved = touches.first().position - down.position
            if (abs(moved.x) > maxOf(MinSwipe.toPx(), abs(moved.y))) onSwipe(moved.x < 0)
            return@awaitEachGesture
        }
    }

/**
 * Null if it wasn't a tap. With [waitForTap], one would be lost while a page is still moving, because the pager then takes
 * every touch.
 */
private suspend fun AwaitPointerEventScope.waitForSingleTap(down: PointerInputChange): PointerInputChange? {
    var isTap = true
    while (true) {
        val touches = awaitPointerEvent(PointerEventPass.Initial).changes
        isTap = isTap && touches.size == 1 && touches.none {
            it.isConsumed || (it.position - down.position).getDistance() > viewConfiguration.touchSlop
        }
        if (touches.none { it.pressed }) return touches.first().takeIf { isTap }
    }
}

/**
 * Telephoto has this too, but it loses a tap if a swipe quickly follows. This looks at each touch before Telephoto.
 *
 * While [onlySingle], Telephoto's gestures are off. Then this keeps all touches from the page's `clickable`, which
 * would take any swipe for a tap.
 */
private suspend fun PointerInputScope.detectTaps(
    onlySingle: () -> Boolean,
    onTap: () -> Unit,
    onDoubleTap: (Offset) -> Unit,
) = awaitEachGesture {
    val first = awaitFirstDown(pass = PointerEventPass.Initial)
    if (onlySingle()) {
        first.consume()
        if (waitForSingleTap(first) != null) onTap()
        return@awaitEachGesture
    }
    val firstUp = waitForTap(first) ?: return@awaitEachGesture
    val second = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) {
        var down: PointerInputChange
        do {
            down = awaitFirstDown(pass = PointerEventPass.Initial)
            // A finger can also leave the screen for a moment without the user meaning to.
        } while (down.uptimeMillis - firstUp.uptimeMillis < viewConfiguration.doubleTapMinTimeMillis)
        down
    }
    if (second != null && waitForTap(second) != null) onDoubleTap(second.position) else onTap()
}

/** Null if it wasn't a tap. Compose takes a swipe for one if nothing moved, as when the page is already at its edge. */
private suspend fun AwaitPointerEventScope.waitForTap(down: PointerInputChange): PointerInputChange? =
    waitForUpOrCancellation(PointerEventPass.Initial)
        ?.takeIf { up -> (up.position - down.position).getDistance() < viewConfiguration.touchSlop }

/** How large a page is, compared to when all of it fits on the screen. 0 if it hasn't loaded. */
private val ZoomableState.size get() = contentTransformation.scaleMetadata.userZoom

private val ZoomableState.isZoomedIn get() = size > 1.01f

/** Also true if it was pinched too small, and hasn't got its size back yet. */
private val ZoomableState.isChanged get() = isZoomedIn || size > 0f && size < 0.99f
