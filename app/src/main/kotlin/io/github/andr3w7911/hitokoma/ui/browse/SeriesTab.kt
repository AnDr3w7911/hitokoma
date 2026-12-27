package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The series in a [library]. If that's all of them, [libraryName] tells which one a series is in. */
@Composable
fun SeriesTab(
    library: PickedLibrary,
    libraryName: (KomgaSeries) -> String?,
    insets: PaddingValues,
    onOpen: (KomgaSeries) -> Unit,
    // With a key, because each library has its own list.
    model: SeriesViewModel = koinViewModel(key = "series in $library") { parametersOf(library) },
) {
    val list by model.state.collectAsStateWithLifecycle()
    CoverGrid(
        list = list,
        id = { it.id },
        caption = { seriesCaption(it, if (library.id == null) libraryName(it) else null) },
        emptyText = stringResource(if (library.id == null) R.string.all_series_empty else R.string.series_empty),
        onOpen = onOpen,
        onLoadMore = model::loadMore,
        insets = insets,
    )
}

@Composable
fun seriesCaption(series: KomgaSeries, libraryName: String? = null): Caption {
    val books = pluralStringResource(R.plurals.series_books, series.booksCount, series.booksCount)
    return Caption(series.metadata.title, listOfNotNull(books, libraryName).joinToString("\n"))
}
