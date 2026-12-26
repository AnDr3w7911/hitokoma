package io.github.andr3w7911.hitokoma

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.DeDupeConcurrentRequestStrategy
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import io.ktor.client.HttpClient
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class HitokomaApp : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@HitokomaApp)
            modules(appModule)
        }
    }

    /** Images come from Komga too, so they use the client that adds the API key. */
    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(SavedImageFallback)
            add(
                KtorNetworkFetcherFactory(
                    httpClient = { get<HttpClient>() },
                    cacheStrategy = { KomgaImageCache },
                    // The reader and the detection may want the same page. One waits until the other has saved it.
                    concurrentRequestStrategy = { DeDupeConcurrentRequestStrategy() },
                ),
            )
        }
        .crossfade(true)
        .build()
}
