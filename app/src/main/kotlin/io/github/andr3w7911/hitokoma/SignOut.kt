package io.github.andr3w7911.hitokoma

import android.content.Context
import coil3.SingletonImageLoader
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Forgets the server, its key, the library that was picked on it, how the user wanted to see the lists, every image saved
 * from it, what was found on its pages, where the user was in its books and which read lists they read them in.
 * Komga forgets the key too, if the app made it.
 */
class SignOut(
    private val context: Context,
    private val store: ServerStore,
    private val api: KomgaApi,
    private val detections: PageDetections,
    private val places: ReadingPlaces,
    private val thumbnails: PageThumbnails,
) {
    /** Once started, this finishes even if the screen it was started from closes. False if the key is still saved. */
    suspend operator fun invoke(): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val server = store.current
        // The key goes first: it matters most, and clearing many images can take a while.
        try {
            store.clear()
        } catch (_: IOException) {
            return@withContext false
        }
        // Meanwhile, because clearing the images takes a while, and so does finding out that there's no connection.
        launch {
            try {
                server?.let { api.removeKey(it) }
            } catch (_: KomgaException) {
                // It stays in Komga's list, but this phone can't use it any more.
            }
        }
        detections.clear()
        places.clear()
        for (images in listOf(SingletonImageLoader.get(context), thumbnails.loader)) {
            images.memoryCache?.clear()
            try {
                images.diskCache?.clear()
            } catch (_: IOException) {
                // What's left can't be opened from the app, and makes way for new images.
            }
        }
        true
    }
}
