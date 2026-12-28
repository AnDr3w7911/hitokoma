package io.github.andr3w7911.hitokoma.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.ui.ListLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** What has this [text] in its title, in every library. Each list is only loaded once something uses it. */
class Found(val text: String, scope: CoroutineScope, api: KomgaApi, progress: ProgressSaver) {
    val series by lazy { SeriesLoader(scope, api, progress) { index -> api.findSeries(text, index) } }
    // Without a limit on how far it looks for a book with pages. After 1000 results, Komga says that was all.
    val books by lazy {
        BookLoader(scope, api, progress, keep = { it.hasPages }) { index -> api.findBooks(text, index) }
    }
    val readLists by lazy {
        ListLoader<Covered<KomgaReadList>>(scope, { it.item.id }) { index ->
            api.findReadLists(text, index).withCovers { api.readListCoverUrl(it) }
        }
    }

    /** Loads the start of all lists at once. Waits until each has something to show, has nothing at all, or failed. */
    suspend fun awaitAll() = listOf(series.state, books.state, readLists.state).forEach { list -> list.first { !it.loading } }

    fun markRead(book: KomgaBook) {
        books.markRead(book)
        series.refresh(book.id) // It may be on the same screen.
    }

    fun markUnread(book: KomgaBook) {
        books.markUnread(book)
        series.refresh(book.id)
    }

    fun retry() {
        series.loadMore()
        books.loadMore()
        readLists.loadMore()
    }
}

/**
 * What was [found] for the last text that's shown, or null without a text. The names of the [libraries] are by ID. It
 * [isSearching] if the user has typed something else since.
 */
data class SearchState(
    val found: Found? = null,
    val libraries: Map<String, String> = emptyMap(),
    val isSearching: Boolean = false,
)

/** Everything that was found, for a screen that only shows one of the lists. */
class FoundViewModel(text: String, api: KomgaApi, progress: ProgressSaver) : ViewModel() {
    val found = Found(text, viewModelScope, api, progress)
}

class SearchViewModel(private val api: KomgaApi, private val progress: ProgressSaver) : ViewModel() {
    private val text = MutableStateFlow("")
    private val _state = MutableStateFlow(SearchState())
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch { text.collectLatest { show(it) } }
    }

    /** Searches once the user stops typing for a moment. What was found before stays until then. */
    fun search(text: String) {
        this.text.value = text.trim()
    }

    /** Runs until the user types something else, because the lists belong to it. */
    private suspend fun show(text: String) = coroutineScope {
        if (text.isEmpty()) {
            _state.update { SearchState(libraries = it.libraries) }
            return@coroutineScope
        }
        _state.update { it.copy(isSearching = true) }
        delay(PAUSE)
        val libraries = async { libraryNames() }
        val found = Found(text, this, api, progress)
        // What takes longer than that comes in later. It could be one request that got stuck.
        withTimeoutOrNull(MAX_WAIT) {
            found.awaitAll()
            libraries.join()
        }
        _state.update { SearchState(found, it.libraries) }
        onShown()
        _state.update { it.copy(libraries = libraries.await()) }
        awaitCancellation()
    }

    /** Asks only until it works. If it doesn't, the results are still useful without the names. */
    private suspend fun libraryNames(): Map<String, String> = _state.value.libraries.ifEmpty {
        try {
            api.libraries().associate { it.id to it.name }
        } catch (_: KomgaException) {
            emptyMap()
        }
    }

    /** Has to be called each time the user gets to see the results, because they may have read one of the books. */
    fun onShown() {
        val found = _state.value.found ?: return
        found.series.onShown()
        found.books.onShown()
    }

    private companion object {
        val PAUSE = 300.milliseconds
        val MAX_WAIT = 2.seconds
    }
}
