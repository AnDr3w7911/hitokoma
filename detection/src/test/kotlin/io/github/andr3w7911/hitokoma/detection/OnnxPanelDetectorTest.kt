package io.github.andr3w7911.hitokoma.detection

import ai.onnxruntime.OrtException
import io.github.andr3w7911.hitokoma.detection.OnnxPanelDetector.Companion.IDLE_LIMIT
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class OnnxPanelDetectorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val files by lazy { ModelFiles(File(folder.root, "panels.onnx"), File(folder.root, "balloons.onnx")) }
    private val page = PagePixels(IntArray(4), width = 2, height = 2)
    private val panel = PageBox(0f, 0f, 1f, 1f, score = 0.9f)
    private val balloon = PageBox(0.1f, 0.1f, 0.2f, 0.2f, score = 0.8f)
    private val found = Detection.Found(listOf(panel), listOf(balloon))

    /** Every model that was opened, in that order. */
    private val opened = mutableListOf<FakeModel>()
    private val open get() = opened.filterNot { it.isClosed }

    /** Stands in for a model, and fails if it's used in a way that would crash the real one. */
    private class FakeModel(private val box: PageBox, private val onDetect: () -> Unit) : Model {
        @Volatile
        var isClosed = false
            private set

        @Volatile
        private var isInUse = false

        override fun detect(page: PagePixels): List<PageBox> {
            check(!isClosed && !isInUse)
            isInUse = true
            try {
                onDetect()
            } finally {
                isInUse = false
            }
            return listOf(box)
        }

        override fun close() {
            check(!isClosed && !isInUse)
            isClosed = true
        }
    }

    @Before fun saveModels() {
        files.panels.writeText("panels")
        files.balloons.writeText("balloons")
    }

    private fun fakeModel(box: PageBox, onDetect: () -> Unit) = FakeModel(box, onDetect).also { opened += it }

    private fun TestScope.detector(
        onDetect: () -> Unit = {},
        openBalloons: (File) -> Model = { fakeModel(balloon, onDetect) },
    ) = OnnxPanelDetector(
        files = files,
        scope = backgroundScope,
        dispatcher = StandardTestDispatcher(testScheduler),
        openPanels = { fakeModel(panel, onDetect) },
        openBalloons = openBalloons,
    )

    @Test fun `loads the models for the first page, and keeps them for the next`() = runTest {
        val detector = detector()
        runCurrent()
        assertEquals(0, opened.size)
        repeat(3) { assertEquals(found, detector.detect(page)) }
        assertEquals(2, opened.size)
        assertEquals(2, open.size)
    }

    @Test fun `closes the models when idle, and loads them again for the next page`() = runTest {
        val detector = detector()
        detector.detect(page)
        advanceTimeBy(IDLE_LIMIT + 1.seconds)
        assertEquals(0, open.size)
        assertEquals(found, detector.detect(page))
        assertEquals(4, opened.size)
        assertEquals(2, open.size)
    }

    @Test fun `each page starts the wait again`() = runTest {
        val detector = detector()
        repeat(3) {
            detector.detect(page)
            advanceTimeBy(IDLE_LIMIT - 1.seconds)
        }
        assertEquals(2, open.size)
        advanceTimeBy(2.seconds)
        assertEquals(0, open.size)
        assertEquals(2, opened.size)
    }

    @Test fun `closing twice, or before the first page, does nothing`() = runTest {
        val detector = detector()
        detector.close()
        detector.detect(page)
        repeat(2) { detector.close() }
        assertEquals(2, opened.size)
        assertEquals(0, open.size)
    }

    /** Runs [block] while a page is being looked at in another thread. Calling `finish` lets that end. */
    private fun duringDetection(
        block: suspend CoroutineScope.(OnnxPanelDetector, finish: () -> Unit) -> Unit,
    ) = runBlocking {
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val wait = {
            started.countDown()
            finish.await()
        }
        val idle = CoroutineScope(Dispatchers.Default)
        val detector = OnnxPanelDetector(
            files = files,
            scope = idle,
            dispatcher = Dispatchers.IO,
            openPanels = { fakeModel(panel, wait) },
            openBalloons = { fakeModel(balloon, wait) },
        )
        val first = async(Dispatchers.IO) { detector.detect(page) }
        started.await()
        try {
            block(detector, finish::countDown)
            assertEquals(found, first.await())
        } finally {
            finish.countDown()
            idle.cancel()
        }
    }

    @Test fun `closing waits for the page that's being looked at`() = duringDetection { detector, finish ->
        val closing = launch(start = CoroutineStart.UNDISPATCHED) { detector.close() }
        assertFalse(closing.isCompleted)
        assertEquals(2, open.size)
        finish()
        closing.join()
        assertEquals(0, open.size)
    }

    @Test fun `a second page waits for the first`() = duringDetection { detector, finish ->
        val second = async(start = CoroutineStart.UNDISPATCHED) { detector.detect(page) }
        assertFalse(second.isCompleted)
        finish()
        assertEquals(found, second.await())
        assertEquals(2, opened.size)
    }

    @Test fun `giving up on a page skips the second model, and doesn't leave them open`() = runTest {
        lateinit var detecting: Job
        var used = 0
        val detector = detector(
            onDetect = {
                used++
                detecting.cancel()
            },
        )
        detecting = launch { detector.detect(page) }
        detecting.join()
        assertTrue(detecting.isCancelled)
        assertEquals(1, used)
        assertEquals(2, open.size)
        advanceTimeBy(IDLE_LIMIT + 1.seconds)
        assertEquals(0, open.size)
    }

    @Test fun `loads no models if the caller gave up before that`() = runTest {
        val detector = detector()
        launch {
            cancel()
            detector.detect(page)
        }.join()
        assertEquals(0, opened.size)
    }

    @Test fun `still returns the result if the caller gave up during the second model`() = runTest {
        lateinit var detecting: Job
        var used = 0
        var result: Detection? = null
        val detector = detector(onDetect = { if (++used == 2) detecting.cancel() })
        detecting = launch { result = detector.detect(page) }
        detecting.join()
        assertTrue(detecting.isCancelled)
        assertEquals(found, result)
    }

    @Test fun `says so if a model isn't there, and looks again for the next page`() = runTest {
        val detector = detector()
        for (file in listOf(files.panels, files.balloons)) {
            file.delete()
            assertEquals(Detection.ModelsMissing, detector.detect(page))
            assertEquals(0, opened.size)
            file.writeText("downloaded")
        }
        assertEquals(found, detector.detect(page))
    }

    @Test fun `closes the first model if the second can't be loaded`() = runTest {
        val problem = UnsatisfiedLinkError("no native code")
        assertEquals(Detection.ModelsFailed(problem), detector(openBalloons = { throw problem }).detect(page))
        assertEquals(1, opened.size)
        assertEquals(0, open.size)
    }

    @Test fun `tries to load the models again for the next page`() = runTest {
        var failure: Throwable? = OutOfMemoryError()
        val detector = detector(openBalloons = { failure?.let { throw it } ?: fakeModel(balloon) {} })
        assertEquals(Detection.ModelsFailed(failure!!), detector.detect(page))
        failure = null
        assertEquals(found, detector.detect(page))
    }

    @Test fun `can go on after a page that failed`() = runTest {
        var failure: Throwable? = OutOfMemoryError()
        val detector = detector(onDetect = { failure?.let { throw it } })
        assertEquals(Detection.ModelsFailed(failure!!), detector.detect(page))
        failure = null
        assertEquals(found, detector.detect(page))
        assertEquals(2, opened.size)
    }

    @Test fun `ONNX Runtime refuses a file that isn't a model`() = runTest {
        val failed = OnnxPanelDetector(files, backgroundScope).detect(page) as Detection.ModelsFailed
        assertTrue("${failed.cause}", failed.cause is OrtException)
    }
}
