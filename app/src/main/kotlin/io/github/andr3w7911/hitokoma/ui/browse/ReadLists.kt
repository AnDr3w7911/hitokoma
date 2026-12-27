package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.TitleBar
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The read lists with a book in this [library]. */
@Composable
fun ReadListsTab(
    library: PickedLibrary,
    insets: PaddingValues,
    onOpen: (KomgaReadList) -> Unit,
    // With a key, because each library has its own list.
    model: ReadListsViewModel = koinViewModel(key = "read lists in $library") { parametersOf(library) },
) {
    val list by model.state.collectAsStateWithLifecycle()
    CoverGrid(
        list = list,
        id = { it.id },
        caption = { Caption(it.name, bookCount(it.bookIds.size)) },
        emptyText = stringResource(if (library.id == null) R.string.all_read_lists_empty else R.string.read_lists_empty),
        onOpen = onOpen,
        onLoadMore = model::loadMore,
        insets = insets,
    )
}

/**
 * The books in a read list, in its own order. All of them are there, also those from other libraries than the picked one,
 * because the order wouldn't make sense with some left out.
 */
@Composable
fun ReadListScreen(
    readListId: String,
    title: String,
    onOpen: (book: KomgaBook, incognito: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(topBar = { TitleBar(title, onBack) }) { insets ->
        BookGrid(
            list = BookList.InReadList(readListId),
            caption = { bookCaption(it, detail(it)) },
            emptyText = stringResource(R.string.read_list_empty),
            onOpen = onOpen,
            insets = insets,
        )
    }
}

@Composable
fun bookCount(count: Int): String = pluralStringResource(R.plurals.book_count, count, count)
