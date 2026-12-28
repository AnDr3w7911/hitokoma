package io.github.andr3w7911.hitokoma.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaLibrary
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.komga.KomgaSlice
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import io.github.andr3w7911.hitokoma.ui.ListLoader
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.LoadedList
import io.github.andr3w7911.hitokoma.ui.Loader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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

/** Something with a cover: a series, a book or a read list. Its place stays blank if [coverUrl] is null. */
data class Covered<T>(val item: T, val coverUrl: String?)

fun <T> KomgaSlice<T>.withCovers(coverUrl: (T) -> String?) =
    KomgaSlice(content.map { Covered(it, coverUrl(it)) }, last)

class SeriesViewModel(library: PickedLibrary, api: KomgaApi) : ViewModel() {
    private val loader = ListLoader<Covered<KomgaSeries>>(viewModelScope, { it.item.id }) { index ->
        api.series(library.id, index).withCovers { api.seriesCoverUrl(it.id) }
    }
    val state = loader.state

    fun loadMore() = loader.loadMore()
}

class ReadListsViewModel(library: PickedLibrary, api: KomgaApi) : ViewModel() {
    private val loader = ListLoader<Covered<KomgaReadList>>(viewModelScope, { it.item.id }) { index ->
        api.readLists(library.id, index).withCovers { api.readListCoverUrl(it) }
    }
    val state = loader.state

    fun loadMore() = loader.loadMore()
}

/** Which books a list has. */
sealed interface BookList {
    data class InSeries(val id: String) : BookList
    data class InLibrary(val library: PickedLibrary) : BookList
    data class InReadList(val id: String) : BookList
}

class BooksViewModel(list: BookList, api: KomgaApi, progress: ProgressSaver) : ViewModel() {
    val books = BookLoader(viewModelScope, api, progress) { index ->
        when (list) {
            is BookList.InSeries -> api.books(list.id, index)
            is BookList.InLibrary -> api.libraryBooks(list.library.id, index)
            is BookList.InReadList -> api.readListBooks(list.id, index)
        }
    }
}

/** Loads a list of books like a [ListLoader], and shows how far the user got in the ones they come back from. */
class BookLoader(
    private val scope: CoroutineScope,
    private val api: KomgaApi,
    private val progress: ProgressSaver,
    keep: (KomgaBook) -> Boolean = { true },
    fetch: suspend (index: Int) -> KomgaSlice<KomgaBook>,
) {
    private val loader = ListLoader<Covered<KomgaBook>>(scope, { it.item.id }, { keep(it.item) }) { index ->
        // When Android restored the app in the reader, this list is only made once the user goes back.
        progress.awaitSent(limit = ProgressSaver.OPENING_LIMIT)
        fetch(index).withCovers { api.bookCoverUrl(it.id) }
    }
    val state = loader.state

    /** The books that may have been read further since they were listed, from this list or from anywhere else. */
    private val changed = progress.unsentBooks.toMutableSet()

    /** The one the user opened or marked last. It's always asked about: another device may get further in it. */
    private var last: String? = null
    private val refreshes = mutableMapOf<String, Job>()

    init {
        scope.launch {
            progress.touchedBooks.collect {
                changed += it
                last = it
            }
        }
    }

    fun loadMore() = loader.loadMore()

    /** Has to be called each time the user gets to see the list. */
    fun onShown() = (changed + setOfNotNull(last)).forEach { refresh(it) }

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
        refreshes[id] = scope.launch {
            do {
                progress.awaitSent(id)
                state.first { id in it || !it.loading } // What's still on its way may have the book as it was.
            } while (id in progress.unsentBooks) // It may have changed again meanwhile.
            changed -= id // Before asking, because the user may read on before the answer is there.
            if (id !in state.value) return@launch // If it's loaded later, it comes with the change.
            try {
                loader.replace(Covered(api.book(id), api.bookCoverUrl(id)))
            } catch (_: KomgaException) {
                changed += id // The list stays as it was, until it's shown again.
            }
        }
    }

    private operator fun LoadedList<Covered<KomgaBook>>.contains(id: String) = items.any { it.item.id == id }
}
