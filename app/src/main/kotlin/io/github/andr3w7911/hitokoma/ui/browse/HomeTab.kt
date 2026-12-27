package io.github.andr3w7911.hitokoma.ui.browse

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.Action
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.Load
import org.koin.compose.viewmodel.koinViewModel
import java.util.UUID

/** The tab the app opens at, with what the user most likely wants from all their libraries. */
@Composable
fun HomeTab(
    insets: PaddingValues,
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    model: HomeViewModel = koinViewModel(),
) {
    val state by model.state.collectAsStateWithLifecycle()
    // Not before the reader is gone, because it may still save a page when it goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.load() }
    val modifier = Modifier.padding(insets)
    when (val now = state) {
        Load.Loading -> CenteredProgress(modifier)
        is Load.Failed -> CenteredError(now.error, modifier, onRetry = model::load)
        is Load.Ready ->
            if (now.value.isEmpty) {
                CenteredMessage(stringResource(R.string.home_empty), modifier, onRetry = model::load)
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
    // Covers in memory are used without asking the server, for as long as Home stays open. They may change later.
    val visit = rememberSaveable { UUID.randomUUID().toString() }
    val direction = LocalLayoutDirection.current
    val sides = PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp,
        end = insets.calculateEndPadding(direction) + 16.dp,
    )

    @Composable
    fun BookRow(@StringRes title: Int, books: List<Covered<KomgaBook>>) = CoverRow(
        title = stringResource(title),
        items = books,
        id = { it.id },
        caption = { bookCaption(it) },
        visit = visit,
        padding = sides,
        onOpen = { onOpenBook(it, false) },
        actions = { bookActions(it, { onOpenBook(it, true) }, { model.markRead(it) }, { model.markUnread(it) }) },
    )

    @Composable
    fun SeriesRow(@StringRes title: Int, series: List<Covered<KomgaSeries>>) = CoverRow(
        title = stringResource(title),
        items = series,
        id = { it.id },
        caption = { seriesCaption(it) },
        visit = visit,
        padding = sides,
        onOpen = onOpenSeries,
    )

    // Not a lazy column. That keeps its place when a row comes in above it, and would hide what the user just read.
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(top = insets.calculateTopPadding() + 8.dp, bottom = insets.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BookRow(R.string.home_started, rows.started)
        BookRow(R.string.home_next, rows.next)
        BookRow(R.string.home_added, rows.added)
        SeriesRow(R.string.home_recent_series, rows.recentSeries)
        SeriesRow(R.string.home_discover, rows.discover)
        BookRow(R.string.home_finished, rows.finished)
    }
}

/**
 * The series comes first, because a title such as "Volume 1" says little. A book that's alone in its series has one title.
 * The bar on the cover fills from the left for manga too, because Komga doesn't send the reading direction with a book.
 */
private fun bookCaption(book: KomgaBook) = Caption(
    title = book.seriesTitle,
    detail = book.metadata.title.takeIf { it != book.seriesTitle }.orEmpty(),
    progress = readPart(book),
)

/** Covers that scroll sideways, below a [title]. It's left out if there are none. */
@Composable
private fun <T> CoverRow(
    title: String,
    items: List<Covered<T>>,
    id: (T) -> String,
    caption: @Composable (T) -> Caption,
    visit: String,
    padding: PaddingValues,
    onOpen: (T) -> Unit,
    actions: @Composable (T) -> List<Action> = { emptyList() },
) {
    if (items.isEmpty()) return
    val row = rememberLazyListState()
    // A row that's at its start stays there when a book comes in first. Otherwise, that one would be out of sight.
    SideEffect {
        if (row.firstVisibleItemIndex == 0 && row.firstVisibleItemScrollOffset == 0) row.requestScrollToItem(0)
    }
    Column(Modifier.semantics { isTraversalGroup = true }) {
        Text(
            title,
            Modifier.padding(padding).padding(bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(
            // Otherwise, its height would change while it's scrolled.
            modifier = Modifier.heightIn(min = coverCellHeight(COVER_WIDTH)),
            state = row,
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { id(it.item) }) {
                CoverCell(
                    it.coverUrl,
                    visit,
                    caption(it.item),
                    onClick = { onOpen(it.item) },
                    modifier = Modifier.width(COVER_WIDTH),
                    detailLines = 1, // As `coverCellHeight` expects.
                    actions = actions(it.item),
                )
            }
        }
    }
}

private val COVER_WIDTH = 112.dp
