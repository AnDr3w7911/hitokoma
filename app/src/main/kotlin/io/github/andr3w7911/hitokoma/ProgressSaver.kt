package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Saves in Komga how far books were read. It sends one change at a time, and only the newest of each book, so an older
 * page never arrives after a newer one. A change that can't be sent is dropped.
 *
 * [scope] has to outlive the reader, because the last page is sent after the user has left it.
 */
class ProgressSaver(private val api: KomgaApi, private val server: () -> KomgaServer?, scope: CoroutineScope) {
    private data class Book(val server: KomgaServer, val id: String)

    private sealed interface Change {
        data class Page(val number: Int) : Change
        data object Read : Change
        data object Unread : Change
    }

    /** The last change to each book, until Komga has it. */
    private val unsent = MutableStateFlow(emptyMap<Book, Change>())

    private val _markFailed = MutableStateFlow(false)

    /** True if a book couldn't be marked as read or unread, until the user has seen that. */
    val markFailed = _markFailed.asStateFlow()

    init {
        scope.launch {
            while (true) {
                val waiting = unsent.first { it.isNotEmpty() }
                // Marking a book as read or unread happens once, and the user is waiting to see it in the list.
                if (waiting.values.all { it is Change.Page }) delay(PAUSE)
                val (book, change) = unsent.value.entries.first()
                try {
                    when (change) {
                        is Change.Page -> api.saveProgress(book.server, book.id, change.number)
                        Change.Read -> api.markRead(book.server, book.id)
                        Change.Unread -> api.clearProgress(book.server, book.id)
                    }
                } catch (_: KomgaException) {
                    // Reading goes on, so for a page the next one is a new chance.
                    if (change !is Change.Page && book.server == server()) _markFailed.value = true
                }
                // The user may have got further while this was being sent.
                unsent.update { if (it[book] == change) it - book else it }
            }
        }
    }

    /**
     * Returns right away. The page is for the server that's in use now, and never goes to one the user signs in to later.
     * It's lost if the user signs out before it's sent, because Komga then forgets the app's key.
     */
    fun save(bookId: String, page: Int) = change(bookId, Change.Page(page))

    /** This is like [save], but [markFailed] tells if it didn't work. */
    fun markRead(bookId: String) = change(bookId, Change.Read)

    /** Makes Komga forget how far the book was read. Otherwise this is like [markRead]. */
    fun markUnread(bookId: String) = change(bookId, Change.Unread)

    fun onMarkFailureSeen() {
        _markFailed.value = false
    }

    private fun change(bookId: String, change: Change) {
        val book = Book(server() ?: return, bookId)
        unsent.update { it + (book to change) }
    }

    /**
     * Waits until Komga has the last change to this book, or to every book, or it couldn't be sent. Something the user
     * waits for needs a [limit], because finding out that a server can't be reached takes long.
     */
    suspend fun awaitSent(bookId: String? = null, limit: Duration = Duration.INFINITE) {
        withTimeoutOrNull(limit) { unsent.first { books -> books.keys.none { bookId == null || it.id == bookId } } }
    }

    companion object {
        /** Turning pages quickly makes one request in this time, not one for each page. */
        private val PAUSE = 1.seconds

        /** How long opening a book or a list waits for a change that's being sent. Usually it's sent much sooner. */
        val OPENING_LIMIT = 5.seconds
    }
}
