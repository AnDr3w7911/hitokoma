package io.github.andr3w7911.hitokoma.reader

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/** For going back to a page. How many panels it has may not be known yet. */
private const val LAST_PANEL = Int.MAX_VALUE

/**
 * Goes from panel to panel, and from the last one on a page to the first one on the next. After the last page comes the
 * end of the book, which has no panels.
 */
@Stable
class PanelSteps internal constructor(
    private val scope: CoroutineScope,
    private val pager: PagerState,
    private val isLoaded: (page: Int) -> Boolean,
    private val panelsIfKnown: (page: Int) -> List<Rect>?,
    private val onPastEnd: () -> Unit,
    steps: MutableState<Map<Int, Int>>,
    whole: MutableState<Set<Int>>,
    private var openedAt: Int?,
) {
    /** The panel the user got to on each page. One that's not in here starts at the first. */
    private var steps by steps

    /** Pages the user looks around on. Panels that are found meanwhile wait for the next step, or for [goToPanel]. */
    private var whole by whole
    private var turns by mutableIntStateOf(0)
    private var turningTo = 0

    /** True while [step] turns the page. Without this, a touch would stop the page halfway. */
    internal val isTurning get() = turns > 0

    /** The page the next step starts from. */
    internal val currentPage get() = if (isTurning) turningTo else pager.targetPage

    /** True if a swipe is a step too. Otherwise the page is shown whole, and a swipe goes to another one. */
    internal val takesSwipes: Boolean
        get() = isTurning || if (isLoaded(currentPage)) panelOn(currentPage) != null else currentPage == openedAt

    private fun panelsOn(page: Int) = panelsIfKnown(page).orEmpty()

    internal val isAtEnd get() = pager.isAtEnd

    /** Null if the page is shown whole, because it has no panels, none are known yet, or the user zoomed in. */
    internal fun panelOn(page: Int): Rect? = if (page in whole) null else panelsOn(page).getOrNull(stepOn(page))

    private fun stepOn(page: Int) = (steps[page] ?: 0).coerceAtMost(maxOf(panelsOn(page).lastIndex, 0))

    internal fun stayWhole(page: Int) {
        whole += page
    }

    fun goToPanel(page: Int) {
        whole -= page
    }

    private fun goToPanel(page: Int, step: Int) {
        steps += page to step
        goToPanel(page)
    }

    /** Shows the page from its first panel, although the user may already have got further on it. */
    fun startOver(page: Int) {
        steps -= page
        goToPanel(page)
    }

    /** For [rememberPanelSteps], to go back to this panel later. Null if no step was taken to or on this page. */
    fun savedStep(page: Int): Int? = steps[page]

    /** At the end of the book, a step forward goes past it. One that comes while that's still moving in is too early. */
    internal fun step(forward: Boolean) {
        if (forward && !isTurning && pager.isAtEnd) return onPastEnd()
        scope.launch {
            val page = currentPage
            // The user can't see yet which panel they're at, and would skip the rest of the page.
            val isOpening = page == openedAt && !(isLoaded(page) && panelsIfKnown(page) != null)
            openedAt = null
            if (isOpening) return@launch
            val next = if (page in whole) stepOn(page) else stepOn(page) + if (forward) 1 else -1
            val nextPage = if (forward) page + 1 else page - 1
            if (isLoaded(page) && next in panelsOn(page).indices) {
                goToPanel(page, next)
            } else if (nextPage in 0 until pager.pageCount) {
                goToPanel(nextPage, if (forward) 0 else LAST_PANEL)
                return@launch turnTo(nextPage)
            }
            finishTurningTo(page)
        }
    }

    /** For a touch that may have stopped the pager on its way to [page]. */
    internal fun keepTurningTo(page: Int) {
        scope.launch { finishTurningTo(page) }
    }

    /** If a touch stopped a swipe to [page], the pager could still go back to the one before. */
    private suspend fun finishTurningTo(page: Int) {
        if (!isTurning && pager.currentPageOffsetFraction != 0f) turnTo(page)
    }

    private suspend fun turnTo(page: Int) {
        turningTo = page
        turns++
        try {
            withFrameNanos {} // If a touch stopped a swipe, the pager needs until then to let go of it.
            pager.animateScrollToPage(page)
        } finally {
            turns--
        }
    }
}

/** True once the end of the book has moved into place. It comes after the pages. */
internal val PagerState.isAtEnd
    get() = currentPage == pageCount - 1 && !isScrollInProgress && abs(currentPageOffsetFraction) < 0.01f

/**
 * [panelsOn] gives the panels of a page in reading order, or null if they aren't known yet. Their sides are fractions
 * of the page's width and height. While a page isn't loaded, a step goes to the next page, because the panels can't be
 * seen. [start] is the page and panel that a book opens at, or the last panel if there are fewer by now. Until that
 * panel can be shown, the first step does nothing. [onPastEnd] is called for a step forward from the end of the book.
 */
@Composable
fun rememberPanelSteps(
    pager: PagerState,
    start: Pair<Int, Int>?,
    isLoaded: (page: Int) -> Boolean,
    onPastEnd: () -> Unit,
    panelsOn: (page: Int) -> List<Rect>?,
): PanelSteps {
    val scope = rememberCoroutineScope()
    val latestIsLoaded by rememberUpdatedState(isLoaded)
    val latestPanelsOn by rememberUpdatedState(panelsOn)
    val latestOnPastEnd by rememberUpdatedState(onPastEnd)
    val steps = rememberSaveable { mutableStateOf(listOfNotNull(start).toMap()) }
    val whole = rememberSaveable { mutableStateOf(emptySet<Int>()) }
    return remember(pager) {
        PanelSteps(
            scope,
            pager,
            isLoaded = { latestIsLoaded(it) },
            panelsIfKnown = { latestPanelsOn(it) },
            onPastEnd = { latestOnPastEnd() },
            steps,
            whole,
            openedAt = start?.first,
        )
    }
}
