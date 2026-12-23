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
        progress.awaitSent()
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
        val id = openedId ?: return
        // If Komga can't say, the list stays as it was.
        refresh(id) { book -> if (book != null) show(book) }
    }

    /** True if a book couldn't be marked as unread, until the user has seen that. */
    var markUnreadFailed by mutableStateOf(false)
        private set

    /** Shows the book as unread right away, but takes that back if Komga doesn't agree. */
    fun markUnread(book: KomgaBook) {
        show(book.copy(readProgress = null))
        progress.markUnread(book.id)
        refresh(book.id) { now ->
            show(now ?: book)
            if (now == null || now.readProgress != null) markUnreadFailed = true
        }
    }

    fun onMarkUnreadFailureSeen() {
        markUnreadFailed = false
    }

    private fun show(book: KomgaBook) = loader.replace(Covered(book, api.bookCoverUrl(book.id)))

    /** Asks for the book once Komga has the last change to it. [onAnswer] gets null if Komga can't say. */
    private fun refresh(id: String, onAnswer: (KomgaBook?) -> Unit) {
        refreshes[id]?.cancel() // Its answer would be older.
        refreshes[id] = viewModelScope.launch {
            progress.awaitSent(id)
            onAnswer(
                try {
                    api.book(id)
                } catch (_: KomgaException) {
                    null
                },
            )
        }
    }
}
