package io.github.andr3w7911.hitokoma.detection

import kotlin.math.max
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

/** The least they can overlap, because the model isn't exact. */
private const val MIN_OVERLAP = 0.01f

/** Panels are in the same row if their tops are this close. */
private const val LEVEL = 0.05f

/** How far outside of a panel the center of a balloon or a half-seen panel can be. */
private const val EDGE = 0.01f

/** What has its center below this is a copyright line, which isn't in a panel. */
private const val FOOTER = 0.975f

/**
 * If the model is less sure than this of any panel, something is usually wrong on that page. On correct pages of
 * ordinary comics, it's nearly always more than 0.9 sure.
 */
private const val SURE = 0.65f

/** Below this, the model only half sees a panel. It isn't shown, but can be a sign that one was missed. */
internal const val SEEN = 0.5f

/** The panels to show one after the other, or none if the page should be shown whole. */
fun Detection.panelsToShow(rightToLeft: Boolean): List<PageBox> {
    if (this !is Detection.Found) return emptyList()
    val (seen, halfSeen) = panels.partition { it.score >= SEEN }
    if (seen.any { it.score < SURE } || isPanelMissing(seen, balloons + halfSeen)) return emptyList()
    return readingOrder(seen, rightToLeft)
}

/**
 * Sorts panels by cutting the page into rows, then each row into columns, and so on. Where they overlap too much for
 * that, the highest ones come first.
 */
internal fun readingOrder(panels: List<PageBox>, rightToLeft: Boolean): List<PageBox> {
    if (panels.size < 2) return panels
    val start = { panel: PageBox -> if (rightToLeft) 1 - panel.right else panel.left }
    val end = { panel: PageBox -> if (rightToLeft) 1 - panel.left else panel.right }
    val parts = cut(panels, PageBox::top, PageBox::bottom) ?: cut(panels, start, end)
    if (parts != null) return readingOrder(parts.first, rightToLeft) + readingOrder(parts.second, rightToLeft)
    val top = panels.minOf { it.top }
    val (lower, highest) = panels.partition { it.top > top + LEVEL }
    return highest.sortedBy(start) + readingOrder(lower, rightToLeft)
}

/** Null if there's no line between the panels to cut along. */
private fun cut(
    panels: List<PageBox>,
    start: (PageBox) -> Float,
    end: (PageBox) -> Float,
): Pair<List<PageBox>, List<PageBox>>? {
    fun isBefore(a: PageBox, b: PageBox): Boolean {
        val smaller = min(end(a) - start(a), end(b) - start(b))
        return end(a) - start(b) <= max(MIN_OVERLAP, OVERLAP * smaller)
    }
    val sorted = panels.sortedBy(start)
    return (1..sorted.lastIndex)
        .map { sorted.take(it) to sorted.drop(it) }
        .firstOrNull { (first, rest) -> first.all { a -> rest.all { b -> isBefore(a, b) } } }
}

/** True if the center of a balloon or a half-seen panel is outside of every panel. Then one was probably missed. */
internal fun isPanelMissing(panels: List<PageBox>, signs: List<PageBox>): Boolean = signs.any { sign ->
    sign.centerY < FOOTER && panels.none { panel ->
        sign.centerX in panel.left - EDGE..panel.right + EDGE && sign.centerY in panel.top - EDGE..panel.bottom + EDGE
    }
}
