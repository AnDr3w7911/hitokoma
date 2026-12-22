package io.github.andr3w7911.hitokoma

import coil3.annotation.ExperimentalCoilApi
import coil3.network.CacheStrategy
import coil3.network.CacheStrategy.WriteResult
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.Options

/**
 * Saves only images. Coil would also save a "not found", and a cover Komga hasn't made yet would stay blank after it has.
 */
@OptIn(ExperimentalCoilApi::class)
object ImagesOnly : CacheStrategy by CacheStrategy.DEFAULT {
    override suspend fun write(
        cacheResponse: NetworkResponse?,
        networkRequest: NetworkRequest,
        networkResponse: NetworkResponse,
        options: Options,
    ): WriteResult {
        val isImage = networkResponse.code in 200..299 &&
            networkResponse.headers["Content-Type"].orEmpty().startsWith("image/")
        if (!isImage) return WriteResult.DISABLED
        return CacheStrategy.DEFAULT.write(cacheResponse, networkRequest, networkResponse, options)
    }
}
