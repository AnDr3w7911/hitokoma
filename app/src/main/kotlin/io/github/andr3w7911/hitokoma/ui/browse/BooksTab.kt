package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary

/** Every book in a [library], whatever its series. [libraryName] tells which one a book is in, if they're all shown. */
@Composable
fun BooksTab(
    library: PickedLibrary,
    libraryName: (libraryId: String) -> String?,
    insets: PaddingValues,
    onOpen: (book: KomgaBook, incognito: Boolean) -> Unit,
) = BookGrid(
    list = BookList.InLibrary(library),
    caption = { bookCaption(it, detail(it), libraryName(it.libraryId)) },
    emptyText = stringResource(if (library.id == null) R.string.all_libraries_empty else R.string.library_empty),
    onOpen = onOpen,
    insets = insets,
)
