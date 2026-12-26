package io.github.andr3w7911.hitokoma.reader

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect

/** For going back to a page. How many panels it has may not be known yet. */
private const val LAST_PANEL = Int.MAX_VALUE

/** Goes from panel to panel, and from the last one on a page to the first one on the next. */
@Stable
class PanelSteps internal constructor(
    private val pager: PagerState,
    private val panelsOn: (page: Int) -> List<Rect>,
    steps: MutableState<Map<Int, Int>>,
) {
    /** The panel the user got to on each page. One that's not in here starts at the first. */
    private var steps by steps
    private var turning by mutableIntStateOf(0)

    /** True while [step] turns the page. Without this, a touch would stop the page halfway. */
    internal val isTurning get() = turning > 0

    /** Null if the page has no panels, or none that are known yet. */
    internal fun panelOn(page: Int): Rect? = panelsOn(page).getOrNull(stepOn(page))

    private fun stepOn(page: Int) = (steps[page] ?: 0).coerceIn(0, maxOf(panelsOn(page).lastIndex, 0))

    internal suspend fun step(forward: Boolean) {
        val page = pager.targetPage
        val next = stepOn(page) + if (forward) 1 else -1
        if (next in panelsOn(page).indices) {
            steps += page to next
            // The tap may have stopped a swipe to this page. The pager could still go back to the one before.
            if (!isTurning && pager.currentPageOffsetFraction != 0f) turnTo(page)
            return
        }
        val nextPage = if (forward) page + 1 else page - 1
        if (nextPage !in 0 until pager.pageCount) return
        steps += nextPage to if (forward) 0 else LAST_PANEL
        turnTo(nextPage)
    }

    private suspend fun turnTo(page: Int) {
        turning++
        try {
            withFrameNanos {} // If the tap stopped a swipe, the pager needs until then to let go of it.
            pager.animateScrollToPage(page)
        } finally {
            turning--
        }
    }
}

/** [panelsOn] gives the panels of a page in reading order. Their sides are fractions of the page's width and height. */
@Composable
fun rememberPanelSteps(pager: PagerState, panelsOn: (page: Int) -> List<Rect>): PanelSteps {
    val latestPanelsOn by rememberUpdatedState(panelsOn)
    val steps = rememberSaveable { mutableStateOf(emptyMap<Int, Int>()) }
    return remember(pager) { PanelSteps(pager, { latestPanelsOn(it) }, steps) }
}
