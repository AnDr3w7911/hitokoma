package io.github.andr3w7911.hitokoma.ui.browse

import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.TitleBar
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** What the search looks for. Each has its own row in the [SearchScreen], and its own [FoundScreen]. */
@Keep // Navigation looks it up by name.
enum class FoundKind(@StringRes val title: Int) {
    Series(R.string.series),
    Books(R.string.books),
    ReadLists(R.string.read_lists),
}

/** Everything of one [kind] with this [text] in its title, in every library. */
@Composable
fun FoundScreen(
    kind: FoundKind,
    text: String,
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onOpenReadList: (KomgaReadList) -> Unit,
    onBack: () -> Unit,
    model: FoundViewModel = koinViewModel { parametersOf(text) },
    librariesModel: LibrariesViewModel = koinViewModel(),
) {
    val libraries by librariesModel.state.collectAsStateWithLifecycle()
    // Without the names, the rest is still useful.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (libraries is Load.Failed) librariesModel.retry() }
    fun nameOf(libraryId: String) = (libraries as? Load.Ready)?.value?.nameOf(libraryId)
    val emptyText = stringResource(R.string.search_empty, text)
    val title = stringResource(R.string.search_all, stringResource(kind.title), text)
    Scaffold(topBar = { TitleBar(title, onBack) }) { insets ->
        when (kind) {
            FoundKind.Series -> {
                val series by model.found.series.state.collectAsStateWithLifecycle()
                CoverGrid(
                    list = series,
                    id = { it.id },
                    caption = { seriesCaption(it, nameOf(it.libraryId)) },
                    emptyText = emptyText,
                    onOpen = onOpenSeries,
                    onLoadMore = model.found.series::loadMore,
                    insets = insets,
                )
            }
            FoundKind.Books -> BookGrid(
                books = model.found.books,
                caption = { bookCaption(it, detail(it), nameOf(it.libraryId)) },
                emptyText = emptyText,
                onOpen = onOpenBook,
                insets = insets,
            )
            FoundKind.ReadLists -> {
                val readLists by model.found.readLists.state.collectAsStateWithLifecycle()
                CoverGrid(
                    list = readLists,
                    id = { it.id },
                    caption = { Caption(it.name, bookCount(it.bookIds.size)) },
                    emptyText = emptyText,
                    onOpen = onOpenReadList,
                    onLoadMore = model.found.readLists::loadMore,
                    insets = insets,
                )
            }
        }
    }
}
