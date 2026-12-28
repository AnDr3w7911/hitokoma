package io.github.andr3w7911.hitokoma.ui.browse

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.LoadedList
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * The tab the app opens at, with what the user most likely wants from a [library]. Whenever that's loaded, [onLoad] can
 * load what else is missing.
 */
@Composable
fun HomeTab(
    library: PickedLibrary,
    insets: PaddingValues,
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onLoad: () -> Unit,
    // With a key, because each library has its own rows.
    model: HomeViewModel = koinViewModel(key = "home in $library") { parametersOf(library) },
) {
    val load = {
        model.load()
        onLoad()
    }
    val state by model.state.collectAsStateWithLifecycle()
    // Not before the reader is gone, because it may still save a page when it goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { load() }
    val modifier = Modifier.padding(insets)
    when (val now = state) {
        Load.Loading -> CenteredProgress(modifier)
        is Load.Failed -> CenteredError(now.error, modifier, onRetry = load)
        is Load.Ready ->
            if (now.value.isEmpty) {
                CenteredMessage(stringResource(R.string.home_empty), modifier, onRetry = load)
            } else {
                Rows(now.value, insets, onOpenBook, onOpenSeries, model)
            }
    }
}

@Composable
private fun Rows(
    rows: HomeRows,
    insets: PaddingValues,
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    model: HomeViewModel,
) {
    @Composable
    fun BookRow(@StringRes title: Int, books: List<Covered<KomgaBook>>, sides: PaddingValues) = CoverRow(
        title = stringResource(title),
        list = LoadedList(books, complete = true),
        id = { it.id },
        caption = { bookCaption(it) },
        visit = rows.visit,
        padding = sides,
        onOpen = { onOpenBook(it, false) },
        actions = { bookActions(it, { onOpenBook(it, true) }, { model.markRead(it) }, { model.markUnread(it) }) },
    )

    @Composable
    fun SeriesRow(@StringRes title: Int, series: List<Covered<KomgaSeries>>, sides: PaddingValues) = CoverRow(
        title = stringResource(title),
        list = LoadedList(series, complete = true),
        id = { it.id },
        caption = { seriesCaption(it) },
        visit = rows.visit,
        padding = sides,
        onOpen = onOpenSeries,
    )

    CoverRows(insets) { sides ->
        BookRow(R.string.home_started, rows.started, sides)
        BookRow(R.string.home_next, rows.next, sides)
        BookRow(R.string.home_added, rows.added, sides)
        SeriesRow(R.string.home_recent_series, rows.recentSeries, sides)
        SeriesRow(R.string.home_discover, rows.discover, sides)
        BookRow(R.string.home_finished, rows.finished, sides)
    }
}
