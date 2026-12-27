package io.github.andr3w7911.hitokoma.ui.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaLibrary
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.komga.KomgaSlice
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import io.github.andr3w7911.hitokoma.ui.ListLoader
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.Loader
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/** The libraries the user can see, and what they [picked]. That's null if they still have to. */
data class Libraries(val all: List<KomgaLibrary>, val picked: PickedLibrary?) {
    fun nameOf(libraryId: String) = all.find { it.id == libraryId }?.name
}

/**
 * The libraries, and which one is picked. It also owns the view models of what's shown of that one, because they start
 * over whenever the user picks. That's how they get to see what's new in Komga.
 */
class LibrariesViewModel(api: KomgaApi, private val store: ServerStore) : ViewModel(), ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
    private val loader = Loader(viewModelScope) { api.libraries() }
    private val chosen = MutableStateFlow<PickedLibrary?>(null)

    val state = combine(loader.state, store.library, chosen) { load, saved, chosen ->
        when (load) {
            Load.Loading -> Load.Loading
            is Load.Failed -> load
            is Load.Ready -> {
                // The saved one may be gone from Komga, or the user may not see it any more.
                val ids = load.value.map { it.id } + null // Null is all of them.
                Load.Ready(Libraries(load.value, picked = (chosen ?: saved)?.takeIf { it.id in ids }))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Load.Loading)

    fun retry() = loader.load()

    /** Takes effect at once, and is saved for the next time. The library is loaded again, also if it was picked already. */
    fun pick(library: PickedLibrary) {
        viewModelStore.clear()
        chosen.value = library
        viewModelScope.launch {
            try {
                store.pickLibrary(library)
            } catch (_: IOException) {
                // The phone may be full. Then it only lasts until the app closes.
            }
        }
    }

    override fun onCleared() = viewModelStore.clear()
}

/** Something with a cover: a series or a book. */
data class Covered<T>(val item: T, val coverUrl: String)

private fun <T> KomgaSlice<T>.withCovers(coverUrl: (T) -> String) =
    KomgaSlice(content.map { Covered(it, coverUrl(it)) }, last)

class SeriesViewModel(library: PickedLibrary, api: KomgaApi) : ViewModel() {
    private val loader = ListLoader<Covered<KomgaSeries>>(viewModelScope, { it.item.id }) { index ->
        api.series(library.id, index).withCovers { api.seriesCoverUrl(it.id) }
    }
    val state = loader.state

    fun loadMore() = loader.loadMore()
}

class BooksViewModel(
    seriesId: String,
    private val api: KomgaApi,
    private val progress: ProgressSaver,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val loader = ListLoader<Covered<KomgaBook>>(viewModelScope, { it.item.id }) { index ->
        // When Android restored the app in the reader, this list is only made once the user goes back.
        progress.awaitSent(limit = ProgressSaver.OPENING_LIMIT)
        api.books(seriesId, index).withCovers { api.bookCoverUrl(it.id) }
    }
    val state = loader.state

    /** The book that may have changed since it was listed. It outlives the app, like the reader the user comes back from. */
    private var changedId: String?
        get() = savedState["changed"]
        set(value) {
            savedState["changed"] = value
        }
    private val refreshes = mutableMapOf<String, Job>()

    fun loadMore() = loader.loadMore()

    fun onOpen(book: KomgaBook) {
        changedId = book.id
    }

    /** Shows how far the user got in the book they come back from. */
    fun onShown() {
        changedId?.let { refresh(it) }
    }

    fun markRead(book: KomgaBook) {
        progress.markRead(book.id)
        changedId = book.id
        refresh(book.id)
    }

    fun markUnread(book: KomgaBook) {
        progress.markUnread(book.id)
        changedId = book.id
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
                // The list stays as it was, until it's shown again.
            }
        }
    }
}
