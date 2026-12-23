package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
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
    LaunchedEffect(model) { model.onShown() }
    Scaffold(topBar = { TitleBar(title, onBack) }) { insets ->
        CoverGrid(
            list = list,
            id = { it.id },
            caption = { Caption(it.metadata.title, detail(it), enabled = it.hasPages) },
            emptyText = stringResource(R.string.books_empty),
            onOpen = {
                model.onOpen(it)
                onOpen(it)
            },
            onLoadMore = model::loadMore,
            insets = insets,
        )
    }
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
