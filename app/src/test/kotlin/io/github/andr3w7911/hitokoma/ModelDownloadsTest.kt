package io.github.andr3w7911.hitokoma

import android.app.Application
import android.app.DownloadManager
import android.app.DownloadManager.STATUS_FAILED
import android.app.DownloadManager.STATUS_RUNNING
import android.app.DownloadManager.STATUS_SUCCESSFUL
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDownloadManager
import org.robolectric.util.ReflectionHelpers
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [FreeSpace::class])
class ModelDownloadsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val manager = app.getSystemService(DownloadManager::class.java)
    private val panelModel = ByteArray(200_000) { (it * 31 / 7).toByte() }
    private val balloonModel = "balloons".toByteArray()
    private val panels by lazy { source("https://example.com/panels.onnx.zip", panelModel) }
    private val balloons by lazy { source("https://example.com/balloons.onnx", balloonModel) }
    private val crashes = mutableListOf<Throwable>()
    private var scope = newScope()
    private lateinit var models: ModelDownloads

    @After
    fun tearDown() {
        scope.cancel()
        stopKoin()
        FreeSpace.bytes = FreeSpace.PLENTY
        assertEquals(emptyList<Throwable>(), crashes)
    }

    private fun newScope() = CoroutineScope(Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> crashes += e })

    private fun source(url: String, model: ByteArray, bytes: Long = model.size.toLong()): ModelSource {
        val hash = MessageDigest.getInstance("SHA-256").digest(model).toHexString()
        val file = File(folder.root, "models/${url.substringAfterLast('/').removeSuffix(".zip")}")
        return ModelSource(R.string.download_panels, url, hash, bytes, file)
    }

    private fun zip(content: ByteArray) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use {
            it.putNextEntry(ZipEntry("model.onnx"))
            it.write(content)
        }
    }.toByteArray()

    /** Like Android closing the app, and the user opening it again. */
    private fun startApp(sources: List<ModelSource> = listOf(panels, balloons), context: Context = app) {
        scope.cancel()
        scope = newScope()
        models = ModelDownloads(context, sources, scope)
        GlobalContext.get().declare(models) // For the DownloadReceiver.
        models.onAppOpened()
    }

    /** The addresses of what Android is downloading or has downloaded, with its number. */
    private fun downloads() = buildMap {
        manager.query(DownloadManager.Query()).use {
            while (it.moveToNext()) {
                val url = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_URI))
                put(url, it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)))
            }
        }
    }

    private fun request(source: ModelSource) = shadowOf(manager).getRequest(downloads().getValue(source.url))

    /** Android sends this when a download is done, and also when it failed or was cancelled. */
    private fun tellApp() {
        app.sendBroadcast(Intent(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun arrive(source: ModelSource, content: ByteArray) {
        val request = shadowOf(request(source))
        File(request.destination.path!!).writeBytes(content)
        request.status = STATUS_SUCCESSFUL
    }

    private fun wait(time: Duration) = listOf(panels, balloons).flatMap { listOf(it.note, it.pause) }.forEach {
        if (it.exists()) it.setLastModified(it.lastModified() - time.inWholeMilliseconds)
    }

    private fun savedFiles() = File(folder.root, "models").list().orEmpty().toSet()

    @Test fun `downloads both models, but not over mobile data`() {
        startApp()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
        assertFalse(shadowOf(request(panels)).allowedOverMetered)
        assertFalse(shadowOf(request(balloons)).allowedOverMetered)
    }

    @Test fun `saves what was downloaded, and unpacks a zip file`() {
        startApp()
        arrive(panels, zip(panelModel))
        tellApp()
        assertArrayEquals(panelModel, panels.file.readBytes())
        assertEquals(setOf(balloons.url), downloads().keys)
        arrive(balloons, balloonModel)
        tellApp()
        assertArrayEquals(balloonModel, balloons.file.readBytes())
        assertEquals(emptySet<String>(), downloads().keys)
        assertEquals(setOf("panels.onnx", "balloons.onnx"), savedFiles())
    }

    @Test fun `saves what arrived while the app was closed`() {
        startApp()
        arrive(balloons, balloonModel)
        assertFalse(balloons.file.exists())
        startApp()
        assertArrayEquals(balloonModel, balloons.file.readBytes())
    }

    @Test fun `opening the app again doesn't start a second download`() {
        startApp()
        val before = downloads()
        shadowOf(request(panels)).status = STATUS_RUNNING
        models.onAppOpened()
        startApp()
        wait(48.hours) // Without Wi-Fi, for example.
        startApp()
        assertEquals(before, downloads())
        assertEquals(2, shadowOf(manager).requestCount)
    }

    @Test fun `recognizes its download after Android followed it to another address`() {
        startApp()
        arrive(balloons, balloonModel)
        ReflectionHelpers.setField(request(balloons), "mUri", Uri.parse("https://example.org/moved.onnx"))
        tellApp()
        assertArrayEquals(balloonModel, balloons.file.readBytes())
        startApp()
        assertEquals(setOf(panels.url), downloads().keys)
    }

    @Test fun `a saved model isn't downloaded again`() {
        for (source in listOf(panels, balloons)) {
            source.file.parentFile!!.mkdirs()
            source.file.writeText("saved")
        }
        startApp()
        assertEquals(emptySet<String>(), downloads().keys)
    }

    @Test fun `removes the download of a model that's already saved`() {
        startApp()
        arrive(balloons, balloonModel)
        balloons.file.writeBytes(balloonModel)
        startApp()
        assertEquals(setOf(panels.url), downloads().keys)
        assertFalse(balloons.note.exists())
    }

    private fun assertRefused(source: ModelSource, damaged: ByteArray, good: ByteArray) {
        startApp()
        arrive(source, damaged)
        tellApp()
        val other = if (source == panels) balloons else panels
        assertEquals(setOf(source.pause.name, other.note.name), savedFiles())
        models.onAppOpened()
        wait(6.days)
        startApp()
        assertFalse(source.url in downloads())

        wait(2.days)
        models.onAppOpened()
        arrive(source, good)
        tellApp()
        assertEquals(setOf(source.file.name, other.note.name), savedFiles())
    }

    @Test fun `refuses a file with the wrong hash, and downloads it again a week later`() =
        assertRefused(balloons, "ballooms".toByteArray(), balloonModel)

    @Test fun `refuses a zip file with the wrong model in it`() =
        assertRefused(panels, zip(balloonModel), zip(panelModel))

    @Test fun `refuses half a zip file`() =
        assertRefused(panels, zip(panelModel).let { it.copyOf(it.size / 2) }, zip(panelModel))

    @Test fun `refuses a damaged zip file`() =
        assertRefused(panels, zip(panelModel).also { it[it.size / 2]++ }, zip(panelModel))

    @Test fun `refuses a web page instead of a zip file`() =
        assertRefused(panels, "<html>Not here</html>".toByteArray(), zip(panelModel))

    @Test fun `unpacks no more than the size of the model`() {
        val start = source(panels.url, panelModel.copyOf(1001), bytes = 1000)
        startApp(listOf(start))
        arrive(start, zip(panelModel))
        tellApp()
        assertEquals(1001, start.file.length())
    }

    @Test fun `an error while reading isn't taken for the end of the file`() {
        val brokenAfterAWhile = object : InputStream() {
            private var left = 10_000
            override fun read() = if (left-- > 0) 1 else throw IOException()
            override fun read(b: ByteArray, off: Int, len: Int) =
                minOf(len, left).also { if (it == 0) throw IOException() else left -= it }
        }
        assertThrows(IOException::class.java) { brokenAfterAWhile.copyTo(ByteArrayOutputStream(), limit = 20_000) }
    }

    @Test fun `starts over after the app's data was cleared`() {
        startApp()
        val before = downloads()
        panels.file.parentFile!!.deleteRecursively()
        startApp()
        assertEquals(2, manager.query(DownloadManager.Query()).use { it.count })
        assertEquals(emptySet<Long>(), before.values.intersect(downloads().values.toSet()))
    }

    @Test fun `a wrong clock doesn't stop the downloads for good`() {
        panels.file.parentFile!!.mkdirs()
        panels.pause.createNewFile()
        panels.pause.setLastModified(System.currentTimeMillis() + 365.days.inWholeMilliseconds)
        startApp()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
    }

    @Test fun `starts a failed download again after an hour, but only when the app is opened`() {
        startApp()
        shadowOf(request(balloons)).status = STATUS_FAILED
        tellApp()
        wait(50.minutes)
        models.onAppOpened()
        assertEquals(setOf(panels.url), downloads().keys)
        wait(20.minutes)
        tellApp()
        assertEquals(setOf(panels.url), downloads().keys)
        models.onAppOpened()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
    }

    private fun assertWaitsADay(cancel: () -> Unit) {
        startApp()
        wait(48.hours) // The day starts with the cancelling, not with the download.
        cancel()
        startApp()
        wait(23.hours)
        models.onAppOpened()
        assertEquals(setOf(balloons.url), downloads().keys)
        wait(2.hours)
        models.onAppOpened()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
    }

    @Test fun `waits a day after the user cancelled a download`() = assertWaitsADay {
        manager.remove(downloads().getValue(panels.url))
        tellApp()
    }

    @Test fun `waits a day after the user cancelled a download without the app noticing`() = assertWaitsADay {
        manager.remove(downloads().getValue(panels.url))
    }

    @Test fun `downloads nothing that wouldn't fit`() {
        FreeSpace.bytes = panels.bytes * 2 - 1
        startApp()
        assertEquals(setOf(balloons.url), downloads().keys)
        FreeSpace.bytes++
        models.onAppOpened()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
    }

    @Test fun `keeps the download when there's no space left to unpack it`() {
        startApp()
        arrive(panels, zip(panelModel))
        arrive(balloons, balloonModel)
        FreeSpace.bytes = panels.bytes - 1
        tellApp()
        assertEquals(setOf(panels.note.name, balloons.file.name), savedFiles())
        FreeSpace.bytes++
        models.onAppOpened()
        assertEquals(setOf(panels.file.name, balloons.file.name), savedFiles())
    }

    @Test fun `one model that can't be saved doesn't hold up the other`() {
        startApp()
        arrive(panels, zip(panelModel))
        arrive(balloons, balloonModel)
        val inTheWay = File("${panels.file}.part/file").apply { parentFile!!.mkdirs() }
        inTheWay.createNewFile()
        tellApp()
        assertFalse(panels.file.exists())
        assertTrue(balloons.file.exists())
        inTheWay.parentFile!!.deleteRecursively()
        models.onAppOpened()
        assertTrue(panels.file.exists())
    }

    @Test fun `does nothing without storage for downloads`() {
        startApp(context = object : ContextWrapper(app) {
            override fun getExternalFilesDir(type: String?): File? = null
        })
        assertEquals(emptySet<String>(), downloads().keys)
        startApp()
        assertEquals(setOf(panels.url, balloons.url), downloads().keys)
    }

    /** What Android does up to version 14 when the phone is full. */
    @Implements(DownloadManager::class)
    class FullPhone : ShadowDownloadManager() {
        @Implementation
        override fun enqueue(request: DownloadManager.Request): Long = throw NullPointerException()
    }

    @Config(shadows = [FullPhone::class])
    @Test
    fun `doesn't crash when the phone is full`() {
        startApp()
        assertEquals(emptySet<String>(), savedFiles())
    }

    @Test fun `each address leads to the model it's saved as`() {
        val files = ModelFiles(panels = File("rf-detr-nano.onnx"), balloons = File("detector-v4-s_int8.onnx"))
        val sources = modelSources(files)
        assertEquals(listOf(files.panels, files.balloons), sources.map { it.file })
        for (source in sources) assertTrue(source.url, source.url.removeSuffix(".zip").endsWith("/${source.file.name}"))
    }
}
