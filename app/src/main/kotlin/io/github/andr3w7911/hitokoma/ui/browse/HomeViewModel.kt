package io.github.andr3w7911.hitokoma.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.Load
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.time.Duration

/**
 * What's in the rows on Home. A cover in memory is used without asking the server until the rows
 * have loaded again, which is the next [visit].
 */
data class HomeRows(
    val started: List<Covered<KomgaBook>>,
    val next: List<Covered<KomgaBook>>,
    val added: List<Covered<KomgaBook>>,
    val recentSeries: List<Covered<KomgaSeries>>,
    val discover: List<Covered<KomgaSeries>>,
    val finished: List<Covered<KomgaBook>>,
    val visit: String = UUID.randomUUID().toString(),
) {
    val isEmpty get() = listOf(started, next, added, recentSeries, discover, finished).all { it.isEmpty() }
}

class HomeViewModel(
    private val library: PickedLibrary,
    private val api: KomgaApi,
    private val progress: ProgressSaver,
) : ViewModel() {
    private val _state = MutableStateFlow<Load<HomeRows>>(Load.Loading)
    val state = _state.asStateFlow()
    private var job: Job? = null

    /** Kept, because Komga picks other ones each time. A cover the user has noticed should still be there later. */
    private var discover: List<Covered<KomgaSeries>>? = null

    /**
     * Has to be called each time Home is shown, because the user may have read something, here or on another device. The
     * rows stay as they were until the new ones are there, also if that fails.
     */
    fun load() {
        val hasRows = (_state.value as? Load.Ready)?.value?.isEmpty == false
        if (!hasRows) _state.value = Load.Loading
        job?.cancel() // Its answer would be older.
        job = viewModelScope.launch {
            // Komga may not have the last page yet of the book the user comes back from.
            val isSent = progress.awaitSent(limit = if (hasRows) Duration.INFINITE else ProgressSaver.OPENING_LIMIT)
            show(orFailure = !hasRows)
            if (isSent) return@launch
            progress.awaitSent()
            show(orFailure = false)
        }
    }

    private suspend fun show(orFailure: Boolean) {
        try {
            _state.value = Load.Ready(fetch())
        } catch (e: KomgaException) {
            if (orFailure) _state.value = Load.Failed(e)
        }
    }

    /** A row that can't be loaded stays as it was. It only throws if none could be, or if there would be nothing to show. */
    private suspend fun fetch(): HomeRows = coroutineScope {
        val old = (_state.value as? Load.Ready)?.value
        var hasLoaded = false
        var failure: KomgaException? = null

        fun <T> row(old: List<T>?, ask: suspend () -> List<T>) = async {
            try {
                ask().also { hasLoaded = true }
            } catch (e: KomgaException) {
                failure = e
                old.orEmpty()
            }
        }

        val started = row(old?.started) { api.startedBooks(library.id).withCovers() }
        val next = row(old?.next) { api.nextBooks(library.id).withCovers() }
        val added = row(old?.added) { api.newBooks(library.id).withCovers() }
        val recentSeries = row(old?.recentSeries) { api.recentSeries(library.id).withCovers() }
        val finished = row(old?.finished) { api.finishedBooks(library.id).withCovers() }
        val picked = row(discover) {
            discover?.let { upToDate(it) } ?: api.randomUnreadSeries(library.id).withCovers()
        }.await()
        discover = picked.ifEmpty { null } // Komga may still be looking for the first ones.
        val rows = HomeRows(started.await(), next.await(), added.await(), recentSeries.await(), picked, finished.await())
        failure?.let { if (!hasLoaded || rows.isEmpty) throw it }
        rows
    }

    /**
     * The series that were [picked], with how many of their books were read by now. The ones the user has read in since are
     * among those they read in last, unless there are too many of them. One that was started may be missing there, because
     * its book was marked as unread again.
     */
    private suspend fun upToDate(picked: List<Covered<KomgaSeries>>): List<Covered<KomgaSeries>> {
        val lastRead = api.lastReadSeries(library.id).associateBy { it.id }
        return picked.map {
            val id = it.item.id
            when {
                id in lastRead -> it.copy(item = lastRead.getValue(id))
                it.item.readState == ReadState.Unread -> it
                else -> try {
                    it.copy(item = api.seriesById(id))
                } catch (_: KomgaException) {
                    it // Komga may not have the series any more. The others are still right.
                }
            }
        }
    }

    @JvmName("booksWithCovers")
    private fun List<KomgaBook>.withCovers() = map { Covered(it, api.bookCoverUrl(it.id)) }

    private fun List<KomgaSeries>.withCovers() = map { Covered(it, api.seriesCoverUrl(it.id)) }

    fun markRead(book: KomgaBook) {
        progress.markRead(book.id)
        load()
    }

    fun markUnread(book: KomgaBook) {
        progress.markUnread(book.id)
        load()
    }
}
