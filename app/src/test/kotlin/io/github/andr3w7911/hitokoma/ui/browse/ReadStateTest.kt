package io.github.andr3w7911.hitokoma.ui.browse

import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadStateTest {
    private fun book(page: Int, pages: Int) = KomgaBook(
        id = "b",
        libraryId = "lib",
        seriesId = "s",
        seriesTitle = "S",
        media = KomgaBook.Media("READY", pages),
        metadata = KomgaBook.Metadata("B"),
        readProgress = KomgaBook.ReadProgress(page, completed = false),
    )

    @Test fun `a book is never more than read, also when its new file has fewer pages`() {
        assertEquals(ReadState.Started(0.5f), book(page = 2, pages = 4).readState)
        assertEquals(ReadState.Started(1f), book(page = 9, pages = 4).readState)
        assertEquals(ReadState.Started(0f), book(page = 9, pages = 0).readState)
    }

    @Test fun `a series without books isn't read`() {
        fun series(books: Int, read: Int, started: Int = 0) =
            KomgaSeries("s", "lib", books, read, started, KomgaSeries.Metadata("S"))
        assertEquals(null, series(books = 0, read = 0).readState)
        assertEquals(ReadState.Unread, series(books = 2, read = 0).readState)
        assertEquals(ReadState.Started(0f), series(books = 2, read = 0, started = 1).readState)
        assertEquals(ReadState.Started(0.5f), series(books = 2, read = 1).readState)
        assertEquals(ReadState.Finished, series(books = 2, read = 2).readState)
    }
}
