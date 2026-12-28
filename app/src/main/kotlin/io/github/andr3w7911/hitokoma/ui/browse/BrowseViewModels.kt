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
import io.github.andr3w7911.hitokoma.data.komga.ListChoice
import io.github.andr3w7911.hitokoma.data.komga.ListFilter
import io.github.andr3w7911.hitokoma.data.local.ListTab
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
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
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

    /**
     * What Home shows. That's all of them if none is picked, or if the picked one is gone. Home doesn't wait for the list
     * of libraries, so until it's there, this trusts what was saved. Null until that's read from storage.
     */
    val onHome = combine(loader.state, store.library, chosen) { load, saved, chosen ->
        val library = chosen ?: saved
        val isGone = load is Load.Ready && load.value.none { it.id == library?.id }
        if (library == null || isGone) PickedLibrary(null) else library
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun retry() = loader.load()

    /** Asks for the list again, because the picked library may be gone by now, or the list couldn't be loaded before. */
    fun refresh() = loader.refresh()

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
    KomgaSlice(content.map { Covered(it, coverUrl(it)) }, last, totalElements)

/** How the user wants to see the list in a [tab]. It takes effect at once, and is saved for the next time. */
class SavedChoice(private val scope: CoroutineScope, private val store: ServerStore, private val tab: ListTab) {
    private val _state = MutableStateFlow<ListChoice?>(null)

    /** Null until it's read from storage. */
    val state = _state.asStateFlow()

    init {
        scope.launch { _state.value = store.choice(tab).first() }
    }

    suspend fun await(): ListChoice = state.filterNotNull().first()

    fun set(choice: ListChoice) {
        _state.value = choice
        scope.launch {
            try {
                store.choose(tab, choice)
            } catch (_: IOException) {
                // The phone may be full. Then it only lasts until the user picks a library, or the app closes.
            }
        }
    }
}

class SeriesViewModel(library: PickedLibrary, api: KomgaApi, progress: ProgressSaver, store: ServerStore) : ViewModel() {
    private val saved = SavedChoice(viewModelScope, store, ListTab.Series)
    val choice = saved.state
    val series = SeriesLoader(viewModelScope, api, progress) { index ->
        val choice = saved.await()
        // Komga has to know what was read last. It can only leave out the right series then.
        if (choice.filter != ListFilter.Everything) progress.awaitSent(limit = ProgressSaver.OPENING_LIMIT)
        api.series(library.id, index, choice)
    }

    fun choose(choice: ListChoice) {
        saved.set(choice)
        series.restart()
    }
}

/** The books in a library, whatever their series. */
class LibraryBooksViewModel(
    library: PickedLibrary,
    api: KomgaApi,
    progress: ProgressSaver,
    store: ServerStore,
) : ViewModel() {
    private val saved = SavedChoice(viewModelScope, store, ListTab.Books)
    val choice = saved.state
    val books = BookLoader(viewModelScope, api, progress) { index -> api.libraryBooks(library.id, index, saved.await()) }

    fun choose(choice: ListChoice) {
        saved.set(choice)
        books.restart()
    }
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
    data class InReadList(val id: String) : BookList
}

class BooksViewModel(list: BookList, api: KomgaApi, progress: ProgressSaver) : ViewModel() {
    val books = BookLoader(viewModelScope, api, progress) { index ->
        when (list) {
            is BookList.InSeries -> api.books(list.id, index)
            is BookList.InReadList -> api.readListBooks(list.id, index)
        }
    }
}

/** The books in a list, which can be marked. */
class BookLoader(
    scope: CoroutineScope,
    api: KomgaApi,
    private val progress: ProgressSaver,
    keep: (KomgaBook) -> Boolean = { true },
    fetch: suspend (index: Int) -> KomgaSlice<KomgaBook>,
) : ProgressLoader<KomgaBook>(
    scope,
    progress,
    id = { it.id },
    coverUrl = { api.bookCoverUrl(it.id) },
    itemOf = { it },
    ask = { api.book(it) },
    keep = keep,
    fetch = { index ->
        // When Android restored the app in the reader, this list is only made once the user goes back.
        progress.awaitSent(limit = ProgressSaver.OPENING_LIMIT)
        fetch(index)
    },
) {
    init {
        last = progress.touchedBooks.replayCache.lastOrNull() // This costs no request if the book isn't in the list.
    }

    fun markRead(book: KomgaBook) {
        progress.markRead(book.id)
        refresh(book.id)
    }

    fun markUnread(book: KomgaBook) {
        progress.markUnread(book.id)
        refresh(book.id)
    }
}

/** The series in a list, with how many of their books were read. */
class SeriesLoader(
    scope: CoroutineScope,
    api: KomgaApi,
    progress: ProgressSaver,
    fetch: suspend (index: Int) -> KomgaSlice<KomgaSeries>,
) : ProgressLoader<KomgaSeries>(
    scope,
    progress,
    id = { it.id },
    coverUrl = { api.seriesCoverUrl(it.id) },
    itemOf = { api.book(it).seriesId },
    ask = { api.seriesById(it) },
    fetch = fetch,
)

/**
 * Loads a list like a [ListLoader], and shows how far the user got in what they come back from. [itemOf] has the ID of
 * the item that a book belongs to, and [ask] gets that item again.
 */
abstract class ProgressLoader<T>(
    private val scope: CoroutineScope,
    private val progress: ProgressSaver,
    private val id: (T) -> String,
    private val coverUrl: (T) -> String,
    private val itemOf: suspend (bookId: String) -> String,
    private val ask: suspend (id: String) -> T,
    keep: (T) -> Boolean = { true },
    fetch: suspend (index: Int) -> KomgaSlice<T>,
) {
    private val loader = ListLoader<Covered<T>>(scope, { id(it.item) }, { keep(it.item) }) { index ->
        fetch(index).withCovers(coverUrl)
    }
    val state = loader.state

    /** The books that may have been read further since they were listed, from this list or from anywhere else. */
    private val changed = progress.unsentBooks.toMutableSet()

    /** The one the user opened or marked last. It's always asked about: another device may get further in it. */
    protected var last: String? = null

    /** By book. */
    private val refreshes = mutableMapOf<String, Job>()

    /** The refresh that asked last about each item. */
    private val asking = mutableMapOf<String, Job>()

    init {
        scope.launch {
            val touched = progress.touchedBooks
            touched.drop(touched.replayCache.size).collect { // The list is newer than what was touched before it.
                changed += it
                last = it
            }
        }
    }

    fun loadMore() = loader.loadMore()

    fun restart() = loader.restart()

    /** Has to be called each time the user gets to see the list. If it [isFiltered], it doesn't have everything. */
    fun onShown(isFiltered: Boolean = false) {
        // What changed may belong in it by now. A list that isn't empty stays as it is, so the user keeps their place.
        if (isFiltered && changed.isNotEmpty() && state.value.run { complete && items.isEmpty() }) restart()
        (changed + setOfNotNull(last)).forEach { refresh(it) }
    }

    /** Shows what Komga knows about a book's item once it has the last change to that book. */
    fun refresh(bookId: String) {
        refreshes[bookId]?.cancel() // Its answer would be older.
        refreshes[bookId] = scope.launch {
            try {
                val itemId = itemOf(bookId)
                do {
                    progress.awaitSent(bookId)
                    state.first { itemId in it || !it.loading } // What's still on its way may have the item as it was.
                } while (bookId in progress.unsentBooks) // It may have changed again meanwhile.
                changed -= bookId // Before asking, because the user may read on before the answer is there.
                if (itemId !in state.value) return@launch // If it's loaded later, it comes with the change.
                asking.put(itemId, coroutineContext.job)?.cancel() // It may have asked before this book changed.
                val item = ask(itemId)
                loader.replace(Covered(item, coverUrl(item)))
            } catch (_: KomgaException) {
                changed += bookId // The list stays as it was, until it's shown again.
            }
        }
    }

    private operator fun LoadedList<Covered<T>>.contains(itemId: String) = items.any { id(it.item) == itemId }
}
