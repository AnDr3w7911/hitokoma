package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
    SeriesGrid(
        series = model.series,
        libraryName = libraryName,
        emptyText = stringResource(if (library.id == null) R.string.all_libraries_empty else R.string.library_empty),
        onOpen = onOpen,
        insets = insets,
    )
}

/** The covers of some [series], which show how many books were read when the user comes back from one. */
@Composable
fun SeriesGrid(
    series: SeriesLoader,
    libraryName: (libraryId: String) -> String?,
    emptyText: String,
    onOpen: (KomgaSeries) -> Unit,
    insets: PaddingValues,
) {
    val shown by series.state.collectAsStateWithLifecycle()
    // Not before the reader is gone, because it may still save a page when it goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { series.onShown() }
    CoverGrid(
        list = shown,
        id = { it.id },
        caption = { seriesCaption(it, libraryName(it.libraryId)) },
        emptyText = emptyText,
        onOpen = onOpen,
        onLoadMore = series::loadMore,
        insets = insets,
    )
}

/** The bar on the cover fills from the left for manga too, like the one on a book among those of other series. */
@Composable
fun seriesCaption(series: KomgaSeries, libraryName: String? = null) = Caption(
    title = series.metadata.title,
    detail = listOfNotNull(detail(series), libraryName).joinToString("\n"),
    readState = series.readState,
)

/** How many books a series has, and how many of them were read while the user is in the middle of it. */
@Composable
private fun detail(series: KomgaSeries): String {
    val books = series.booksCount
    return when (series.readState) {
        is ReadState.Started ->
            pluralStringResource(R.plurals.series_in_progress, books, series.booksReadCount, books)
        else -> bookCount(books)
    }
}
