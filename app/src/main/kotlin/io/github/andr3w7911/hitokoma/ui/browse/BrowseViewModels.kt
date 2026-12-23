package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.SignOut
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.komga.KomgaSlice
import io.github.andr3w7911.hitokoma.ui.ListLoader
import io.github.andr3w7911.hitokoma.ui.Loader
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class LibrariesViewModel(api: KomgaApi, private val signOut: SignOut) : ViewModel() {
    private val loader = Loader(viewModelScope) { api.libraries() }
    val state = loader.state

    fun retry() = loader.load()

    var signOutFailed by mutableStateOf(false)
        private set

    fun signOut() {
        viewModelScope.launch { signOutFailed = !signOut.invoke() }
    }

    fun onSignOutFailureSeen() {
        signOutFailed = false
    }
}

/** Something with a cover: a series or a book. */
data class Covered<T>(val item: T, val coverUrl: String)

private fun <T> KomgaSlice<T>.withCovers(coverUrl: (T) -> String) =
    KomgaSlice(content.map { Covered(it, coverUrl(it)) }, last)

class SeriesViewModel(libraryId: String, api: KomgaApi) : ViewModel() {
    private val loader = ListLoader<Covered<KomgaSeries>>(viewModelScope, { it.item.id }) { index ->
        api.series(libraryId, index).withCovers { api.seriesCoverUrl(it.id) }
    }
    val state = loader.state

    fun loadMore() = loader.loadMore()
}

class BooksViewModel(seriesId: String, private val api: KomgaApi, private val progress: ProgressSaver) : ViewModel() {
    private val loader = ListLoader<Covered<KomgaBook>>(viewModelScope, { it.item.id }) { index ->
        // When Android restored the app in the reader, this list is only made once the user goes back.
        progress.awaitSent(limit = ProgressSaver.OPENING_LIMIT)
        api.books(seriesId, index).withCovers { api.bookCoverUrl(it.id) }
    }
    val state = loader.state
    private var openedId: String? = null
    private val refreshes = mutableMapOf<String, Job>()

    fun loadMore() = loader.loadMore()

    fun onOpen(book: KomgaBook) {
        openedId = book.id
    }

    /** Shows how far the user got in the book they come back from. */
    fun onShown() {
        openedId?.let { refresh(it) }
    }

    fun markRead(book: KomgaBook) {
        progress.markRead(book.id)
        refresh(book.id)
    }

    fun markUnread(book: KomgaBook) {
        progress.markUnread(book.id)
        refresh(book.id)
    }

    /** Shows what Komga knows about a book once it has the last change to it. */
    private fun refresh(id: String) {
        refreshes[id]?.cancel() // Its answer would be older.
        refreshes[id] = viewModelScope.launch {
            progress.awaitSent(id)
            try {
                loader.replace(Covered(api.book(id), api.bookCoverUrl(id)))
            } catch (_: KomgaException) {
                // The list stays as it was.
            }
        }
    }
}
