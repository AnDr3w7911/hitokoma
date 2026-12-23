package io.github.andr3w7911.hitokoma.ui.read

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.reader.ReaderPage
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.Loader

/** A book's pages, and the index of the one to open it at. */
data class OpenBook(val pages: List<ReaderPage>, val start: Int)

class ReaderViewModel(private val bookId: String, api: KomgaApi, private val progress: ProgressSaver) : ViewModel() {
    private val loader = Loader(viewModelScope) {
        progress.awaitSent(bookId) // When a book is reopened right away, Komga may not have its last page yet.
        val saved = api.book(bookId).readProgress
        val pages = api.pages(bookId).map { ReaderPage(it.number, api.pageUrl(bookId, it)) }
        // A book that was read starts over. The saved page can be past the end if the file was replaced.
        val start = if (saved == null || saved.completed) 0 else pages.indexOfLast { it.number <= saved.page }
        OpenBook(pages, start.coerceAtLeast(0))
    }
    val state = loader.state

    private var shown: Int? = null

    fun retry() = loader.load()

    /** Saves the page, unless the book was only opened there. That isn't reading yet, except when it has no other page. */
    fun onPageShown(index: Int) {
        val pages = (state.value as? Load.Ready)?.value?.pages ?: return
        val page = pages.getOrNull(index)?.number ?: return
        val before = shown
        shown = page
        if (page != before && (before != null || pages.size == 1)) progress.save(bookId, page)
    }
}
