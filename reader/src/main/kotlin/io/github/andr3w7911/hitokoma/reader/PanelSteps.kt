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

/** For going back to a page. How many panels it has may not be known yet. */
private const val LAST_PANEL = Int.MAX_VALUE

/** The step before the first panel. */
private const val WHOLE_PAGE = -1

/** Goes from panel to panel, and from the last one on a page to the first one on the next. */
@Stable
class PanelSteps internal constructor(
    private val scope: CoroutineScope,
    private val pager: PagerState,
    private val isLoaded: (page: Int) -> Boolean,
    private val panelsOn: (page: Int) -> List<Rect>,
    steps: MutableState<Map<Int, Int>>,
) {
    /** The panel the user got to on each page. One that's not in here starts at the first. */
    private var steps by steps
    private var turns by mutableIntStateOf(0)
    private var turningTo = 0

    /** True while [step] turns the page. Without this, a touch would stop the page halfway. */
    internal val isTurning get() = turns > 0

    /** The page the next step starts from. */
    internal val currentPage get() = if (isTurning) turningTo else pager.targetPage

    /** True if a swipe is a step too. Otherwise the page is shown whole, and a swipe goes to another one. */
    internal val takesSwipes get() = isTurning || isLoaded(currentPage) && panelOn(currentPage) != null

    /** Null if the page is shown whole, because it has no panels, none are known yet, or the user zoomed in. */
    internal fun panelOn(page: Int): Rect? = panelsOn(page).getOrNull(stepOn(page))

    private fun stepOn(page: Int) = (steps[page] ?: 0).coerceAtMost(maxOf(panelsOn(page).lastIndex, 0))

    /** Panels that are found while the user looks around on the page wait for the next step, or for [goToPanel]. */
    internal fun stayWhole(page: Int) {
        steps += page to WHOLE_PAGE
    }

    fun goToPanel(page: Int) {
        if (steps[page] == WHOLE_PAGE) steps -= page
    }

    /** For [rememberPanelSteps], to go back to this panel later. Null if the user looks around on the page instead. */
    fun stepToSave(page: Int): Int? = (steps[page] ?: 0).takeIf { it != WHOLE_PAGE }

    internal fun step(forward: Boolean) {
        scope.launch {
            val page = currentPage
            val next = stepOn(page) + if (forward) 1 else -1
            val nextPage = if (forward) page + 1 else page - 1
            if (isLoaded(page) && next in panelsOn(page).indices) {
                steps += page to next
            } else if (nextPage in 0 until pager.pageCount) {
                steps += nextPage to if (forward) 0 else LAST_PANEL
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

/**
 * [panelsOn] gives the panels of a page in reading order. Their sides are fractions of the page's width and height.
 * While a page isn't loaded, a step goes to the next page, because the panels can't be seen. [initialSteps] has the panel
 * to start at for some pages. If a page has fewer panels by now, that's its last one.
 */
@Composable
fun rememberPanelSteps(
    pager: PagerState,
    initialSteps: Map<Int, Int>,
    isLoaded: (page: Int) -> Boolean,
    panelsOn: (page: Int) -> List<Rect>,
): PanelSteps {
    val scope = rememberCoroutineScope()
    val latestIsLoaded by rememberUpdatedState(isLoaded)
    val latestPanelsOn by rememberUpdatedState(panelsOn)
    val steps = rememberSaveable { mutableStateOf(initialSteps) }
    return remember(pager) { PanelSteps(scope, pager, { latestIsLoaded(it) }, { latestPanelsOn(it) }, steps) }
}
