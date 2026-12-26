package io.github.andr3w7911.hitokoma

import android.app.Application
import android.database.SQLException
import android.graphics.ImageDecoder
import androidx.test.core.app.ApplicationProvider
import io.github.andr3w7911.hitokoma.data.local.DetectionDao
import io.github.andr3w7911.hitokoma.data.local.HitokomaDatabase
import io.github.andr3w7911.hitokoma.data.local.SavedDetection
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.PageBox
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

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
            withContext(NonCancellable) { ready.await() } // A model can't be stopped either.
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

    private fun detections(version: String = "version", saved: DetectionDao = database.detections()) =
        PageDetections(detector, saved, version)

    private suspend fun PageDetections.detect(image: File, decode: suspend (ByteArray) -> PagePixels) =
        detect(read = { image.readBytes() }, decode)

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
        for (problem in listOf(IOException(), IllegalArgumentException(), OutOfMemoryError())) {
            assertEquals(Detection.Failed(problem), detections().detect(image("page", "$problem")) { throw problem })
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Needed to decode images.
    fun `doesn't decode a damaged image again, also after the app was closed`() = runTest {
        val image = image("page", "page")
        detections().detect(image) { content ->
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(content)))
            error("This isn't an image")
        }
        assertEquals(Detection.Found(emptyList(), emptyList()), detections().detect(image))
        assertEquals(0, decoded)
    }

    @Test
    fun `saves a page under its own hash, although the file changed while it waited`() = runBlocking {
        val asked = mutableSetOf<String>()
        val saved = object : DetectionDao by database.detections() {
            override suspend fun find(page: String, model: String) = null.also { asked += page }
        }
        val detections = detections(saved = saved)
        val image = image("page", "before")
        detector.ready = CompletableDeferred()
        val other = async { detections.detect(image("other", "other")) }
        withTimeout(10_000) { while (detector.pages < 1) delay(10) }
        val waiting = async { detections.detect(image) { PagePixels(IntArray(it.size), it.size, 1) } }
        withTimeout(10_000) { while (asked.size < 2) delay(10) } // By then, it has read the file.
        image.writeText("after")
        detector.ready.complete(Unit)
        other.await()
        val after = waiting.await()
        assertEquals(listOf(panel("after".length)), (after as Detection.Found).panels)
        assertEquals(after, detections().detect(image))
        assertEquals("Only the other page and this one", 2, detector.pages)
        detections().detect(image("page", "before"))
        assertEquals(3, detector.pages)
    }

    @Test
    fun `also saves a page that nobody waits for any more`() = runBlocking {
        val detections = detections()
        val image = image("page", "page")
        detector.ready = CompletableDeferred()
        val running = launch { detections.detect(image) }
        withTimeout(10_000) { while (detector.pages < 1) delay(10) }
        running.cancel()
        detector.ready.complete(Unit)
        running.join()
        assertTrue(detections.detect(image) is Detection.Found)
        assertEquals("It didn't have to be looked at again", 1, detector.pages)
    }

    @Test
    fun `saves nothing if everything was cleared before it got to the page`() = runBlocking {
        val asked = CompletableDeferred<Unit>()
        val cleared = CompletableDeferred<Unit>()
        val saved = object : DetectionDao by database.detections() {
            override suspend fun find(page: String, model: String): SavedDetection? {
                asked.complete(Unit)
                cleared.await()
                return null
            }
        }
        val detections = detections(saved = saved)
        val image = image("page", "page")
        val running = async { detections.detect(image) }
        asked.await()
        detections.clear()
        cleared.complete(Unit)
        assertTrue(running.await() is Detection.Found)
        detections().detect(image)
        assertEquals("The page had to be looked at again", 2, detector.pages)
    }

    @Test
    fun `saves nothing after everything was cleared`() = runBlocking {
        val detections = detections()
        val image = image("page", "page")
        detector.ready = CompletableDeferred()
        val running = async { detections.detect(image) }
        withTimeout(10_000) { while (detector.pages < 1) delay(10) }
        withTimeout(10_000) { detections.clear() } // Doesn't wait for the page.
        detector.ready.complete(Unit)
        running.await()
        detections.detect(image)
        assertEquals("The page had to be looked at again", 2, detector.pages)
    }

    @Test
    fun `also clears a page that's just being saved`() = runBlocking {
        val saving = CompletableDeferred<Unit>()
        val ready = CompletableDeferred<Unit>()
        val saved = object : DetectionDao by database.detections() {
            override suspend fun save(detection: SavedDetection) {
                saving.complete(Unit)
                ready.await()
                database.detections().save(detection)
            }
        }
        val detections = detections(saved = saved)
        val image = image("page", "page")
        val running = async { detections.detect(image) }
        saving.await()
        val clearing = async { detections.clear() }
        delay(200) // Long enough to clear it too early.
        ready.complete(Unit)
        running.await()
        clearing.await()
        detections.detect(image)
        assertEquals("The page had to be looked at again", 2, detector.pages)
    }

    @Test
    fun `tries again when it wasn't the page's fault`() = runTest {
        for (problem in listOf(Detection.ModelsMissing, Detection.ModelsFailed(IllegalStateException()))) {
            detector.problem = problem
            assertEquals(problem, detections().detect(image("page", "page")))
        }
        detector.problem = null
        detections().detect(image("page", "page")) { throw OutOfMemoryError() }
        detections().detect(image("page", "page")) { throw IOException() } // Too little memory can also look like this.
        assertEquals(listOf(panel(1)), (detections().detect(image("page", "page")) as Detection.Found).panels)
    }

    @Test
    fun `works without the database`() = runTest {
        for (problem in listOf(SQLException(), IllegalStateException(), OutOfMemoryError())) {
            val broken = object : DetectionDao {
                override suspend fun find(page: String, model: String) = throw problem
                override suspend fun save(detection: SavedDetection) = throw problem
                override suspend fun clear() = throw problem
            }
            val detections = detections(saved = broken)
            assertEquals(listOf(panel(1)), (detections.detect(image("page", "page")) as Detection.Found).panels)
            detections.clear()
        }
    }

    @Test
    fun `has another version when either model changes`() {
        fun version(panels: String, balloons: String) =
            detectionVersion(listOf(panels, balloons).map { ModelSource(0, "", sha256 = it, bytes = 1, File("model")) })
        assertEquals(version("a", "b"), version("a", "b"))
        assertEquals(3, setOf(version("a", "b"), version("c", "b"), version("a", "c")).size)
    }
}

private fun panel(width: Int) = PageBox(0f, 0f, width.toFloat(), 1f, 0.9f)
