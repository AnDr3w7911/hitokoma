package io.github.andr3w7911.hitokoma

import android.database.SQLException
import io.github.andr3w7911.hitokoma.data.local.DetectionDao
import io.github.andr3w7911.hitokoma.data.local.SavedBox
import io.github.andr3w7911.hitokoma.data.local.SavedDetection
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.PageBox
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Looks at each page only once, and saves what was found. [model] is the version of the detector. */
class PageDetections(
    private val detector: PanelDetector,
    private val saved: DetectionDao,
    private val model: String,
) {
    private val lock = Mutex()

    /** [image] is the page as Komga sent it. [decode] is only called if the page wasn't looked at before. */
    suspend fun detect(image: File, decode: suspend () -> PagePixels): Detection = try {
        val page = withContext(Dispatchers.IO) { hash(image) }
        find(page) ?: lock.withLock {
            // Again, because someone else may have waited for the same page.
            find(page) ?: detector.detect(decode()).also { if (it is Detection.Found) save(page, it) }
        }
    } catch (e: IOException) {
        Detection.Failed(e)
    }

    private fun hash(image: File) = MessageDigest.getInstance("SHA-256").digest(image.readBytes()).toHexString()

    private suspend fun find(page: String): Detection.Found? = try {
        saved.find(page, model)?.run { Detection.Found(panels.map { it.toPageBox() }, balloons.map { it.toPageBox() }) }
    } catch (_: SQLException) {
        null
    }

    private suspend fun save(page: String, found: Detection.Found) {
        val panels = found.panels.map { it.toSaved() }
        val balloons = found.balloons.map { it.toSaved() }
        try {
            saved.save(SavedDetection(page, model, panels, balloons))
        } catch (_: SQLException) {
            // For example because the phone is full. The page is looked at again next time.
        }
    }
}

private fun SavedBox.toPageBox() = PageBox(left, top, right, bottom, score)

private fun PageBox.toSaved() = SavedBox(left, top, right, bottom, score)
