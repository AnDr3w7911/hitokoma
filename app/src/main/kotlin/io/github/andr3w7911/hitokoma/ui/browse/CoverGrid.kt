package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.LoadedList
import io.github.andr3w7911.hitokoma.ui.ReadBar
import java.util.UUID

/**
 * What a cell shows under its cover, and with [progress] a bar on it, from 0 to 1. A cell that isn't [enabled] is dimmed.
 * It can't be opened, and offers no actions.
 */
data class Caption(val title: String, val detail: String, val enabled: Boolean = true, val progress: Float? = null)

/** Something the user can do with a cell, other than opening it. */
class Action<T>(val label: String, val onClick: (T) -> Unit)

/**
 * Covers in a grid that asks for more as the user scrolls. Their bars fill in the direction the books are read. Pressing
 * and holding a cover offers its [actions], if it has any.
 */
@Composable
fun <T> CoverGrid(
    list: LoadedList<Covered<T>>,
    id: (T) -> String,
    caption: @Composable (T) -> Caption,
    emptyText: String,
    onOpen: (T) -> Unit,
    onLoadMore: () -> Unit,
    insets: PaddingValues,
    rightToLeft: Boolean = false,
    actions: @Composable (T) -> List<Action<T>> = { emptyList() },
) {
    // Covers in memory are used without asking the server, so only until the list is closed. They may change later.
    val visit = rememberSaveable { UUID.randomUUID().toString() }
    val error = list.error
    if (list.items.isEmpty()) {
        val modifier = Modifier.padding(insets)
        when {
            error != null -> CenteredError(error, modifier, onRetry = onLoadMore)
            list.complete -> CenteredMessage(emptyText, modifier)
            else -> CenteredProgress(modifier)
        }
        return
    }
    val direction = LocalLayoutDirection.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 104.dp),
        contentPadding = PaddingValues(
            start = insets.calculateStartPadding(direction) + 16.dp,
            top = insets.calculateTopPadding() + 8.dp,
            end = insets.calculateEndPadding(direction) + 16.dp,
            bottom = insets.calculateBottomPadding() + 16.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        itemsIndexed(list.items, key = { _, it -> id(it.item) }) { index, covered ->
            if (index >= list.items.size - LOAD_AHEAD && error == null) {
                LaunchedEffect(list.items.size) { onLoadMore() }
            }
            Box {
                val offered = actions(covered.item)
                var menuOpen by remember { mutableStateOf(false) }
                Cell(
                    covered.coverUrl,
                    visit,
                    caption(covered.item),
                    rightToLeft,
                    onClick = { onOpen(covered.item) },
                    onLongClick = if (offered.isNotEmpty()) ({ menuOpen = true }) else null,
                )
                DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }) {
                    for (action in offered) {
                        DropdownMenuItem(
                            text = { Text(action.label) },
                            onClick = { menuOpen = false; action.onClick(covered.item) },
                        )
                    }
                }
            }
        }
        if (error != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                CenteredError(error, Modifier.heightIn(min = 160.dp), onRetry = onLoadMore)
            }
        } else if (list.loading) {
            item(span = { GridItemSpan(maxLineSpan) }) { CenteredProgress(Modifier.height(80.dp)) }
        }
    }
}

@Composable
private fun Cell(
    coverUrl: String,
    visit: String,
    caption: Caption,
    rightToLeft: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val context = LocalPlatformContext.current
    Column(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                enabled = caption.enabled,
                onLongClickLabel = stringResource(R.string.more_options),
                onLongClick = onLongClick,
                onClick = dropUnlessResumed(block = onClick),
            )
            .alpha(if (caption.enabled) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(Modifier.clip(MaterialTheme.shapes.small)) {
            AsyncImage(
                model = remember(coverUrl, visit) {
                    ImageRequest.Builder(context).data(coverUrl).memoryCacheKeyExtra("visit", visit).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(COVER_RATIO)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            caption.progress?.let { ReadBar({ it }, rightToLeft, Modifier.align(Alignment.BottomCenter)) }
        }
        Text(
            caption.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            caption.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val COVER_RATIO = 0.65f
private const val LOAD_AHEAD = 15
