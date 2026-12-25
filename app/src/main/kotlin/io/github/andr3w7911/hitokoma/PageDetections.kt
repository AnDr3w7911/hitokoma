package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.local.DetectionDao
import io.github.andr3w7911.hitokoma.data.local.SavedBox
import io.github.andr3w7911.hitokoma.data.local.SavedDetection
import io.github.andr3w7911.hitokoma.detection.DETECTION_VERSION
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.PageBox
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Changes when a model does, or how it's used. */
fun detectionVersion(models: List<ModelSource>) =
    "$DETECTION_VERSION-${models.joinToString("-") { it.sha256.take(8) }}"

/** Looks at each page only once, and saves what was found. [version] comes from [detectionVersion]. */
class PageDetections(
    private val detector: PanelDetector,
    private val saved: DetectionDao,
    private val version: String,
) {
    private val lock = Mutex()

    /** [image] is the page as Komga sent it. [decode] gets its content, but only if the page wasn't seen before. */
    suspend fun detect(image: File, decode: suspend (ByteArray) -> PagePixels): Detection = try {
        val content = withContext(Dispatchers.IO) { image.readBytes() }
        val page = withContext(Dispatchers.Default) { hash(content) }
        find(page) ?: lock.withLock {
            // Again, because someone else may have waited for the same page.
            find(page) ?: detector.detect(decode(content)).also { if (it is Detection.Found) save(page, it) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { // Not only exceptions: a large page can need more memory than there is.
        Detection.Failed(e)
    }

    /** Waits for the page that's being looked at, because it would be saved after this. */
    suspend fun clear() {
        lock.withLock { ifPossible { saved.clear() } }
    }

    private fun hash(content: ByteArray) = MessageDigest.getInstance("SHA-256").digest(content).toHexString()

    private suspend fun find(page: String) = ifPossible {
        saved.find(page, version)?.run {
            Detection.Found(panels.map { it.toPageBox() }, balloons.map { it.toPageBox() })
        }
    }

    private suspend fun save(page: String, found: Detection.Found) {
        val panels = found.panels.map { it.toSaved() }
        val balloons = found.balloons.map { it.toSaved() }
        ifPossible { saved.save(SavedDetection(page, version, panels, balloons)) }
    }

    /** Nothing depends on the database. Without it, for example when the phone is full, pages are looked at again. */
    private suspend fun <T> ifPossible(use: suspend () -> T): T? = try {
        use()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) { // Room has its own kinds, for example when it can't open the file.
        null
    }
}

private fun SavedBox.toPageBox() = PageBox(left, top, right, bottom, score)

private fun PageBox.toSaved() = SavedBox(left, top, right, bottom, score)
