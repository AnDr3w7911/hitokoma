package io.github.andr3w7911.hitokoma.detection

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min

/**
 * Runs the real models on real pages, and compares with what the prototype found. Neither may be in this repo, so this
 * is skipped without `-Pmodels=<folder> -Ppages=<folder>`.
 */
class ModelTest {
    private class ExpectedPage(val image: File) {
        val panels = mutableListOf<PageBox>()
        val balloons = mutableListOf<PageBox>()
    }

    /** Each line has a page's file, or the left, top, right and bottom of a panel or balloon on that page. */
    private fun readExpected(folder: File): List<ExpectedPage> {
        val pages = mutableListOf<ExpectedPage>()
        File(folder, "expected.tsv").forEachLine { line ->
            val fields = line.split('\t')
            fun box(): PageBox {
                val (left, top, right, bottom) = fields.drop(1).map { it.toFloat() }
                return PageBox(left, top, right, bottom, score = 1f)
            }
            when (fields[0]) {
                "page" -> pages += ExpectedPage(File(folder, "pages/${fields[1]}"))
                "panel" -> pages.last().panels += box()
                "balloon" -> pages.last().balloons += box()
            }
        }
        return pages
    }

    private fun decode(file: File): PagePixels {
        val image = ImageIO.read(file)
        val argb = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
        return PagePixels(argb, image.width, image.height)
    }

    /** How much two boxes are the same area, from 0 to 1. */
    private fun PageBox.overlap(other: PageBox): Float {
        fun area(left: Float, top: Float, right: Float, bottom: Float) = max(0f, right - left) * max(0f, bottom - top)
        val shared = area(
            max(left, other.left),
            max(top, other.top),
            min(right, other.right),
            min(bottom, other.bottom),
        )
        val both = area(left, top, right, bottom) + area(other.left, other.top, other.right, other.bottom)
        return shared / (both - shared)
    }

    /** The prototype's list is from another computer. That can matter for a box the model is hardly sure of. */
    private fun assertSame(name: String, expected: List<List<PageBox>>, found: List<List<PageBox>>) {
        val same = expected.zip(found).sumOf { (before, now) ->
            before.count { box -> now.any { it.overlap(box) >= 0.9f } }
        }
        val all = max(expected.sumOf { it.size }, found.sumOf { it.size })
        assertTrue("$same of $all $name are the same", all > 0 && same >= all * 0.99)
    }

    @Test fun `finds the same panels and balloons as the prototype`() {
        val models = System.getProperty("models").orEmpty()
        val folder = System.getProperty("pages").orEmpty()
        assumeTrue("Needs -Pmodels and -Ppages", models.isNotEmpty() && folder.isNotEmpty())
        val files = ModelFiles(File(models, "rf-detr-nano.onnx"), File(models, "detector-v4-s_int8.onnx"))
        val pages = readExpected(File(folder))
        val detector = OnnxPanelDetector(files, CoroutineScope(Dispatchers.Default))
        val found = runBlocking {
            pages.map { page -> detector.detect(decode(page.image)).let { it as? Detection.Found ?: error("$it") } }
                .also { detector.close() }
        }
        assertSame("panels", pages.map { it.panels }, found.map { page -> page.panels.filter { it.score >= SEEN } })
        assertSame("balloons", pages.map { it.balloons }, found.map { it.balloons })
    }
}
