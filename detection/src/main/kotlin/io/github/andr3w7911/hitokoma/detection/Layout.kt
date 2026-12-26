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
    val width get() = right - left
    val height get() = bottom - top
}

/** Panels next to each other can overlap by this much of the smaller one, because the gap between them can slant. */
private const val OVERLAP = 0.15f

/** The least they can overlap, because the model isn't exact. */
private const val MIN_OVERLAP = 0.01f

/** Panels are in the same row if their tops are this close. */
private const val LEVEL = 0.05f

/** How far outside of a panel a balloon's center can be. */
private const val EDGE = 0.01f

/** What has its center below this is a copyright line, which isn't in a panel. */
private const val FOOTER = 0.975f

/**
 * If the model is less sure than this of any panel, something is usually wrong on that page. On correct pages of
 * ordinary comics, it's nearly always more than 0.9 sure.
 */
private const val SURE = 0.65f

/**
 * Below this, the model only half sees a panel. It isn't shown by itself, but can be a sign that one was missed or that
 * two share a balloon.
 */
internal const val SEEN = 0.5f

/** A panel that takes up this much of the page's width and height would hardly be larger than the whole page. */
private const val FULL_PAGE = 0.85f

/** How much of a panel has to be in a larger one to be part of it. A row can be this much smaller than expected too. */
private const val INSIDE = 0.8f

/** Panels aren't joined if more than this of another one is in there too. */
private const val REACHES_IN = 0.1f

/**
 * The panels to show one after the other, or none if the page should be shown whole. If something looks wrong, it tries
 * to join panels in one place on the page, to see if that explains it.
 */
fun Detection.panelsToShow(rightToLeft: Boolean): List<PageBox> {
    if (this !is Detection.Found) return emptyList()
    val (seen, halfSeen) = panels.partition { it.score >= SEEN }
    val joined = halfSeen.sortedByDescending { it.score }.asSequence().mapNotNull { joinPanels(seen, it) }
    val stops = (sequenceOf(seen) + joined).firstOrNull { looksRight(it, halfSeen) }
    return readingOrder(stops.orEmpty(), rightToLeft)
}

/**
 * Makes one panel of those in the [halfSeen] one, or returns null if they don't belong together. A balloon over the gap
 * between two panels makes the model unsure of both, but it often half sees one around them.
 */
private fun joinPanels(panels: List<PageBox>, halfSeen: PageBox): List<PageBox>? {
    val (inside, others) = panels.partition { it.shareIn(halfSeen) >= INSIDE }
    // The whole page shows more than a single stop.
    if (inside.isEmpty() || others.isEmpty()) return null
    val all = inside + halfSeen
    val joined = PageBox(
        left = all.minOf { it.left },
        top = all.minOf { it.top },
        right = all.maxOf { it.right },
        bottom = all.maxOf { it.bottom },
        score = halfSeen.score,
    )
    val stops = others + joined
    val row = stops.filter { cutIntoRows(listOf(it, joined)) == null }
    val isWrong = joined.isFullPage ||
        // The model found the same panel twice.
        inside.any { joined.shareIn(it) >= INSIDE } ||
        others.any { it.shareIn(joined) > REACHES_IN } ||
        // If one beside it is shorter, it has panels of two rows in it, which aren't read together.
        row.any { min(it.bottom, joined.bottom) - max(it.top, joined.top) < INSIDE * joined.height } ||
        // If the row is narrower than the page's panels, another one was missed in it.
        row.map { it.width }.sum() < INSIDE * (stops.maxOf { it.right } - stops.minOf { it.left })
    return if (isWrong) null else stops
}

private val PageBox.isFullPage get() = width > FULL_PAGE && height > FULL_PAGE

/** How much of this box is in the [other] one, from 0 to 1. */
private fun PageBox.shareIn(other: PageBox): Float {
    val width = min(right, other.right) - max(left, other.left)
    val height = min(bottom, other.bottom) - max(top, other.top)
    return if (width <= 0 || height <= 0) 0f else width * height / (this.width * this.height)
}

/** False if one of [panels] is probably wrong or missing, or if it's a single picture. */
private fun Detection.Found.looksRight(panels: List<PageBox>, halfSeen: List<PageBox>): Boolean = when {
    // Joined panels have a lower score than this, which is fine.
    panels.any { it.score in SEEN..<SURE } -> false
    isPanelMissing(panels, balloons) -> false
    halfSeen.any { it.isMostlyOutside(panels) } -> false
    panels.any { (it.left + it.top + it.right + it.bottom).isNaN() } -> false
    else -> panels.singleOrNull()?.isFullPage != true
}

/**
 * Sorts panels by cutting the page into rows, then each row into columns, and so on. Where they overlap too much for
 * that, the highest ones come first.
 */
internal fun readingOrder(panels: List<PageBox>, rightToLeft: Boolean): List<PageBox> {
    if (panels.size < 2) return panels
    val start = { panel: PageBox -> if (rightToLeft) 1 - panel.right else panel.left }
    val end = { panel: PageBox -> if (rightToLeft) 1 - panel.left else panel.right }
    val parts = cutIntoRows(panels) ?: cut(panels, start, end)
    if (parts != null) return readingOrder(parts.first, rightToLeft) + readingOrder(parts.second, rightToLeft)
    val top = panels.minOf { it.top }
    val (lower, highest) = panels.partition { it.top > top + LEVEL }
    return highest.sortedBy(start) + readingOrder(lower, rightToLeft)
}

private fun cutIntoRows(panels: List<PageBox>) = cut(panels, PageBox::top, PageBox::bottom)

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

/** True if a balloon's center is outside of every panel, because the panel around it was probably missed. */
internal fun isPanelMissing(panels: List<PageBox>, balloons: List<PageBox>): Boolean = balloons.any { balloon ->
    balloon.centerY < FOOTER && panels.none { panel ->
        balloon.centerX in panel.left - EDGE..panel.right + EDGE &&
            balloon.centerY in panel.top - EDGE..panel.bottom + EDGE
    }
}

/** True if all [panels] together cover less than half of this one. That's measured at 20 x 20 points. */
private fun PageBox.isMostlyOutside(panels: List<PageBox>): Boolean {
    val steps = List(20) { (it + 0.5f) / 20 }
    val points = steps.flatMap { x -> steps.map { y -> left + x * (right - left) to top + y * (bottom - top) } }
    val covered = points.count { (x, y) -> panels.any { x in it.left..it.right && y in it.top..it.bottom } }
    return centerY < FOOTER && covered < points.size / 2
}
