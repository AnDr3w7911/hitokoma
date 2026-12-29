package io.github.andr3w7911.hitokoma

import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.github.andr3w7911.hitokoma.data.local.HitokomaDatabase
import io.github.andr3w7911.hitokoma.data.local.KeystoreCipher
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.data.local.ReadingSettings
import io.github.andr3w7911.hitokoma.data.local.SecretCipher
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import io.github.andr3w7911.hitokoma.detection.OnnxPanelDetector
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import io.github.andr3w7911.hitokoma.ui.SignOutViewModel
import io.github.andr3w7911.hitokoma.ui.browse.BookList
import io.github.andr3w7911.hitokoma.ui.browse.BooksViewModel
import io.github.andr3w7911.hitokoma.ui.browse.FoundViewModel
import io.github.andr3w7911.hitokoma.ui.browse.HomeViewModel
import io.github.andr3w7911.hitokoma.ui.browse.LibrariesViewModel
import io.github.andr3w7911.hitokoma.ui.browse.LibraryBooksViewModel
import io.github.andr3w7911.hitokoma.ui.browse.ReadListsViewModel
import io.github.andr3w7911.hitokoma.ui.browse.SearchViewModel
import io.github.andr3w7911.hitokoma.ui.browse.SeriesViewModel
import io.github.andr3w7911.hitokoma.ui.connect.ConnectViewModel
import io.github.andr3w7911.hitokoma.ui.read.NextBookViewModel
import io.github.andr3w7911.hitokoma.ui.read.PanelsViewModel
import io.github.andr3w7911.hitokoma.ui.read.ReaderViewModel
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import java.io.File

val appModule = module {
    single<SecretCipher> { KeystoreCipher(alias = "komga-api-key") }
    single {
        val context = androidContext()
        ServerStore.open(cipher = get(), scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            context.preferencesDataStoreFile("server")
        }
    }
    // Read when the app starts, because a book opens at a panel only if guided view is on.
    single(createdAtStart = true) {
        val context = androidContext()
        ReadingSettings.open(CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            context.preferencesDataStoreFile("reading")
        }
    }
    single<HttpClientEngine> {
        val context = androidContext()
        val localNetwork = LocalNetworkInterceptor(isAllowed = context::mayUseLocalNetwork)
        OkHttp.create {
            addInterceptor(localNetwork)
            addNetworkInterceptor(localNetwork.noteConnection)
        }
    }
    single {
        val store = get<ServerStore>()
        komgaHttpClient(get()) { store.current }
    }
    single {
        val store = get<ServerStore>()
        KomgaApi(get()) { store.current }
    }
    single { HitokomaDatabase.open(androidContext()) }
    single { get<HitokomaDatabase>().detections() }
    single { get<HitokomaDatabase>().places() }
    single { get<HitokomaDatabase>().readLists() }
    single { ReadingPlaces(get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.IO)) }
    single { PageThumbnails(androidContext()) }
    single { SignOut(androidContext(), get(), get(), get(), get(), get()) }
    single {
        val store = get<ServerStore>()
        ProgressSaver(get(), get(), { store.current }, CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
    single {
        val folder = File(androidContext().filesDir, "models")
        ModelFiles(panels = File(folder, "rf-detr-nano.onnx"), balloons = File(folder, "detector-v4-s_int8.onnx"))
    }
    single { ModelDownloads(androidContext(), modelSources(get()), CoroutineScope(SupervisorJob() + Dispatchers.IO)) }
    single<PanelDetector> { OnnxPanelDetector(get(), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    single { PageDetections(get(), get(), detectionVersion(modelSources(get()))) }

    viewModelOf(::ConnectViewModel)
    viewModelOf(::SignOutViewModel)
    viewModelOf(::LibrariesViewModel)
    viewModel { (library: PickedLibrary) -> HomeViewModel(library, get(), get()) }
    viewModel { (library: PickedLibrary) -> SeriesViewModel(library, get(), get(), get()) }
    viewModel { (library: PickedLibrary) -> LibraryBooksViewModel(library, get(), get(), get()) }
    viewModel { (library: PickedLibrary) -> ReadListsViewModel(library, get()) }
    viewModel { (list: BookList) -> BooksViewModel(list, get(), get()) }
    viewModelOf(::SearchViewModel)
    viewModel { (text: String) -> FoundViewModel(text, get(), get()) }
    viewModel { (bookId: String, incognito: Boolean) ->
        ReaderViewModel(bookId, incognito, get(), get(), get(), get())
    }
    viewModel { (bookId: String, readListId: String?, inSeries: Boolean, incognito: Boolean) ->
        NextBookViewModel(bookId, readListId, inSeries, incognito, get(), get())
    }
    viewModelOf(::PanelsViewModel)
}
