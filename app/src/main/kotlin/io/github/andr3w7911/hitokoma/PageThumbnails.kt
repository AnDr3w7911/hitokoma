package io.github.andr3w7911.hitokoma

import android.content.Context
import coil3.Image
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Loads small pictures of pages, for finding a part of a book. They're kept apart from the other images, so that the ones
 * of a long book don't push out full pages.
 */
class PageThumbnails(private val context: Context) {
    /** Komga makes each picture from the full page, so it only gets a few to make at a time. Saved ones don't wait. */
    private val turns = Semaphore(4)

    val loader: ImageLoader by lazy {
        SingletonImageLoader.get(context).newBuilder()
            // A saved one is right for as long as its address stays the same. Checking it costs Komga as much as sending it.
            .apply { extras[TrustSavedImage] = true }
            .memoryCache { MemoryCache.Builder().maxSizeBytes(MAX_IN_MEMORY).build() }
            .diskCache {
                DiskCache.Builder().directory(context.cacheDir.resolve("page_thumbnails")).maxSizeBytes(MAX_SAVED).build()
            }
            .build()
    }

    /** For showing it right away. Null if it has to be loaded first. */
    fun inMemory(url: String): Image? = loader.memoryCache?.get(MemoryCache.Key(url))?.image

    /** Null if it can't be loaded now. */
    suspend fun load(url: String): Image? =
        load(url, CachePolicy.DISABLED) ?: turns.withPermit { load(url, CachePolicy.ENABLED) }

    private suspend fun load(url: String, network: CachePolicy): Image? {
        val request = ImageRequest.Builder(context).data(url).memoryCacheKey(url).networkCachePolicy(network).build()
        val result = loader.execute(request)
        if (result is ErrorResult) withContext(Dispatchers.IO) {
            try {
                loader.diskCache?.remove(url) // A saved one that's damaged would be used each time.
            } catch (_: IOException) {
                // Without room on the phone, nothing was saved either.
            }
        }
        return result.image.takeIf { result is SuccessResult }
    }

    private companion object {
        /** About 130 pictures. */
        const val MAX_IN_MEMORY = 32L * 1024 * 1024

        /** Enough for a few books of 1,000 pages. */
        const val MAX_SAVED = 100L * 1024 * 1024
    }
}
