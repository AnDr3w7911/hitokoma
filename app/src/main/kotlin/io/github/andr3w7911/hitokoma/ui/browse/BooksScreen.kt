package io.github.andr3w7911.hitokoma.ui.browse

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

@Composable
fun BooksScreen(
    seriesId: String,
    title: String,
    rightToLeft: Boolean,
    onOpen: (book: KomgaBook, incognito: Boolean) -> Unit,
    onBack: () -> Unit,
    model: BooksViewModel = koinViewModel { parametersOf(seriesId) },
) {
    val list by model.state.collectAsStateWithLifecycle()
    // Not before the reader is gone, because it may still save a page when it goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onShown() }
    Scaffold(topBar = { TitleBar(title, onBack) }) { insets ->
        CoverGrid(
            list = list,
            id = { it.id },
            caption = { Caption(it.metadata.title, detail(it), enabled = it.hasPages, progress = readPart(it)) },
            emptyText = stringResource(R.string.books_empty),
            onOpen = {
                model.onOpen(it)
                onOpen(it, false)
            },
            onLoadMore = model::loadMore,
            insets = insets,
            rightToLeft = rightToLeft,
            actions = { bookActions(it, { onOpen(it, true) }, { model.markRead(it) }, { model.markUnread(it) }) },
        )
    }
}

/** What the user can do with a book that isn't open, other than reading it. */
@Composable
fun bookActions(book: KomgaBook, onReadIncognito: () -> Unit, onMarkRead: () -> Unit, onMarkUnread: () -> Unit) =
    listOf(Action(stringResource(R.string.read_incognito), dropUnlessResumed(block = onReadIncognito))) +
        markActions(book.readProgress, onMarkRead, onMarkUnread)

/** How much was read of a book that's started but not finished. */
fun readPart(book: KomgaBook): Float? {
    val saved = book.readProgress ?: return null
    return if (saved.completed || !book.hasPages) null else saved.page.toFloat() / book.media.pagesCount
}

@Composable
private fun detail(book: KomgaBook): String {
    val progress = book.readProgress
    val pages = book.media.pagesCount
    return when {
        !book.hasPages -> stringResource(R.string.book_no_pages)
        progress == null -> pluralStringResource(R.plurals.book_pages, pages, pages)
        progress.completed -> stringResource(R.string.book_read)
        else -> stringResource(R.string.book_in_progress, progress.page, pages)
    }
}
