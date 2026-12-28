package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.ui.Action
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.LoadedList

/** Several [CoverRow]s below each other. They get the space to leave at their sides. */
@Composable
fun CoverRows(insets: PaddingValues, modifier: Modifier = Modifier, rows: @Composable (sides: PaddingValues) -> Unit) {
    val direction = LocalLayoutDirection.current
    val sides = PaddingValues(
        start = insets.calculateStartPadding(direction) + 16.dp,
        end = insets.calculateEndPadding(direction) + 16.dp,
    )
    // Not a lazy column. That keeps its place when a row comes in above it, and would hide what the user just read.
    Column(
        modifier
            .fillMaxSize() // Otherwise, it only scrolls where there are covers.
            .verticalScroll(rememberScrollState())
            .padding(top = insets.calculateTopPadding() + 8.dp, bottom = insets.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { rows(sides) }
}

/**
 * Covers that scroll sideways, below a [title]. If they're only the start of a longer list, there's a button for all of
 * them. If there's something wrong, it says so. It's left out if there are none.
 */
@Composable
fun <T> CoverRow(
    title: String,
    list: LoadedList<Covered<T>>,
    id: (T) -> String,
    caption: @Composable (T) -> Caption,
    visit: String,
    padding: PaddingValues,
    onOpen: (T) -> Unit,
    onShowAll: () -> Unit = {},
    onRetry: () -> Unit = {},
    detailLines: Int = 1,
    hasNotes: Boolean = false,
    actions: @Composable (T) -> List<Action> = { emptyList() },
) {
    val error = list.error
    if (list.items.isEmpty() && list.complete) return
    Column(Modifier.semantics { isTraversalGroup = true }) {
        Row(Modifier.padding(padding)) {
            Text(
                title,
                Modifier.weight(1f).alignByBaseline().padding(bottom = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            if (list.items.isNotEmpty() && !list.complete) {
                val label = stringResource(R.string.show_all_of, title)
                TextButton(
                    onClick = dropUnlessResumed(block = onShowAll),
                    modifier = Modifier.alignByBaseline().semantics { contentDescription = label },
                ) {
                    Text(stringResource(R.string.show_all))
                }
            }
        }
        if (list.items.isEmpty()) {
            if (error != null) CenteredError(error, onRetry = onRetry) else CenteredProgress(Modifier.height(80.dp))
            return@Column
        }
        val row = rememberLazyListState()
        // A row that's at its start stays there when a book comes in first. Otherwise, that one would be out of sight.
        SideEffect {
            if (row.firstVisibleItemIndex == 0 && row.firstVisibleItemScrollOffset == 0) row.requestScrollToItem(0)
        }
        LazyRow(
            // Otherwise, its height would change while it's scrolled.
            modifier = Modifier.heightIn(min = coverCellHeight(COVER_WIDTH, detailLines, hasNotes)),
            state = row,
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(list.items, key = { id(it.item) }) {
                CoverCell(
                    it.coverUrl,
                    visit,
                    caption(it.item),
                    onClick = { onOpen(it.item) },
                    modifier = Modifier.width(COVER_WIDTH),
                    detailLines = detailLines,
                    actions = actions(it.item),
                )
            }
        }
    }
}

private val COVER_WIDTH = 112.dp
