package io.github.andr3w7911.hitokoma

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.lifecycle.SavedStateHandle
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.browse.BookList
import io.github.andr3w7911.hitokoma.ui.browse.BooksViewModel
import io.github.andr3w7911.hitokoma.ui.browse.FoundViewModel
import io.github.andr3w7911.hitokoma.ui.browse.HomeViewModel
import io.github.andr3w7911.hitokoma.ui.browse.LibraryBooksViewModel
import io.github.andr3w7911.hitokoma.ui.browse.ReadListsViewModel
import io.github.andr3w7911.hitokoma.ui.browse.SeriesViewModel
import io.github.andr3w7911.hitokoma.ui.read.NextBookViewModel
import io.github.andr3w7911.hitokoma.ui.read.ReaderViewModel
import io.ktor.client.HttpClientConfig
import kotlinx.coroutines.CoroutineScope
import org.junit.Test
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.definition
import org.koin.test.verify.injectedParameters
import org.koin.test.verify.verify
import java.io.File

class AppModuleTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `nothing is missing from the app module`() {
        appModule.verify(
            // Made inside the definitions, not looked up.
            extraTypes = listOf(
                Application::class,
                Context::class,
                DataStore::class,
                CoroutineScope::class,
                HttpClientConfig::class,
                SavedStateHandle::class,
                Function0::class,
                File::class,
            ),
            injections = injectedParameters(
                definition<HomeViewModel>(PickedLibrary::class),
                definition<SeriesViewModel>(PickedLibrary::class),
                definition<LibraryBooksViewModel>(PickedLibrary::class),
                definition<ReadListsViewModel>(PickedLibrary::class),
                definition<BooksViewModel>(BookList::class),
                definition<FoundViewModel>(String::class),
                definition<ReaderViewModel>(String::class, Boolean::class),
                definition<NextBookViewModel>(String::class, Boolean::class),
                definition<ModelDownloads>(List::class),
                definition<PageDetections>(String::class),
            ),
        )
    }
}
