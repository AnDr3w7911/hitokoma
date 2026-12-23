package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

/**
 * Saves in Komga how far books were read. It sends one change at a time, and only the newest of each book, so an older
 * page never arrives after a newer one. A change that can't be sent is dropped.
 *
 * [scope] has to outlive the reader, because the last page is sent after the user has left it.
 */
class ProgressSaver(private val api: KomgaApi, private val server: () -> KomgaServer?, scope: CoroutineScope) {
    private data class Book(val server: KomgaServer, val id: String)

    /** The page the user got to in each book, or null if they marked it as unread, until Komga has it. */
    private val unsent = MutableStateFlow(emptyMap<Book, Int?>())

    init {
        scope.launch {
            while (true) {
                unsent.first { it.isNotEmpty() }
                delay(PAUSE)
                val (book, page) = unsent.value.entries.first()
                try {
                    if (page != null) api.saveProgress(book.server, book.id, page) else api.clearProgress(book.server, book.id)
                } catch (_: KomgaException) {
                    // Reading goes on, and the next page is a new chance.
                }
                // The user may have got further while this was being sent.
                unsent.update { if (it[book] == page) it - book else it }
            }
        }
    }

    /**
     * Returns right away. The page is for the server that's in use now, and never goes to one the user signs in to later.
     * It's lost if the user signs out before it's sent, because Komga then forgets the app's key.
     */
    fun save(bookId: String, page: Int) = change(bookId, page)

    /** Makes Komga forget how far the book was read. Otherwise this is like [save]. */
    fun markUnread(bookId: String) = change(bookId, page = null)

    private fun change(bookId: String, page: Int?) {
        val book = Book(server() ?: return, bookId)
        unsent.update { it + (book to page) }
    }

    /** Waits until Komga has the last change to this book, or to every book, or it couldn't be sent. */
    suspend fun awaitSent(bookId: String? = null) {
        unsent.first { books -> books.keys.none { bookId == null || it.id == bookId } }
    }

    companion object {
        /** Turning pages quickly makes one request in this time, not one for each page. */
        private val PAUSE = 1.seconds
    }
}
