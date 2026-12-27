package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The series in a [library]. [libraryName] tells which library a series is in, if they're all shown. */
@Composable
fun SeriesTab(
    library: PickedLibrary,
    libraryName: (libraryId: String) -> String?,
    insets: PaddingValues,
    onOpen: (KomgaSeries) -> Unit,
    // With a key, because each library has its own list.
    model: SeriesViewModel = koinViewModel(key = "series in $library") { parametersOf(library) },
) {
    val list by model.state.collectAsStateWithLifecycle()
    CoverGrid(
        list = list,
        id = { it.id },
        caption = { seriesCaption(it, libraryName(it.libraryId)) },
        emptyText = stringResource(if (library.id == null) R.string.all_libraries_empty else R.string.library_empty),
        onOpen = onOpen,
        onLoadMore = model::loadMore,
        insets = insets,
    )
}

@Composable
fun seriesCaption(series: KomgaSeries, libraryName: String? = null) =
    Caption(series.metadata.title, listOfNotNull(bookCount(series.booksCount), libraryName).joinToString("\n"))
