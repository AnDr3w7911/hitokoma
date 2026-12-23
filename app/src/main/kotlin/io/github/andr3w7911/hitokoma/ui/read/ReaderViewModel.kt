package io.github.andr3w7911.hitokoma.ui.read

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.reader.ReaderPage
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.Loader

/** A book's pages, the index of the one to open it at, and whether it was [read] before. */
data class OpenBook(val pages: List<ReaderPage>, val start: Int, val read: Boolean)

class ReaderViewModel(private val bookId: String, api: KomgaApi, private val progress: ProgressSaver) : ViewModel() {
    private val loader = Loader(viewModelScope) {
        progress.awaitSent(bookId) // When a book is reopened right away, Komga may not have its last page yet.
        val saved = api.book(bookId).readProgress
        val pages = api.pages(bookId).map { ReaderPage(it.number, api.pageUrl(bookId, it)) }
        // A book that was read starts over. The saved page can be past the end if the file was replaced.
        val read = saved?.completed == true
        val start = if (saved == null || read) 0 else pages.indexOfLast { it.number <= saved.page }
        OpenBook(pages, start.coerceAtLeast(0), read)
    }
    val state = loader.state

    private var shown: Int? = null

    /** True once the user got to the end. Looking back from there leaves the book read, for as long as it stays open. */
    private var finished = false

    fun retry() = loader.load()

    /** Saves the page, unless the book was only opened there. That isn't reading yet, except when it has no other page. */
    fun onPageShown(index: Int) {
        val book = (state.value as? Load.Ready)?.value ?: return
        val page = book.pages.getOrNull(index)?.number ?: return
        val before = shown
        shown = page
        val turned = page != before && (before != null || book.pages.size == 1)
        val atEnd = index == book.pages.lastIndex
        if (turned && (atEnd || !finished)) progress.save(bookId, page)
        // Android can restore a book at its last page, which was then read before.
        if (atEnd && (turned || book.read)) finished = true
    }
}
