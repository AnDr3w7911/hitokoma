package io.github.andr3w7911.hitokoma

import coil3.Extras
import coil3.annotation.ExperimentalCoilApi
import coil3.getExtra
import coil3.intercept.Interceptor
import coil3.network.CacheStrategy
import coil3.network.CacheStrategy.ReadResult
import coil3.network.CacheStrategy.WriteResult
import coil3.network.HttpException
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.request.Options
import coil3.request.SuccessResult
import java.io.IOException

/** For a request that may use a saved image without asking Komga whether it's still right. */
val TrustSavedImage = Extras.Key(default = false)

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
        if (!options.networkCachePolicy.readEnabled || options.getExtra(TrustSavedImage)) {
            return ReadResult(cacheResponse)
        }
        val headers = networkRequest.headers.newBuilder()
        cacheResponse.headers["ETag"]?.let { headers["If-None-Match"] = it }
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

/** Shows the saved image, if there is one, when Komga can't be asked whether it's still right. */
object SavedImageFallback : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val result = chain.proceed()
        if (result !is ErrorResult || !result.throwable.isNoAnswer() || !chain.request.diskCachePolicy.readEnabled) return result
        val savedOnly = chain.request.newBuilder().networkCachePolicy(CachePolicy.DISABLED).build()
        return chain.withRequest(savedOnly).proceed() as? SuccessResult ?: result
    }

    private fun Throwable.isNoAnswer() = this is IOException || this is HttpException && response.code in 500..599
}
