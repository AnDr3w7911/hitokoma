package io.github.andr3w7911.hitokoma.detection

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * An area of a page. Its sides are fractions of the page's width and height, and can be slightly outside of the page.
 * [score] is how sure the model is, from 0 to 1.
 */
data class PageBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val score: Float) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
}

/** Panels can overlap by this much and still be next to each other. */
private const val OVERLAP = 0.025f

/** How far outside of a panel a balloon's center can be. */
private const val EDGE = 0.01f

/** What has its center below this is a copyright line, which isn't in a panel. */
private const val FOOTER = 0.975f

/** Sorts panels by cutting the page into rows, then each row into columns, and so on. */
fun readingOrder(panels: List<PageBox>, rightToLeft: Boolean): List<PageBox> {
    if (panels.size < 2) return panels
    val start = { panel: PageBox -> if (rightToLeft) 1 - panel.right else panel.left }
    val end = { panel: PageBox -> if (rightToLeft) 1 - panel.left else panel.right }
    val (first, rest) = cut(panels, PageBox::top, PageBox::bottom)
        ?: cut(panels, start, end)
        ?: return panels.sortedWith(compareBy({ (it.top * 10).roundToInt() }, start))
    return readingOrder(first, rightToLeft) + readingOrder(rest, rightToLeft)
}

/** Null if there's no line between the panels to cut along. */
private fun cut(
    panels: List<PageBox>,
    start: (PageBox) -> Float,
    end: (PageBox) -> Float,
): Pair<List<PageBox>, List<PageBox>>? {
    val sorted = panels.sortedBy(start)
    var reached = end(sorted.first())
    for (i in 1..sorted.lastIndex) {
        if (start(sorted[i]) >= reached - OVERLAP) return sorted.take(i) to sorted.drop(i)
        reached = max(reached, end(sorted[i]))
    }
    return null
}

/** True if a balloon is outside of every panel, because the panel around it was probably missed. */
fun isPanelMissing(panels: List<PageBox>, balloons: List<PageBox>): Boolean = balloons.any { balloon ->
    balloon.centerY < FOOTER && panels.none { panel ->
        balloon.centerX in panel.left - EDGE..panel.right + EDGE &&
            balloon.centerY in panel.top - EDGE..panel.bottom + EDGE
    }
}
