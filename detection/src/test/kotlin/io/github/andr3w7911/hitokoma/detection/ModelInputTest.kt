package io.github.andr3w7911.hitokoma.detection

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.nio.FloatBuffer

class ModelInputTest {
    /** Orange, next to black. */
    private val page = PagePixels(intArrayOf(0xFFFF8000.toInt(), 0xFF000000.toInt()), width = 2, height = 1)

    private fun input(put: FloatBuffer.() -> Unit): FloatArray {
        val buffer = FloatBuffer.allocate(3 * 2 * 2)
        repeat(2) { buffer.put() } // Every page uses the same buffer.
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }

    @Test fun `the panel model gets a gray page for each color`() = assertArrayEquals(
        floatArrayOf(
            0.473f, -2.118f, 0.473f, -2.118f, // Orange is 0.593 in gray, and this is (0.593 - 0.485) / 0.229.
            0.613f, -2.036f, 0.613f, -2.036f,
            0.833f, -1.804f, 0.833f, -1.804f,
        ),
        input { putGray(page, size = 2) },
        0.002f,
    )

    @Test fun `the balloon model gets the red, then the green, then the blue`() = assertArrayEquals(
        floatArrayOf(
            1f, 0f, 1f, 0f,
            0.502f, 0f, 0.502f, 0f,
            0f, 0f, 0f, 0f,
        ),
        input { putColors(page, size = 2) },
        0.001f,
    )
}
