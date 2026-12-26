package io.github.andr3w7911.hitokoma.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutTest {
    private fun box(left: Float, top: Float, right: Float, bottom: Float) =
        PageBox(left, top, right, bottom, score = 1f)

    private fun panelsToShow(
        panels: List<PageBox>,
        balloons: List<PageBox> = emptyList(),
        rightToLeft: Boolean = false,
    ) = Detection.Found(panels, balloons).panelsToShow(rightToLeft)

    private val topLeft = box(0.05f, 0.05f, 0.48f, 0.45f)
    private val topRight = box(0.52f, 0.05f, 0.95f, 0.45f)
    private val bottom = box(0.05f, 0.5f, 0.95f, 0.95f)

    private fun assertOrder(vararg expected: PageBox, rightToLeft: Boolean = false) {
        assertEquals(expected.toList(), readingOrder(expected.reversed(), rightToLeft))
        assertEquals(expected.toList(), readingOrder(expected.sortedBy { it.right }, rightToLeft))
    }

    @Test fun `shows the panels in reading order`() {
        val panels = listOf(bottom, topRight, topLeft)
        assertEquals(listOf(topLeft, topRight, bottom), panelsToShow(panels))
        assertEquals(listOf(topRight, topLeft, bottom), panelsToShow(panels, rightToLeft = true))
    }

    @Test fun `shows the whole page if the model isn't sure of a panel`() {
        val sure = topRight.copy(score = 0.66f)
        assertEquals(listOf(topLeft, sure), panelsToShow(listOf(topLeft, sure)))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(topLeft, topRight.copy(score = 0.64f))))
    }

    @Test fun `shows the whole page if the model half sees another panel`() {
        val halfSeen = bottom.copy(score = 0.4f)
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(topLeft, topRight, halfSeen)))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(halfSeen)))
    }

    @Test fun `shows the whole page if the model half sees a large panel around a small one`() {
        val large = box(0f, 0f, 1f, 1f).copy(score = 0.4f)
        val small = box(0.3f, 0.3f, 0.7f, 0.7f)
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(large, small)))
    }

    @Test fun `ignores what the model half sees around panels it's sure of`() {
        val both = box(0f, 0f, 1f, 0.5f).copy(score = 0.4f)
        assertEquals(listOf(topLeft, topRight), panelsToShow(listOf(both, topLeft, topRight)))
    }

    @Test fun `ignores what the model half sees inside a panel`() {
        val halfSeen = box(0.1f, 0.6f, 0.5f, 0.9f).copy(score = 0.4f)
        assertEquals(listOf(topLeft, topRight, bottom), panelsToShow(listOf(halfSeen, topLeft, topRight, bottom)))
    }

    /** Around [topLeft] and [topRight]. */
    private val bothOnTop = box(0.05f, 0.05f, 0.95f, 0.45f).copy(score = 0.47f)

    @Test fun `shows two panels that share a balloon as one`() {
        val tooWide = box(0.4f, 0.05f, 0.95f, 0.45f).copy(score = 0.6f)
        val shared = box(0.35f, 0.1f, 0.55f, 0.2f)
        val panels = listOf(tooWide, bothOnTop, bottom)
        assertEquals(listOf(bothOnTop, bottom), panelsToShow(panels, listOf(shared)))
        assertEquals(listOf(bothOnTop, bottom), panelsToShow(panels, listOf(shared), rightToLeft = true))
    }

    @Test fun `joins a panel it's sure of with a missing one`() {
        val onLeft = box(0.1f, 0.1f, 0.3f, 0.2f)
        assertEquals(listOf(bothOnTop, bottom), panelsToShow(listOf(topRight, bothOnTop, bottom), listOf(onLeft)))
    }

    @Test fun `joins panels that are mostly in the half-seen one, without cutting them off`() {
        fun rightTo(bottom: Float) = topRight.copy(bottom = bottom, score = 0.6f)
        val low = bottom.copy(top = 0.6f)
        assertEquals(listOf(bothOnTop.copy(bottom = 0.52f), low), panelsToShow(listOf(rightTo(0.52f), bothOnTop, low)))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(rightTo(0.56f), bothOnTop, low)))
    }

    @Test fun `joins nothing if another panel reaches in too far`() {
        val unsure = topRight.copy(score = 0.6f)
        fun bottomFrom(top: Float) = bottom.copy(top = top)
        assertEquals(listOf(bothOnTop, bottomFrom(0.41f)), panelsToShow(listOf(unsure, bothOnTop, bottomFrom(0.41f))))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(unsure, bothOnTop, bottomFrom(0.39f))))
        // Reaches only into the part that isn't in the half-seen one.
        val lower = unsure.copy(bottom = 0.52f)
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(lower, bothOnTop, bottomFrom(0.46f))))
    }

    @Test fun `joins nothing if it half sees the same panel again`() {
        val unsure = bottom.copy(score = 0.6f)
        val again = bottom.copy(top = 0.51f, score = 0.4f)
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(topLeft, topRight, unsure, again)))
    }

    @Test fun `joins nothing if that leaves only one stop`() =
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(topLeft, topRight.copy(score = 0.6f), bothOnTop)))

    private val bothOnLeft = box(0.05f, 0.05f, 0.48f, 0.95f).copy(score = 0.47f)

    @Test fun `joins nothing across two rows, because they'd be read in the wrong order`() {
        val unsure = topLeft.copy(score = 0.6f)
        val lowerLeft = box(0.05f, 0.5f, 0.48f, 0.95f)
        val lowerRight = box(0.52f, 0.5f, 0.95f, 0.95f)
        val balloon = box(0.1f, 0.55f, 0.3f, 0.65f)
        for (rightToLeft in listOf(false, true)) {
            fun assertWhole(vararg panels: PageBox) =
                assertEquals(emptyList<PageBox>(), panelsToShow(panels.toList(), listOf(balloon), rightToLeft))
            assertWhole(unsure, topRight, lowerLeft, lowerRight, bothOnLeft)
            assertWhole(unsure, topRight, lowerRight, bothOnLeft)
            assertWhole(topLeft, topRight, lowerRight, bothOnLeft.copy(bottom = 0.75f))
        }
    }

    @Test fun `joins nothing across two rows, even if other panels in them were missed`() {
        val unsure = topRight.copy(score = 0.6f)
        val lowerLeft = box(0.05f, 0.52f, 0.48f, 0.95f)
        val lowerRight = box(0.52f, 0.52f, 0.95f, 0.95f)
        val bothOnRight = box(0.52f, 0.05f, 0.95f, 0.95f).copy(score = 0.45f)
        for (rightToLeft in listOf(false, true)) {
            fun assertWhole(vararg panels: PageBox) =
                assertEquals(emptyList<PageBox>(), panelsToShow(panels.toList(), rightToLeft = rightToLeft))
            assertWhole(unsure, lowerLeft, lowerRight, bothOnRight)
            assertWhole(unsure, topLeft, bothOnRight)
        }
    }

    @Test fun `joins nothing if another panel in that row was missed`() {
        fun upTo(right: Float) = box(0.05f, 0.05f, right, 0.45f).copy(score = 0.4f)
        val unsure = box(0.05f, 0.05f, 0.35f, 0.45f).copy(score = 0.6f)
        assertEquals(listOf(upTo(0.8f), bottom), panelsToShow(listOf(unsure, upTo(0.8f), bottom)))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(unsure, upTo(0.74f), bottom)))
        // Two rows, with nothing found on the right.
        val low = bottom.copy(top = 0.7f)
        val leftSide = box(0.05f, 0.05f, 0.48f, 0.65f).copy(score = 0.4f)
        val lowerLeft = box(0.05f, 0.4f, 0.48f, 0.65f)
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(unsure.copy(bottom = 0.35f), lowerLeft, leftSide, low)))
    }

    @Test fun `joins nothing if that's nearly the whole page`() {
        val title = box(0.3f, 0.02f, 0.7f, 0.06f)
        fun bothFrom(top: Float) = box(0.03f, top, 0.97f, 0.97f).copy(score = 0.4f)
        val unsure = box(0.03f, 0.2f, 0.48f, 0.97f).copy(score = 0.6f)
        assertEquals(listOf(title, bothFrom(0.15f)), panelsToShow(listOf(title, unsure, bothFrom(0.15f))))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(title, unsure, bothFrom(0.1f))))
    }

    @Test fun `joins panels beside one that's a little shorter`() {
        fun shorter(top: Float) = box(0.02f, top, 0.3f, 0.45f)
        val unsure = box(0.65f, 0.05f, 0.98f, 0.45f).copy(score = 0.6f)
        val both = box(0.32f, 0.05f, 0.98f, 0.45f).copy(score = 0.4f)
        assertEquals(listOf(shorter(0.12f), both), panelsToShow(listOf(shorter(0.12f), unsure, both)))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(shorter(0.14f), unsure, both)))
    }

    @Test fun `joins nothing across two rows, even if a tall panel is beside them too`() {
        val tall = box(0.02f, 0.05f, 0.3f, 0.95f)
        val upper = box(0.35f, 0.05f, 0.63f, 0.48f)
        val lower = box(0.35f, 0.52f, 0.63f, 0.95f)
        val unsure = box(0.68f, 0.05f, 0.98f, 0.48f).copy(score = 0.6f)
        val bothOnRight = box(0.68f, 0.05f, 0.98f, 0.95f).copy(score = 0.4f)
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(tall, upper, lower, unsure, bothOnRight)))
    }

    @Test fun `joins two panels beside a tall one`() {
        val tall = box(0.52f, 0.05f, 0.95f, 0.95f)
        val panels = listOf(topLeft.copy(score = 0.6f), tall, bothOnLeft)
        assertEquals(listOf(bothOnLeft, tall), panelsToShow(panels))
        assertEquals(listOf(tall, bothOnLeft), panelsToShow(panels, rightToLeft = true))
    }

    @Test fun `goes by the half-seen panel it's most sure of`() {
        val unsure = topLeft.copy(score = 0.6f)
        val middle = box(0.05f, 0.5f, 0.95f, 0.7f)
        val last = box(0.05f, 0.75f, 0.95f, 0.95f)
        val larger = bothOnTop.copy(bottom = 0.7f, score = 0.4f)
        val panels = listOf(unsure, topRight, middle, last)
        assertEquals(listOf(bothOnTop, middle, last), panelsToShow(panels + bothOnTop + larger))
        assertEquals(listOf(bothOnTop, middle, last), panelsToShow(panels + larger + bothOnTop))
    }

    @Test fun `shows the whole page if something else is wrong than the joined panels`() {
        val unsure = topRight.copy(score = 0.6f)
        val balloon = box(0.4f, 0.6f, 0.6f, 0.7f)
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(unsure, bothOnTop, bottom.copy(score = 0.6f))))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(unsure, bothOnTop, bottom.copy(score = 0.4f))))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(unsure, bothOnTop), listOf(balloon)))
    }

    @Test fun `shows the whole page if it's a single picture`() {
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(box(0.05f, 0.04f, 0.95f, 0.96f))))
        assertEquals(listOf(bottom), panelsToShow(listOf(bottom)))
    }

    @Test fun `shows the whole page if a box is broken`() =
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(topLeft, topRight.copy(top = Float.NaN))))

    @Test fun `shows the whole page if a panel is probably missing`() {
        val balloon = box(0.6f, 0.6f, 0.7f, 0.7f)
        assertEquals(listOf(topLeft, bottom), panelsToShow(listOf(topLeft, bottom), listOf(balloon)))
        assertEquals(emptyList<PageBox>(), panelsToShow(listOf(topLeft, topRight), listOf(balloon)))
    }

    @Test fun `shows the whole page if the models failed or are missing`() {
        val problem = IllegalStateException()
        for (detection in listOf(Detection.ModelsMissing, Detection.ModelsFailed(problem), Detection.Failed(problem))) {
            assertEquals(emptyList<PageBox>(), detection.panelsToShow(rightToLeft = false))
        }
    }

    @Test fun `reads rows from left to right`() = assertOrder(topLeft, topRight, bottom)

    @Test fun `reads manga from right to left`() = assertOrder(topRight, topLeft, bottom, rightToLeft = true)

    @Test fun `reads a tall panel before the ones beside it`() {
        val tall = box(0.05f, 0.05f, 0.45f, 0.95f)
        val upper = box(0.5f, 0.05f, 0.95f, 0.5f)
        val lower = box(0.5f, 0.52f, 0.95f, 0.95f)
        assertOrder(tall, upper, lower)
        assertOrder(upper, lower, tall, rightToLeft = true)
    }

    @Test fun `panels in a row can overlap a little`() =
        assertOrder(topLeft.copy(right = 0.53f), topRight, bottom.copy(top = 0.44f))

    @Test fun `reads two stacked panels before the tall one beside them, even if the gap slants`() {
        val upper = box(0.05f, 0.05f, 0.52f, 0.5f)
        val lower = box(0.05f, 0.51f, 0.52f, 0.95f)
        val tall = box(0.47f, 0.05f, 0.95f, 0.95f)
        assertOrder(upper, lower, tall)
        assertOrder(tall, upper, lower, rightToLeft = true)
    }

    @Test fun `reads a thin panel together with the one under it`() {
        val thin = box(0.5f, 0.05f, 0.95f, 0.07f)
        val under = box(0.5f, 0.075f, 0.95f, 0.95f)
        val tall = box(0.05f, 0.051f, 0.45f, 0.95f)
        assertOrder(tall, thin, under)
        assertOrder(thin, under, tall, rightToLeft = true)
    }

    @Test fun `panels that overlap a lot are still in one row if their tops are almost level`() {
        val left = box(0.05f, 0.651f, 0.6f, 0.95f)
        val right = box(0.45f, 0.649f, 0.95f, 0.95f)
        assertOrder(left, right)
        assertOrder(right, left.copy(top = 0.649f), rightToLeft = true)
        assertOrder(right.copy(top = 0.651f), left.copy(top = 0.649f), rightToLeft = true)
    }

    @Test fun `goes by the top and the side where panels overlap too much to cut the page`() {
        // Each reaches into the next one, around a small panel in the middle.
        val above = box(0f, 0f, 0.7f, 0.4f)
        val right = box(0.6f, 0f, 1f, 0.7f)
        val left = box(0f, 0.3f, 0.4f, 1f)
        val below = box(0.3f, 0.6f, 1f, 1f)
        assertOrder(above, right, left, below)
        assertOrder(right, above, left, below, rightToLeft = true)
    }

    @Test fun `a panel that overlaps too much doesn't change the order of the ones after it`() {
        val behind = box(0f, 0f, 1f, 1f)
        val upper = box(0.05f, 0.1f, 0.48f, 0.5f)
        val lower = box(0.05f, 0.52f, 0.48f, 0.95f)
        val tall = box(0.52f, 0.1f, 0.95f, 0.95f)
        assertOrder(behind, upper, lower, tall)
        assertOrder(behind, tall, upper, lower, rightToLeft = true)
    }

    @Test fun `a thin strip can overlap the row under it a little`() {
        val strip = box(0.06f, 0.05f, 0.95f, 0.09f)
        assertOrder(strip, topLeft.copy(top = 0.083f), topRight.copy(top = 0.083f))
        assertOrder(strip, topRight.copy(top = 0.083f), topLeft.copy(top = 0.083f), rightToLeft = true)
    }

    @Test fun `a broken box doesn't break the page`() =
        assertEquals(2, readingOrder(listOf(topLeft, topLeft.copy(top = Float.NaN)), rightToLeft = false).size)

    @Test fun `a page can have one panel or none`() {
        assertOrder(bottom)
        assertEquals(emptyList<PageBox>(), readingOrder(emptyList(), rightToLeft = true))
    }

    @Test fun `a balloon outside of every panel means that one is missing`() {
        val balloon = box(0.3f, 0.7f, 0.5f, 0.8f)
        assertTrue(isPanelMissing(listOf(topLeft, topRight), listOf(balloon)))
        assertFalse(isPanelMissing(listOf(topLeft, topRight, bottom), listOf(balloon)))
        assertTrue(isPanelMissing(emptyList(), listOf(balloon)))
        assertFalse(isPanelMissing(listOf(topLeft), emptyList()))
    }

    @Test fun `a balloon can reach out of its panel, but not much more than half of it`() {
        fun balloonAt(centerX: Float) = listOf(box(centerX - 0.1f, 0.3f, centerX + 0.1f, 0.4f))
        assertFalse(isPanelMissing(listOf(topLeft), balloonAt(topLeft.right + 0.005f)))
        assertTrue(isPanelMissing(listOf(topLeft), balloonAt(topLeft.right + 0.015f)))
    }

    @Test fun `ignores a copyright line at the bottom, but not a balloon that reaches down there`() {
        assertFalse(isPanelMissing(listOf(topLeft), listOf(box(0.4f, 0.97f, 0.6f, 0.99f))))
        assertTrue(isPanelMissing(listOf(topLeft), listOf(box(0.4f, 0.8f, 0.6f, 0.99f))))
    }
}
