package io.github.andr3w7911.hitokoma.data.local

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SavedDetectionTest {
    private val app = RuntimeEnvironment.getApplication()
    private var database = HitokomaDatabase.open(app)
    private val detections get() = database.detections()

    private val panels = listOf(SavedBox(-0.01f, 0f, 0.48f, 0.3f, 0.95f), SavedBox(0.52f, 1 / 3f, 1f, 1.002f, 0.5f))
    private val balloons = listOf(SavedBox(0.1f, 0.1f, 0.2f, 0.15f, 0.8f))

    @After
    fun tearDown() = database.close()

    @Test
    fun `finds what was saved, also after the app was closed`() = runTest {
        val detection = SavedDetection("page", "model", panels, balloons)
        detections.save(detection)
        database.close()
        database = HitokomaDatabase.open(app)
        assertEquals(detection, detections.find("page", "model"))
        assertEquals(null, detections.find("another page", "model"))
    }

    @Test
    fun `keeps a page without anything on it`() = runTest {
        val detection = SavedDetection("page", "model", emptyList(), emptyList())
        detections.save(detection)
        assertEquals(detection, detections.find("page", "model"))
    }

    @Test
    fun `a new model replaces what the old one found`() = runTest {
        detections.save(SavedDetection("page", "old", panels, balloons))
        assertEquals(null, detections.find("page", "new"))
        val detection = SavedDetection("page", "new", panels.take(1), emptyList())
        detections.save(detection)
        assertEquals(detection, detections.find("page", "new"))
        assertEquals(null, detections.find("page", "old"))
    }

    @Test
    fun `forgets everything`() = runTest {
        detections.save(SavedDetection("page", "model", panels, balloons))
        detections.clear()
        assertEquals(null, detections.find("page", "model"))
    }
}
