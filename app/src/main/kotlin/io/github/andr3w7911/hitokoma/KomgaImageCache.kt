package io.github.andr3w7911.hitokoma

import coil3.annotation.ExperimentalCoilApi
import coil3.network.CacheStrategy
import coil3.network.CacheStrategy.ReadResult
import coil3.network.CacheStrategy.WriteResult
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.Options

/**
 * Checks with Komga before showing a saved image, because covers and pages can change while their address stays the same.
 * If nothing changed, Komga says so without sending the image again.
 *
 * Saves only images. Coil would also save a "not found", and a cover Komga hasn't made yet would stay blank after it has.
 */
@OptIn(ExperimentalCoilApi::class)
object KomgaImageCache : CacheStrategy {
    override suspend fun read(
        cacheResponse: NetworkResponse,
        networkRequest: NetworkRequest,
        options: Options,
    ): ReadResult {
        val headers = networkRequest.headers.newBuilder()
        cacheResponse.headers["ETag"]?.let { headers["If-None-Match"] = it }
        cacheResponse.headers["Last-Modified"]?.let { headers["If-Modified-Since"] = it }
        return ReadResult(networkRequest.copy(headers = headers.build()))
    }

    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): WriteResult {
        val isImage = networkResponse.code in 200..299 &&
            networkResponse.headers["Content-Type"].orEmpty().startsWith("image/")
        if (isImage || networkResponse.code == NOT_MODIFIED) {
            return CacheStrategy.DEFAULT.write(cacheResponse, networkRequest, networkResponse, options)
        }
        // Keeps the image that was saved, if any. With DISABLED, Coil would leave it open, and signing out couldn't delete it.
        return cacheResponse?.let { WriteResult(it) } ?: WriteResult.DISABLED
    }

    private const val NOT_MODIFIED = 304
}
