package io.github.andr3w7911.hitokoma.detection

import kotlin.math.min

/**
 * An area of a page. Its sides are fractions of the page's width and height, and can be slightly outside of the page.
 * [score] is how sure the model is, from 0 to 1.
 */
data class PageBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val score: Float) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
}

/** Panels next to each other can overlap by this much of the smaller one, because the gap between them can slant. */
private const val OVERLAP = 0.15f

/** Panels are in the same row if their tops are this close. */
private const val LEVEL = 0.05f

/** How far outside of a panel a balloon's center can be. */
private const val EDGE = 0.01f

/** What has its center below this is a copyright line, which isn't in a panel. */
private const val FOOTER = 0.975f

/**
 * Sorts panels by cutting the page into rows, then each row into columns, and so on. Where they overlap too much for
 * that, it goes by their tops.
 */
fun readingOrder(panels: List<PageBox>, rightToLeft: Boolean): List<PageBox> {
    if (panels.size < 2) return panels
    val start = { panel: PageBox -> if (rightToLeft) 1 - panel.right else panel.left }
    val end = { panel: PageBox -> if (rightToLeft) 1 - panel.left else panel.right }
    val (first, rest) = cut(panels, PageBox::top, PageBox::bottom)
        ?: cut(panels, start, end)
        ?: return fromTheTop(panels, start)
    return readingOrder(first, rightToLeft) + readingOrder(rest, rightToLeft)
}

/** Null if there's no line between the panels to cut along. */
private fun cut(
    panels: List<PageBox>,
    start: (PageBox) -> Float,
    end: (PageBox) -> Float,
): Pair<List<PageBox>, List<PageBox>>? {
    fun isBefore(a: PageBox, b: PageBox) = end(a) - start(b) <= OVERLAP * min(end(a) - start(a), end(b) - start(b))
    val sorted = panels.sortedBy(start)
    return (1..sorted.lastIndex)
        .map { sorted.take(it) to sorted.drop(it) }
        .firstOrNull { (first, rest) -> first.all { a -> rest.all { b -> isBefore(a, b) } } }
}

/** The highest panels, from one side to the other, then the highest of the rest, and so on. */
private fun fromTheTop(panels: List<PageBox>, start: (PageBox) -> Float): List<PageBox> {
    if (panels.isEmpty()) return panels
    val top = panels.minOf { it.top }
    val (row, rest) = panels.partition { it.top <= top + LEVEL }
    return row.sortedBy(start) + fromTheTop(rest, start)
}

/** True if a balloon's center is outside of every panel, because the panel around it was probably missed. */
fun isPanelMissing(panels: List<PageBox>, balloons: List<PageBox>): Boolean = balloons.any { balloon ->
    balloon.centerY < FOOTER && panels.none { panel ->
        balloon.centerX in panel.left - EDGE..panel.right + EDGE &&
            balloon.centerY in panel.top - EDGE..panel.bottom + EDGE
    }
}
