package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.TitleBar
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun SeriesScreen(
    libraryId: String,
    title: String,
    onOpen: (KomgaSeries) -> Unit,
    onBack: () -> Unit,
    model: SeriesViewModel = koinViewModel { parametersOf(libraryId) },
) {
    val list by model.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { TitleBar(title, onBack) }) { insets ->
        CoverGrid(
            list = list,
            id = { it.id },
            caption = { seriesCaption(it) },
            emptyText = stringResource(R.string.series_empty),
            onOpen = onOpen,
            onLoadMore = model::loadMore,
            insets = insets,
        )
    }
}

@Composable
fun seriesCaption(series: KomgaSeries) =
    Caption(series.metadata.title, pluralStringResource(R.plurals.series_books, series.booksCount, series.booksCount))
