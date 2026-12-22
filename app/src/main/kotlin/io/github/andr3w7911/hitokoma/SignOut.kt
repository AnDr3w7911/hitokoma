package io.github.andr3w7911.hitokoma

import android.content.Context
import coil3.SingletonImageLoader
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.IOException

/** Forgets the server, its key and every image saved from it. */
class SignOut(private val context: Context, private val store: ServerStore) {
    /** Once started, this finishes even if the screen it was started from closes. False if the key is still saved. */
    suspend operator fun invoke(): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        // The key goes first: it matters most, and clearing many images can take a while.
        try {
            store.clear()
        } catch (_: IOException) {
            return@withContext false
        }
        val images = SingletonImageLoader.get(context)
        images.memoryCache?.clear()
        try {
            images.diskCache?.clear()
        } catch (_: IOException) {
            // What's left can't be opened from the app, and makes way for new images.
        }
        true
    }
}
