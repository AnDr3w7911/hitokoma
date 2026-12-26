package io.github.andr3w7911.hitokoma.data.local

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Needs Robolectric for the same reason as [ServerStoreTest]. */
@RunWith(RobolectricTestRunner::class)
class ReadingSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "reading.preferences_pb") }

    /** Opens the settings as a fresh app start would. */
    private fun appStart(block: suspend CoroutineScope.(ReadingSettings) -> Unit) = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + Job())
        withTimeout(10_000) { scope.block(ReadingSettings.open(scope) { file }) }
        scope.coroutineContext.job.cancelAndJoin()
    }

    private suspend fun ReadingSettings.waitUntilGuided(on: Boolean) = isGuided.first { it == on }

    @Test fun `guided view is off at first, and remembered once it's turned on`() {
        appStart {
            assertFalse(it.isGuided.value)
            it.setGuided(true)
            it.waitUntilGuided(true)
        }
        appStart {
            it.waitUntilGuided(true)
            it.setGuided(false)
            it.waitUntilGuided(false)
        }
    }

    @Test fun `starts over if the file is damaged`() {
        file.writeText("not settings")
        appStart {
            it.setGuided(true)
            it.waitUntilGuided(true)
        }
    }

    @Test fun `can still be turned on and off if it can't be read or saved`() {
        file.mkdirs()
        File(file, "in the way").createNewFile()
        appStart {
            val before = coroutineContext.job.children.toSet()
            it.setGuided(true)
            it.waitUntilGuided(true)
            it.setGuided(false)
            it.waitUntilGuided(false)
            (coroutineContext.job.children.toSet() - before).toList().joinAll()
            assertTrue("The app crashed", coroutineContext.job.isActive)
        }
    }
}
