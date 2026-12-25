package io.github.andr3w7911.hitokoma

import android.app.Application
import android.database.SQLException
import androidx.test.core.app.ApplicationProvider
import io.github.andr3w7911.hitokoma.data.local.DetectionDao
import io.github.andr3w7911.hitokoma.data.local.HitokomaDatabase
import io.github.andr3w7911.hitokoma.data.local.SavedDetection
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.PageBox
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class PageDetectionsTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Finds one panel, as wide as the page has pixels. */
    private class Detector : PanelDetector {
        var pages = 0
        var ready = CompletableDeferred(Unit)
        var problem: Detection? = null

        override suspend fun detect(page: PagePixels): Detection {
            pages++
            ready.await()
            return problem ?: Detection.Found(listOf(panel(page.width)), listOf(PageBox(0.1f, 0.2f, 0.3f, 0.4f, 0.5f)))
        }
    }

    private val database = HitokomaDatabase.open(ApplicationProvider.getApplicationContext<Application>())
    private val detector = Detector()
    private var decoded = 0

    @After
    fun tearDown() {
        database.close()
        stopKoin()
    }

    private fun image(name: String, content: String): File = File(folder.root, name).apply { writeText(content) }

    private fun detections(model: String = "model", saved: DetectionDao = database.detections()) =
        PageDetections(detector, saved, model)

    private suspend fun PageDetections.detect(image: File, width: Int = 1) = detect(image) {
        decoded++
        PagePixels(IntArray(width), width, 1)
    }

    @Test
    fun `runs no model for a page it has seen, also after the app was closed or the book was moved`() = runTest {
        val first = detections().detect(image("before", "page"), width = 3)
        assertEquals(listOf(panel(3)), (first as Detection.Found).panels)
        assertEquals(first, detections().detect(image("after", "page")))
        assertEquals(1, detector.pages)
        assertEquals("The page doesn't have to be decoded again", 1, decoded)
    }

    @Test
    fun `looks again at a page that changed`() = runTest {
        detections().detect(image("page", "before"), width = 1)
        val after = detections().detect(image("page", "after"), width = 2) as Detection.Found
        assertEquals(listOf(panel(2)), after.panels)
    }

    @Test
    fun `looks again with a new model`() = runTest {
        detections("old").detect(image("page", "page"), width = 1)
        val new = detections("new").detect(image("page", "page"), width = 2) as Detection.Found
        assertEquals(listOf(panel(2)), new.panels)
    }

    @Test
    fun `runs once when a page is asked for twice at the same time`() = runBlocking {
        val detections = detections()
        val image = image("page", "page")
        detector.ready = CompletableDeferred()
        val both = List(2) { async { detections.detect(image) } }
        delay(200) // Long enough for the second one to look for a saved result as well.
        detector.ready.complete(Unit)
        assertEquals(both[0].await(), both[1].await())
        assertEquals(1, detector.pages)
    }

    @Test
    fun `doesn't wait for another page if this one was seen before`() = runBlocking {
        val detections = detections()
        val seen = image("seen", "seen")
        detections.detect(seen)
        detector.ready = CompletableDeferred()
        val slow = async { detections.detect(image("new", "new")) }
        withTimeout(10_000) {
            while (detector.pages < 2) delay(10)
            detections.detect(seen)
        }
        detector.ready.complete(Unit)
        assertTrue(slow.await() is Detection.Found)
    }

    @Test
    fun `says so when the image can't be read`() = runTest {
        assertTrue(detections().detect(File(folder.root, "gone")) is Detection.Failed)
        val broken = detections().detect(image("page", "page")) { throw IOException() }
        assertTrue(broken is Detection.Failed)
    }

    @Test
    fun `tries again when there was no result`() = runTest {
        for (problem in listOf(Detection.ModelsMissing, Detection.Failed(IllegalStateException()))) {
            detector.problem = problem
            assertEquals(problem, detections().detect(image("page", "page")))
        }
        detector.problem = null
        assertEquals(listOf(panel(1)), (detections().detect(image("page", "page")) as Detection.Found).panels)
    }

    @Test
    fun `works without the database`() = runTest {
        val broken = object : DetectionDao {
            override suspend fun find(page: String, model: String) = throw SQLException()
            override suspend fun save(detection: SavedDetection) = throw SQLException()
            override suspend fun clear() = throw SQLException()
        }
        val found = detections(saved = broken).detect(image("page", "page")) as Detection.Found
        assertEquals(listOf(panel(1)), found.panels)
    }
}

private fun panel(width: Int) = PageBox(0f, 0f, width.toFloat(), 1f, 0.9f)
