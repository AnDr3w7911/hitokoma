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

    /** The page the user got to in each book, or null if they marked it as unread, until Komga has it. */
    private val unsent = MutableStateFlow(emptyMap<Book, Int?>())

    private val _unreadFailed = MutableStateFlow(false)

    /** True if a book couldn't be marked as unread, until the user has seen that. */
    val unreadFailed = _unreadFailed.asStateFlow()

    init {
        scope.launch {
            while (true) {
                val waiting = unsent.first { it.isNotEmpty() }
                // Marking a book as unread happens once, and the user is waiting to see it in the list.
                if (null !in waiting.values) delay(PAUSE)
                val (book, page) = unsent.value.entries.first()
                try {
                    if (page != null) api.saveProgress(book.server, book.id, page) else api.clearProgress(book.server, book.id)
                } catch (_: KomgaException) {
                    // Reading goes on, so for a page the next one is a new chance.
                    if (page == null && book.server == server()) _unreadFailed.value = true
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

    /** Makes Komga forget how far the book was read. This is like [save], but [unreadFailed] tells if it didn't work. */
    fun markUnread(bookId: String) = change(bookId, page = null)

    fun onUnreadFailureSeen() {
        _unreadFailed.value = false
    }

    private fun change(bookId: String, page: Int?) {
        val book = Book(server() ?: return, bookId)
        unsent.update { it + (book to page) }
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
