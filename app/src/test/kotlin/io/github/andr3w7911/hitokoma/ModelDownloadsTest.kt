package io.github.andr3w7911.hitokoma

import android.app.Application
import android.app.DownloadManager
import android.app.DownloadManager.STATUS_FAILED
import android.app.DownloadManager.STATUS_RUNNING
import android.app.DownloadManager.STATUS_SUCCESSFUL
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class ModelDownloadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(DownloadManager::class.java)
    private val panelModel = ByteArray(200_000) { (it * 31 / 7).toByte() }
    private val balloonModel = "balloons".toByteArray()
    private lateinit var panels: ModelSource
    private lateinit var balloons: ModelSource
    private var scope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun setUp() {
        panels = source("https://example.com/panels.onnx.zip", panelModel)
        balloons = source("https://example.com/balloons.onnx", balloonModel)
    }

    @After
    fun tearDown() {
        scope.cancel()
        stopKoin()
    }

    private fun source(url: String, model: ByteArray): ModelSource {
        val hash = MessageDigest.getInstance("SHA-256").digest(model).toHexString()
        return ModelSource(url, hash, File(folder.root, "models/${url.substringAfterLast('/').removeSuffix(".zip")}"))
    }

    private fun zip(content: ByteArray) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry("model.onnx"))
            it.write(content)
        }
    }.toByteArray()

    /** Like closing the app and opening it again. */
    private fun startApp() {
        scope.cancel()
        scope = CoroutineScope(Dispatchers.Unconfined)
        ModelDownloads(app, listOf(panels, balloons), scope).start()
    }

    /** The addresses that Android is downloading or has downloaded, with their numbers. */
    private fun downloads() = buildMap {
        manager.query(DownloadManager.Query()).use {
            while (it.moveToNext()) {
                val url = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_URI))
                put(url, it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)))
            }
        }
    }

    private fun request(source: ModelSource) = shadowOf(shadowOf(manager).getRequest(downloads().getValue(source.url)))

    /** Null if it failed. */
    private fun finish(source: ModelSource, content: ByteArray?, tellApp: Boolean = true) {
        val request = request(source)
        content?.let { File(request.destination.path!!).writeBytes(it) }
        request.status = if (content != null) STATUS_SUCCESSFUL else STATUS_FAILED
        if (tellApp) {
            app.sendBroadcast(Intent(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun savedFiles() = File(folder.root, "models").list().orEmpty().toSet()

    @Test fun `downloads both models, but not over mobile data`() {
        startApp()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
        assertFalse(request(panels).allowedOverMetered)
        assertFalse(request(balloons).allowedOverMetered)
    }

    @Test fun `saves what was downloaded, and unpacks a zip file`() {
        startApp()
        finish(panels, zip(panelModel))
        assertArrayEquals(panelModel, panels.file.readBytes())
        assertEquals(setOf(balloons.url), downloads().keys)
        finish(balloons, balloonModel)
        assertArrayEquals(balloonModel, balloons.file.readBytes())
        assertEquals(emptySet<String>(), downloads().keys)
        assertEquals(setOf("panels.onnx", "balloons.onnx"), savedFiles())
    }

    @Test fun `saves what finished while the app was closed`() {
        startApp()
        scope.cancel()
        finish(balloons, balloonModel, tellApp = false)
        assertFalse(balloons.file.exists())
        startApp()
        assertArrayEquals(balloonModel, balloons.file.readBytes())
    }

    @Test fun `opening the app again doesn't start a second download`() {
        startApp()
        val before = downloads()
        request(panels).status = STATUS_RUNNING
        startApp()
        assertEquals(before, downloads())
        assertEquals(2, shadowOf(manager).requestCount)
    }

    @Test fun `a saved model isn't downloaded again`() {
        for (source in listOf(panels, balloons)) {
            source.file.parentFile!!.mkdirs()
            source.file.writeText("saved")
        }
        startApp()
        assertEquals(emptySet<String>(), downloads().keys)
    }

    @Test fun `a download left behind by a model that's already saved is removed`() {
        startApp()
        scope.cancel()
        finish(balloons, balloonModel, tellApp = false)
        balloons.file.parentFile!!.mkdirs()
        balloons.file.writeBytes(balloonModel)
        startApp()
        assertEquals(setOf(panels.url), downloads().keys)
    }

    private fun assertFetchedAgain(source: ModelSource, damaged: ByteArray?) {
        startApp()
        val first = downloads().getValue(source.url)
        finish(source, damaged)
        assertFalse(source.file.exists())
        assertTrue(downloads().getValue(source.url) != first)
    }

    @Test fun `a file with the wrong hash is refused and fetched again`() {
        assertFetchedAgain(balloons, "ballooms".toByteArray())
        finish(balloons, balloonModel)
        assertArrayEquals(balloonModel, balloons.file.readBytes())
        assertEquals(setOf("balloons.onnx"), savedFiles())
    }

    @Test fun `a zip file with the wrong model in it is fetched again`() = assertFetchedAgain(panels, zip(balloonModel))

    @Test fun `half a zip file is fetched again`() =
        assertFetchedAgain(panels, zip(panelModel).let { it.copyOf(it.size / 2) })

    @Test fun `a damaged zip file is fetched again`() =
        assertFetchedAgain(panels, zip(panelModel).also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })

    @Test fun `a web page instead of a zip file is fetched again`() =
        assertFetchedAgain(panels, "<html>Not here</html>".toByteArray())

    @Test fun `a failed download is started again`() = assertFetchedAgain(balloons, null)

    @Test fun `after a second failure it waits a day`() {
        assertFetchedAgain(balloons, "wrong".toByteArray())
        finish(balloons, "wrong again".toByteArray())
        assertEquals(setOf(panels.url), downloads().keys)
        startApp()
        assertEquals(setOf(panels.url), downloads().keys)

        val failure = File("${balloons.file}.failed")
        failure.setLastModified(failure.lastModified() - 25 * 60 * 60 * 1000)
        startApp()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
    }

    @Test fun `keeps the download if it can't be saved`() {
        startApp()
        folder.newFile("models") // So there can't be a folder with that name.
        finish(balloons, balloonModel)
        assertTrue(balloons.url in downloads())
        folder.root.resolve("models").delete()
        startApp()
        assertArrayEquals(balloonModel, balloons.file.readBytes())
    }
}
