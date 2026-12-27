package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Saves in Komga how far books were read. It sends one change at a time, and only the newest of each book, so that an
 * older page doesn't arrive after a newer one. That can still happen if the server only gets to a page after the app gave
 * up on it. A change that can't be sent is dropped, unless [save] was called again meanwhile. Once Komga has marked a
 * book as read or unread, [places] forgets its panel.
 *
 * [scope] has to outlive the reader, because the last page is sent after the user has left it.
 */
class ProgressSaver(
    private val api: KomgaApi,
    private val places: ReadingPlaces,
    private val server: () -> KomgaServer?,
    scope: CoroutineScope,
) {
    private data class Book(val server: KomgaServer, val id: String)

    private sealed interface Change {
        /** Not a data class: asking for the same page again is another try, in case the one that's under way fails. */
        class Page(val number: Int, val leftAt: LeftAt?) : Change
        data object Read : Change
        data object Unread : Change
    }

    /** The book and page that were sent last, until Komga confirms that. */
    @Volatile
    private var unconfirmed: Pair<String, Int>? = null

    /** The last change to each book, until Komga has it. */
    private val unsent = MutableStateFlow(emptyMap<Book, Change>())

    private val _touchedBooks = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 64, DROP_OLDEST)

    /**
     * The ID of a book each time the user opens it, or the app changes how far it was read. Komga doesn't have that
     * change yet by then. It starts with the last one, for a list that's made after that.
     */
    val touchedBooks = _touchedBooks.asSharedFlow()

    /** The books with a change that Komga doesn't have yet. */
    val unsentBooks get() = unsent.value.keys.map { it.id }.toSet()

    private val _markFailure = MutableStateFlow<KomgaException?>(null)

    private val _savedPages = MutableSharedFlow<Pair<String, Int>>(extraBufferCapacity = 1, onBufferOverflow = DROP_OLDEST)

    /** The book and the page each time Komga has saved one. */
    val savedPages = _savedPages.asSharedFlow()

    /** Why a book couldn't be marked as read or unread, until the user has seen it. */
    val markFailure = _markFailure.asStateFlow()

    init {
        scope.launch {
            while (true) {
                unsent.first { it.isNotEmpty() }
                // Marking a book as read or unread ends the pause, because the user is waiting to see it in the list.
                withTimeoutOrNull(PAUSE) { unsent.first { books -> books.values.any { it !is Change.Page } } }
                val (book, change) = unsent.value.entries.first()
                val sent = try {
                    val overtaken = change is Change.Page && isOvertaken(book, change)
                    if (!overtaken) send(book, change)
                    !overtaken
                } catch (e: KomgaException) {
                    // For a page, turning to the next one or leaving the book is a new chance.
                    if (change !is Change.Page && book.server == server()) _markFailure.value = e
                    false
                }
                // The user may have got further while this was being sent.
                unsent.update { books ->
                    val newest = books[book]
                    val isSamePage = change is Change.Page && newest is Change.Page && newest.number == change.number
                    if (newest === change || sent && isSamePage) books - book else books
                }
            }
        }
    }

    private suspend fun send(book: Book, change: Change) {
        when (change) {
            is Change.Page -> {
                unconfirmed = book.id to change.number
                api.saveProgress(book.server, book.id, change.number)
                _savedPages.emit(book.id to change.number)
                unconfirmed = null
            }
            Change.Read -> api.markRead(book.server, book.id)
            Change.Unread -> api.clearProgress(book.server, book.id)
        }
        if (change !is Change.Page) places.forget(book.id)
    }

    /** Whether another device got further than [page] since the user left the book open. */
    private suspend fun isOvertaken(book: Book, page: Change.Page): Boolean {
        val leftAt = page.leftAt ?: return false
        val now = api.book(book.id, book.server).readProgress ?: return false
        return !leftAt.explains(now) && now.page > (leftAt.page ?: page.number)
    }

    /**
     * Returns right away. The page is for the server that's in use now, and never goes to one the user signs in to later.
     * It's lost if the user signs out before it's sent, because Komga then forgets the app's key.
     *
     * [leftAt] is for a book that was left open. If another device has got further since, the page isn't saved.
     */
    fun save(bookId: String, page: Int, leftAt: LeftAt? = null) = change(bookId, Change.Page(page, leftAt))

    /** This is like [save], but [markFailure] tells if it didn't work. */
    fun markRead(bookId: String) = change(bookId, Change.Read)

    /** Makes Komga forget how far the book was read. Otherwise this is like [markRead]. */
    fun markUnread(bookId: String) = change(bookId, Change.Unread)

    fun onMarkFailureSeen() {
        _markFailure.value = null
    }

    /**
     * The page of this book that was sent last, if Komga hasn't confirmed it. It may still get there, or have got there
     * although no answer came back.
     */
    fun unconfirmed(bookId: String): Int? = unconfirmed?.takeIf { it.first == bookId }?.second

    private fun change(bookId: String, change: Change) {
        val book = Book(server() ?: return, bookId)
        unsent.update { it + (book to change) }
        _touchedBooks.tryEmit(bookId)
    }

    /** The reader may find out that another device got further, so the lists have to ask about the book after that. */
    fun onOpened(bookId: String) {
        _touchedBooks.tryEmit(bookId)
    }

    /**
     * Waits until Komga has the last change to this book, or to every book, or it couldn't be sent. Something the user
     * waits for needs a [limit], because finding out that a server can't be reached takes long. False if that was reached.
     */
    suspend fun awaitSent(bookId: String? = null, limit: Duration = Duration.INFINITE): Boolean =
        withTimeoutOrNull(limit) { unsent.first { books -> books.keys.none { bookId == null || it.id == bookId } } } != null

    companion object {
        /** Turning pages quickly makes one request in this time, not one for each page. */
        private val PAUSE = 1.seconds

        /** How long opening a book or a list waits for a change that's being sent. Usually it's sent much sooner. */
        val OPENING_LIMIT = 5.seconds
    }
}

/**
 * What Komga [had] when the user left a book open, which is null if it wasn't started. The app may also have [sent]
 * pages that Komga hadn't confirmed yet. Any of them can be the one it has now. Pages the user only turned past don't
 * belong there, because another device that got to one would be taken for this one.
 *
 * Another device got further if it's past [page]. That isn't always the page that's saved, because the user may have gone
 * to another part of the book. It's null if they left before they saw the book.
 */
@Serializable
data class LeftAt(val had: KomgaBook.ReadProgress?, val sent: List<Int> = emptyList(), val page: Int? = null) {
    /** False if Komga has [now] because of another device. A page doesn't tell, because a book can be read again. */
    fun explains(now: KomgaBook.ReadProgress): Boolean {
        val savedSince = had?.lastModified != null && had.lastModified != now.lastModified
        return now.page in sent || now.page == had?.page && !savedSince
    }
}
