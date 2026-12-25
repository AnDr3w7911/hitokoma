package io.github.andr3w7911.hitokoma.detection

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ShrinkTest {
    /** A page with only gray pixels. Each row has their brightness, from 0 to 255. */
    private fun grayPage(vararg rows: List<Int>) = PagePixels(
        argb = rows.flatMap { row -> row.map { rgb(it, it, it) } }.toIntArray(),
        width = rows.first().size,
        height = rows.size,
    )

    private fun rgb(red: Int, green: Int, blue: Int) = (255 shl 24) or (red shl 16) or (green shl 8) or blue

    private fun assertShrinks(page: PagePixels, size: Int, vararg expected: Float) =
        assertArrayEquals(expected, page.shrink(size, gray = true), 0.01f)

    @Test fun `averages the pixels that become one`() = assertShrinks(
        grayPage(
            listOf(0, 100, 10, 10),
            listOf(100, 200, 10, 10),
            listOf(50, 50, 0, 0),
            listOf(50, 50, 0, 40),
        ),
        size = 2,
        100f, 10f,
        50f, 10f,
    )

    @Test fun `shares a pixel that ends up in two`() = assertShrinks(
        grayPage(
            listOf(30, 60, 90),
            listOf(30, 60, 90),
            listOf(120, 120, 120),
        ),
        size = 2,
        40f, 80f, // The one in the middle counts for half: (30 + 60 / 2) / 1.5
        93.33f, 106.67f,
    )

    @Test fun `squashes a page that isn't square`() = assertShrinks(
        grayPage(listOf(10, 30), listOf(20, 40), listOf(30, 50), listOf(40, 60)),
        size = 2,
        15f, 35f,
        35f, 55f,
    )

    @Test fun `stretches a page that's smaller`() {
        assertShrinks(grayPage(listOf(70)), size = 2, 70f, 70f, 70f, 70f)
        assertShrinks(
            grayPage(listOf(0, 90)),
            size = 3,
            0f, 45f, 90f,
            0f, 45f, 90f,
            0f, 45f, 90f,
        )
    }

    @Test fun `keeps a plain color, whatever the page's size`() {
        for ((width, height) in listOf(1987 to 3057, 383 to 385, 1 to 2000, 5000 to 3)) {
            val page = PagePixels(IntArray(width * height) { rgb(200, 200, 200) }, width, height)
            assertArrayEquals("$width x $height", FloatArray(384 * 384) { 200f }, page.shrink(384, gray = true), 0.1f)
        }
    }

    @Test fun `keeps red, green and blue apart`() {
        val page = PagePixels(intArrayOf(rgb(10, 20, 30), rgb(30, 40, 50)), width = 2, height = 1)
        assertArrayEquals(floatArrayOf(20f, 30f, 40f), page.shrink(1, gray = false), 0.01f)
    }

    @Test fun `green looks brighter than red, and red brighter than blue`() {
        val page = PagePixels(intArrayOf(rgb(100, 0, 0), rgb(0, 100, 0), rgb(0, 0, 100)), width = 3, height = 1)
        assertArrayEquals(floatArrayOf(29.9f, 58.7f, 11.4f), page.shrink(3, gray = true).copyOf(3), 0.01f)
    }

    @Test fun `a page has as many pixels as its size says`() {
        assertThrows(IllegalArgumentException::class.java) { PagePixels(IntArray(5), width = 2, height = 3) }
        assertThrows(IllegalArgumentException::class.java) { PagePixels(IntArray(0), width = 0, height = 0) }
    }
}
