package io.github.andr3w7911.hitokoma.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.FloatBuffer
import java.nio.LongBuffer

class ModelOutputTest {
    private fun floats(vararg values: Float) = FloatBuffer.wrap(values)

    private fun assertBox(left: Float, top: Float, right: Float, bottom: Float, score: Float, box: PageBox) {
        val expected = listOf(left, top, right, bottom, score)
        val actual = with(box) { listOf(this.left, this.top, this.right, this.bottom, this.score) }
        expected.zip(actual).forEach { (e, a) -> assertEquals("$box", e, a, 0.001f) }
    }

    @Test fun `panels are given by their center and size`() {
        val panels = panelBoxes(boxes = floats(0.5f, 0.3f, 0.4f, 0.2f), labels = floats(9f, 2f))
        assertBox(0.3f, 0.2f, 0.7f, 0.4f, score = 0.881f, panels.single())
    }

    @Test fun `leaves out panels it doesn't even half see`() {
        val panels = panelBoxes(
            boxes = floats(
                0.1f, 0.1f, 0.1f, 0.1f,
                0.2f, 0.2f, 0.1f, 0.1f,
                0.3f, 0.3f, 0.1f, 0.1f,
                0.4f, 0.4f, 0.1f, 0.1f,
            ),
            labels = floats(0f, -0.9f, 0f, -0.8f, 0f, Float.NaN, 0f, 5f),
        )
        assertEquals(listOf(0.2f, 0.4f), panels.map { it.centerX })
    }

    @Test fun `balloons are given in pixels of the page`() {
        val balloons = balloonBoxes(
            boxes = floats(100f, 300f, 300f, 600f),
            labels = LongBuffer.wrap(longArrayOf(0)),
            scores = floats(0.9f),
            width = 1000,
            height = 1500,
        )
        assertBox(0.1f, 0.2f, 0.3f, 0.4f, score = 0.9f, balloons.single())
    }

    @Test fun `leaves out lettering, and balloons it isn't sure of`() {
        val balloons = balloonBoxes(
            boxes = floats(
                1f, 1f, 2f, 2f,
                3f, 3f, 4f, 4f,
                5f, 5f, 6f, 6f,
                7f, 7f, 8f, 8f,
            ),
            labels = LongBuffer.wrap(longArrayOf(0, 1, 2, 0)),
            scores = floats(0.49f, 0.9f, 0.9f, 0.5f),
            width = 10,
            height = 10,
        )
        assertBox(0.7f, 0.7f, 0.8f, 0.8f, score = 0.5f, balloons.single())
    }

    @Test fun `a page can have nothing on it`() {
        assertTrue(panelBoxes(floats(), floats()).isEmpty())
        assertTrue(balloonBoxes(floats(), LongBuffer.allocate(0), floats(), width = 10, height = 10).isEmpty())
    }
}
