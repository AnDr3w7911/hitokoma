package io.github.andr3w7911.hitokoma

import android.graphics.ImageDecoder.DecodeException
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    /** Held while a page is looked at, because that's done one at a time. */
    private val looking = Mutex()

    /** Held while the database is changed, so that nothing old is saved after it was cleared. */
    private val changing = Mutex()

    /** How often everything was cleared. */
    @Volatile
    private var clears = 0

    /** [read] gets the page as Komga sent it. That goes to [decode], but only if the page wasn't seen before. */
    suspend fun detect(read: suspend () -> ByteArray, decode: suspend (ByteArray) -> PagePixels): Detection = orFailed {
        val clearsBefore = clears
        find(hash(read())) ?: looking.withLock {
            // Read again, because pages that wait shouldn't take up memory. By now, this one may have been saved.
            val content = read()
            val page = hash(content)
            find(page) ?: orFailed { detector.detect(decode(content)) }.also {
                // Also if nobody waits for it any more, for example because the user turned the page.
                withContext(NonCancellable) { save(page, it, clearsBefore) }
            }
        }
    }

    private inline fun orFailed(detect: () -> Detection) = try {
        detect()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { // Not only exceptions: a large page can need more memory than there is.
        Detection.Failed(e)
    }

    /** Forgets every page. Those that someone asked for before this aren't saved any more. */
    suspend fun clear() {
        changing.withLock {
            clears++
            ifPossible { saved.clear() }
        }
    }

    private suspend fun hash(content: ByteArray) = withContext(Dispatchers.Default) {
        MessageDigest.getInstance("SHA-256").digest(content).toHexString()
    }

    private suspend fun find(page: String) = ifPossible {
        saved.find(page, version)?.run {
            Detection.Found(panels.map { it.toPageBox() }, balloons.map { it.toPageBox() })
        }
    }

    /** A page is saved as one without panels if Android says that its image is damaged. Then it isn't tried again. */
    private suspend fun save(page: String, detection: Detection, clearsBefore: Int) {
        val found = when (detection) {
            is Detection.Found -> detection
            is Detection.Failed if detection.cause is DecodeException -> Detection.Found(emptyList(), emptyList())
            else -> return // Next time it may work, for example because there's more memory.
        }
        val panels = found.panels.map { it.toSaved() }
        val balloons = found.balloons.map { it.toSaved() }
        changing.withLock {
            if (clears == clearsBefore) ifPossible { saved.save(SavedDetection(page, version, panels, balloons)) }
        }
    }
}

/**
 * Nothing depends on the database. Without it, for example when the phone is full, pages are looked at again, and books
 * open at the first panel of the page.
 */
internal suspend fun <T> ifPossible(use: suspend () -> T): T? = try {
    use()
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) { // Room doesn't only throw SQLExceptions, for example when it can't open the file.
    null
}

private fun SavedBox.toPageBox() = PageBox(left, top, right, bottom, score)

private fun PageBox.toSaved() = SavedBox(left, top, right, bottom, score)
