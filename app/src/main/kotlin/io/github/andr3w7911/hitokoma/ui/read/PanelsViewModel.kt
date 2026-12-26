package io.github.andr3w7911.hitokoma.ui.read

import android.app.Application
import android.graphics.ImageDecoder
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModel
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.github.andr3w7911.hitokoma.PageDetections
import io.github.andr3w7911.hitokoma.TrustSavedImage
import io.github.andr3w7911.hitokoma.data.local.ReadingSettings
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import io.github.andr3w7911.hitokoma.detection.PageBox
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.panelsToShow
import io.github.andr3w7911.hitokoma.reader.ReaderPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

/** Not the whole book, because each page has to be loaded for this. */
private const val PAGES_AHEAD = 10

/** The longest side of a page in pixels, as on the screen. Larger ones could need more memory than there is. */
private const val MAX_SIDE = 4096

/**
 * Looks for the panels on the next pages while a book is read, so that each is ready before the user gets there. Also
 * remembers whether they're shown one by one.
 */
class PanelsViewModel(
    private val app: Application,
    private val models: ModelFiles,
    private val detections: PageDetections,
    private val settings: ReadingSettings,
) : ViewModel() {
    /** What was found on the pages that were looked at since the book was opened. */
    private val found = mutableStateMapOf<ReaderPage, Detection>()

    val isGuided = settings.isGuided

    fun setGuided(on: Boolean) = settings.setGuided(on)

    /** The panels to show one after the other. None if the page should be shown whole, or wasn't looked at yet. */
    fun panelsOn(page: ReaderPage, rightToLeft: Boolean): List<PageBox> =
        found[page]?.panelsToShow(rightToLeft).orEmpty()

    /**
     * Runs until it's cancelled. [shown] has the index of the page on screen, and null while the user turns the page or
     * waits for its image. Then no page is loaded and no model is started, so that neither slows that down.
     */
    suspend fun lookAhead(pages: List<ReaderPage>, shown: Flow<Int?>) = shown.collectLatest { index ->
        if (index == null) return@collectLatest
        for (page in pages.drop(index).take(1 + PAGES_AHEAD)) {
            // The one on screen may have changed in Komga. Only the reader asks about that, and has saved it by now.
            if (page in found && page != pages[index]) continue
            when (val detection = withContext(Dispatchers.IO) { lookAt(page) }) {
                null, Detection.ModelsMissing -> continue
                is Detection.ModelsFailed -> return@collectLatest // After the next turn, there may be more memory.
                else -> found[page] = detection
            }
        }
    }

    /** Null if the page can't be loaded now. */
    @OptIn(ExperimentalCoilApi::class)
    private suspend fun lookAt(page: ReaderPage): Detection? {
        if (!models.exist) return Detection.ModelsMissing
        val images = SingletonImageLoader.get(app)
        val onlySave = ImageRequest.Builder(app)
            .data(page.imageUrl)
            .apply { extras[TrustSavedImage] = true }
            .memoryCachePolicy(CachePolicy.DISABLED)
            .decoderFactory(BlackholeDecoder.Factory())
            .build()
        val saved = images.execute(onlySave) as? SuccessResult ?: return null
        // The file is only open while it's read. Coil can't save the page again meanwhile, and would load it twice.
        val read = suspend {
            val file = saved.diskCacheKey?.let { images.diskCache?.openSnapshot(it) }
            checkNotNull(file).use { it.data.toFile().readBytes() }
        }
        return detections.detect(read, ::decode)
    }
}

/** Like Coil does for the screen: also an image that's cut off, and one that says it's on its side. */
private fun decode(image: ByteArray): PagePixels {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(image))) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // Otherwise its pixels can't be read.
        decoder.setOnPartialImageListener { true }
        val (width, height) = info.size.run { width to height }
        val longest = maxOf(width, height)
        if (longest > MAX_SIDE) {
            decoder.setTargetSize(maxOf(width * MAX_SIDE / longest, 1), maxOf(height * MAX_SIDE / longest, 1))
        }
    }
    try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return PagePixels(pixels, bitmap.width, bitmap.height)
    } finally {
        bitmap.recycle()
    }
}
