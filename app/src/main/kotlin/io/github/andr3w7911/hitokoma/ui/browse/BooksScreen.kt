package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.ui.FailureDialog
import io.github.andr3w7911.hitokoma.ui.TitleBar
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun BooksScreen(
    seriesId: String,
    title: String,
    onOpen: (KomgaBook) -> Unit,
    onBack: () -> Unit,
    model: BooksViewModel = koinViewModel { parametersOf(seriesId) },
) {
    val list by model.state.collectAsStateWithLifecycle()
    // Not before the reader is gone, because it may still save a page when it goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onShown() }
    if (model.markUnreadFailed) {
        FailureDialog(
            title = stringResource(R.string.mark_unread_failed),
            text = stringResource(R.string.mark_unread_failed_help),
            onDismiss = model::onMarkUnreadFailureSeen,
        )
    }
    Scaffold(topBar = { TitleBar(title, onBack) }) { insets ->
        CoverGrid(
            list = list,
            id = { it.id },
            caption = { Caption(it.metadata.title, detail(it), enabled = it.hasPages, progress = readPart(it)) },
            emptyText = stringResource(R.string.books_empty),
            onOpen = {
                model.onOpen(it)
                onOpen(it)
            },
            onLoadMore = model::loadMore,
            insets = insets,
            action = { it.readProgress?.let { saved -> markUnreadLabel(saved) } },
            onAction = model::markUnread,
        )
    }
}

/** How much was read of a book that's started but not finished. */
private fun readPart(book: KomgaBook): Float? {
    val saved = book.readProgress ?: return null
    return if (saved.completed || !book.hasPages) null else saved.page.toFloat() / book.media.pagesCount
}

/** Komga does the same for both, but a book that was only started isn't read. */
@Composable
private fun markUnreadLabel(saved: KomgaBook.ReadProgress) =
    stringResource(if (saved.completed) R.string.mark_unread else R.string.reset_progress)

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
