package io.github.andr3w7911.hitokoma.ui.read

import android.app.Application
import android.graphics.ImageDecoder
import androidx.lifecycle.ViewModel
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.BlackholeDecoder
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.github.andr3w7911.hitokoma.PageDetections
import io.github.andr3w7911.hitokoma.TrustSavedImage
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.reader.ReaderPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

/** Not the whole book, because each page has to be loaded for this. */
private const val PAGES_AHEAD = 10

/** Looks for the panels on the next pages while a book is read, so that each is ready before the user gets there. */
class PanelsViewModel(
    private val app: Application,
    private val models: ModelFiles,
    private val detections: PageDetections,
) : ViewModel() {
    /** The pages that were looked at since the book was opened. */
    private val done = mutableSetOf<ReaderPage>()

    /**
     * Runs until it's cancelled. [shown] has the index of the page on screen, and null while the user turns the page or
     * waits for its image. Then no page is loaded and no model is started, so that neither slows that down.
     */
    suspend fun lookAhead(pages: List<ReaderPage>, shown: Flow<Int?>) = shown.collectLatest { index ->
        if (index == null) return@collectLatest
        for (page in pages.drop(index).take(1 + PAGES_AHEAD)) {
            if (page !in done && withContext(Dispatchers.IO) { lookAt(page) }) done += page
        }
    }

    /** False if the page or a model isn't there yet, so that it's tried again after the user turned the page. */
    @OptIn(ExperimentalCoilApi::class)
    private suspend fun lookAt(page: ReaderPage): Boolean {
        if (!models.exist) return false
        val images = SingletonImageLoader.get(app)
        val onlySave = ImageRequest.Builder(app)
            .data(page.imageUrl)
            .apply { extras[TrustSavedImage] = true }
            .memoryCachePolicy(CachePolicy.DISABLED)
            .decoderFactory(BlackholeDecoder.Factory())
            .build()
        val saved = images.execute(onlySave) as? SuccessResult ?: return false
        // The file is only open while it's read. Coil can't save the page again meanwhile, and would load it twice.
        val read = suspend {
            val file = saved.diskCacheKey?.let { images.diskCache?.openSnapshot(it) }
            checkNotNull(file).use { it.data.toFile().readBytes() }
        }
        return detections.detect(read, ::decode) != Detection.ModelsMissing
    }
}

/** Like Coil does for the screen, which also turns an image that says it's on its side. */
private fun decode(image: ByteArray): PagePixels {
    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(image))) { decoder, _, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // Otherwise its pixels can't be read.
    }
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return PagePixels(pixels, bitmap.width, bitmap.height).also { bitmap.recycle() }
}
