package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.ui.Action
import io.github.andr3w7911.hitokoma.ui.TitleBar
import io.github.andr3w7911.hitokoma.ui.markActions
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The books in a series. */
@Composable
fun BooksScreen(
    seriesId: String,
    title: String,
    rightToLeft: Boolean,
    onOpen: (book: KomgaBook, incognito: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(topBar = { TitleBar(title, onBack) }) { insets ->
        BookGrid(
            list = BookList.InSeries(seriesId),
            caption = { Caption(it.metadata.title, detail(it), enabled = it.hasPages, progress = readPart(it)) },
            emptyText = stringResource(R.string.books_empty),
            onOpen = onOpen,
            insets = insets,
            rightToLeft = rightToLeft,
        )
    }
}

/** The covers of the books in a [list], which shows how far the user got when they come back from one. */
@Composable
fun BookGrid(
    list: BookList,
    caption: @Composable (KomgaBook) -> Caption,
    emptyText: String,
    onOpen: (book: KomgaBook, incognito: Boolean) -> Unit,
    insets: PaddingValues,
    rightToLeft: Boolean = false,
    // With a key, because one tab shows the books of several libraries.
    model: BooksViewModel = koinViewModel(key = "books $list") { parametersOf(list) },
) = BookGrid(model.books, caption, emptyText, onOpen, insets, rightToLeft)

@Composable
fun BookGrid(
    books: BookLoader,
    caption: @Composable (KomgaBook) -> Caption,
    emptyText: String,
    onOpen: (book: KomgaBook, incognito: Boolean) -> Unit,
    insets: PaddingValues,
    rightToLeft: Boolean = false,
) {
    val shown by books.state.collectAsStateWithLifecycle()
    // Not before the reader is gone, because it may still save a page when it goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { books.onShown() }
    CoverGrid(
        list = shown,
        id = { it.id },
        caption = caption,
        emptyText = emptyText,
        onOpen = { onOpen(it, false) },
        onLoadMore = books::loadMore,
        insets = insets,
        rightToLeft = rightToLeft,
        actions = { bookActions(it, { onOpen(it, true) }, { books.markRead(it) }, { books.markUnread(it) }) },
    )
}

/** What the user can do with a book that isn't open, other than reading it. */
@Composable
fun bookActions(book: KomgaBook, onReadIncognito: () -> Unit, onMarkRead: () -> Unit, onMarkUnread: () -> Unit) =
    listOf(Action(stringResource(R.string.read_incognito), dropUnlessResumed(block = onReadIncognito))) +
        markActions(book.readProgress, onMarkRead, onMarkUnread)

/**
 * For a book among those of other series. The series comes first, because a title such as "Volume 1" says little. If both
 * have the same title, it's there once. The [more] lines come below that.
 *
 * The bar on the cover fills from the left for manga too, because Komga doesn't send the reading direction with a book.
 */
fun bookCaption(book: KomgaBook, vararg more: String?) = Caption(
    title = book.seriesTitle,
    detail = listOfNotNull(book.metadata.title.takeIf { it != book.seriesTitle }, *more).joinToString("\n"),
    enabled = book.hasPages,
    progress = readPart(book),
)

/** How much was read of a book that's started but not finished. */
fun readPart(book: KomgaBook): Float? {
    val saved = book.readProgress ?: return null
    return if (saved.completed || !book.hasPages) null else saved.page.toFloat() / book.media.pagesCount
}

/** How many pages a book has, or how far the user got. */
@Composable
fun detail(book: KomgaBook): String {
    val progress = book.readProgress
    val pages = book.media.pagesCount
    return when {
        !book.hasPages -> stringResource(R.string.book_no_pages)
        progress == null -> pluralStringResource(R.plurals.book_pages, pages, pages)
        progress.completed -> stringResource(R.string.book_read)
        else -> stringResource(R.string.book_in_progress, progress.page, pages)
    }
}
