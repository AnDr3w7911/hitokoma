package io.github.andr3w7911.hitokoma.ui.read

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.reader.ReaderPage
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.Loader
import kotlinx.coroutines.launch

/** A book's pages, and the index of the one to open it at. */
data class OpenBook(val pages: List<ReaderPage>, val start: Int)

/** When reading [incognito], nothing about it goes to Komga. */
class ReaderViewModel(
    private val bookId: String,
    private val incognito: Boolean,
    api: KomgaApi,
    private val progress: ProgressSaver,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    /** How far Komga has that the book was read. Only the first page the user turns to counts before it's saved. */
    var saved by mutableStateOf<KomgaBook.ReadProgress?>(null)
        private set

    private val loader = Loader(viewModelScope) {
        // When a book is reopened right away, Komga may not have its last page yet.
        progress.awaitSent(bookId, limit = ProgressSaver.OPENING_LIMIT)
        val saved = api.book(bookId).readProgress
        val pages = api.pages(bookId).map { ReaderPage(it.number, api.pageUrl(bookId, it)) }
        // A book that was read starts over. The saved page can be past the end if the file was replaced.
        val start = if (saved == null || saved.completed) 0 else pages.indexOfLast { it.number <= saved.page }
        this.saved = saved
        OpenBook(pages, start.coerceAtLeast(0))
    }
    val state = loader.state

    init {
        viewModelScope.launch {
            progress.savedPages.collect { (id, page) ->
                if (id == bookId && page == unsaved) unsaved = null
                val pages = (state.value as? Load.Ready)?.value?.pages
                if (id == bookId && pages != null) saved = KomgaBook.ReadProgress(page, page == pages.lastOrNull()?.number)
            }
        }
    }

    private var shown: Int? = null

    /** The last page given to [progress], until Komga has it or the user leaves. */
    private var unsaved: Int? = null

    /** True once the user marked the book as read or unread. A page would undo that, so none is saved while it closes. */
    private var marked = false

    /**
     * True once the user got to the end. Looking back from there leaves the book read, for as long as it stays open. That
     * includes when Android closes the app in the background and restores it.
     */
    private var finished: Boolean
        get() = savedState["finished"] ?: false
        set(value) {
            savedState["finished"] = value
        }

    fun retry() = loader.load()

    /**
     * Saves the page, unless the book was only opened there. That isn't reading yet, except when it has no other page.
     *
     * The first call has to be for the page the user starts at. It isn't saved, so without that call the first page they
     * turn to would be lost.
     */
    fun onPageShown(index: Int) {
        if (incognito || marked) return
        val book = (state.value as? Load.Ready)?.value ?: return
        val page = book.pages.getOrNull(index)?.number ?: return
        val before = shown
        shown = page
        val turned = page != before && (before != null || book.pages.size == 1)
        val atEnd = index == book.pages.lastIndex
        if (turned && (atEnd || !finished)) {
            progress.save(bookId, page)
            unsaved = page
            if (saved == null) saved = KomgaBook.ReadProgress(page, completed = false)
        }
        if (turned && atEnd) finished = true
    }

    /**
     * Saves the page the user leaves at, which is null while they still hold it. If Komga doesn't have the last page yet,
     * this tries once more, because no other may follow. Not again later: another device may have got further by then.
     *
     * It has to be called before the list is shown again. The list only waits for pages that are already on their way, and
     * would show an older one.
     */
    fun onLeave(index: Int?) {
        index?.let { onPageShown(it) }
        val page = unsaved ?: return
        unsaved = null
        if (!marked) progress.save(bookId, page)
    }

    /** The book has to be closed after this, like after [markUnread]. */
    fun markRead() {
        marked = true
        progress.markRead(bookId)
    }

    fun markUnread() {
        marked = true
        progress.markUnread(bookId)
    }
}
