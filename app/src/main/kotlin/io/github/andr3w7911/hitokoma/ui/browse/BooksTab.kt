package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.ListOrder
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** Every book in a [library], whatever its series. [libraryName] tells which one a book is in, if they're all shown. */
@Composable
fun BooksTab(
    library: PickedLibrary,
    libraryName: (libraryId: String) -> String?,
    insets: PaddingValues,
    onOpen: (book: KomgaBook, incognito: Boolean) -> Unit,
    // With a key, because each library has its own list.
    model: LibraryBooksViewModel = koinViewModel(key = "books in $library") { parametersOf(library) },
) {
    val choice by model.choice.collectAsStateWithLifecycle()
    ChosenList(choice, ORDERS, onChoose = model::choose, insets) { shown, belowChips ->
        BookGrid(
            books = model.books,
            caption = { bookCaption(it, detail(it), libraryName(it.libraryId)) },
            emptyText = emptyText(library, shown.filter),
            onOpen = onOpen,
            insets = belowChips,
            onShowEverything = showEverything(shown, model::choose),
        )
    }
}

/** Not by when they were updated: Komga changes that date for every book of a series when one is added to it. */
private val ORDERS = mapOf(
    ListOrder.Title to R.string.series,
    ListOrder.Added to R.string.order_added,
    ListOrder.Released to R.string.order_released,
)
