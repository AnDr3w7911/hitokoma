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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import coil3.compose.AsyncImage
import coil3.memory.MemoryCache
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.ui.Action
import io.github.andr3w7911.hitokoma.ui.ActionMenu
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.LoadedList
import java.util.UUID
import kotlin.math.ceil

/**
 * What a cell shows under its cover, and with [readState] a mark on it. A cell that isn't [enabled] is dimmed. It can't be
 * opened, and offers no actions. The [note] is one more line, which is there however long the [detail] is.
 */
data class Caption(
    val title: String,
    val detail: String,
    val enabled: Boolean = true,
    val readState: ReadState? = null,
    val note: String? = null,
)

/**
 * Covers in a grid that asks for more as the user scrolls. Their bars fill in the direction the books are read. Pressing
 * and holding a cover offers its [actions], if it has any. If there are none because the user left them out,
 * [onShowEverything] brings them back.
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
    onShowEverything: (() -> Unit)? = null,
    actions: @Composable (T) -> List<Action> = { emptyList() },
) {
    // Covers in memory are used without asking the server, so only until the list is closed. They may change later.
    val visit = rememberSaveable { UUID.randomUUID().toString() }
    val error = list.error
    if (list.items.isEmpty()) {
        // It scrolls, because large text doesn't fit on a phone that's held sideways.
        val modifier = Modifier.padding(insets).fillMaxSize().verticalScroll(rememberScrollState())
        when {
            error != null -> CenteredError(error, modifier, onRetry = onLoadMore)
            list.complete ->
                CenteredMessage(emptyText, modifier, stringResource(R.string.show_everything), onRetry = onShowEverything)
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
            CoverCell(
                covered.coverUrl,
                visit,
                caption(covered.item),
                onClick = { onOpen(covered.item) },
                rightToLeft = rightToLeft,
                actions = actions(covered.item),
            )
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

/**
 * One cover. Pressing and holding it offers its [actions], if it has any. A cover in memory is used without asking the
 * server for the rest of the [visit]. The text below it can be [centered], for a cover that stands on its own.
 */
@Composable
fun CoverCell(
    coverUrl: String?,
    visit: String,
    caption: Caption,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rightToLeft: Boolean = false,
    detailLines: Int = Int.MAX_VALUE,
    centered: Boolean = false,
    actions: List<Action> = emptyList(),
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Cell(
            coverUrl,
            visit,
            caption,
            rightToLeft,
            detailLines,
            centered,
            onClick,
            onLongClick = if (actions.isNotEmpty()) ({ menuOpen = true }) else null,
        )
        ActionMenu(menuOpen, actions, onDismiss = { menuOpen = false })
    }
}

@Composable
private fun Cell(
    coverUrl: String?,
    visit: String,
    caption: Caption,
    rightToLeft: Boolean,
    detailLines: Int,
    centered: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    val context = LocalPlatformContext.current
    // Stays on screen while the server is asked about it again on another visit.
    var shown by remember(coverUrl) { mutableStateOf<MemoryCache.Key?>(null) }
    val spokenState = caption.readState?.let { readStateText(it) }
    Column(
        Modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(
                enabled = caption.enabled,
                onLongClickLabel = stringResource(R.string.more_options),
                onLongClick = onLongClick,
                onClick = dropUnlessResumed(block = onClick),
            )
            .semantics { if (spokenState != null) stateDescription = spokenState }
            .alpha(if (caption.enabled) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(SPACE),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        val textAlign = if (centered) TextAlign.Center else null
        Box(Modifier.clip(MaterialTheme.shapes.small)) {
            AsyncImage(
                model = remember(coverUrl, visit) {
                    ImageRequest.Builder(context)
                        .data(coverUrl)
                        .memoryCacheKeyExtra("visit", visit)
                        .placeholderMemoryCacheKey(shown)
                        .build()
                },
                onSuccess = { shown = it.result.memoryCacheKey },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(COVER_RATIO)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
            caption.readState?.let { ReadMark(it, rightToLeft) }
        }
        Text(
            caption.title,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            caption.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = textAlign,
            maxLines = detailLines,
            overflow = TextOverflow.Ellipsis,
        )
        caption.note?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = textAlign,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * How high a cell of this [width] gets with a long title, this many lines of detail and maybe a note, however short the
 * others are.
 */
@Composable
fun coverCellHeight(width: Dp, detailLines: Int, hasNote: Boolean): Dp = with(LocalDensity.current) {
    // Android makes large text grow less than small text, but the space between lines grows like the text in them.
    fun lineOf(style: TextStyle) = ceil(style.fontSize.toPx() * (style.lineHeight.value / style.fontSize.value))
    val notes = if (hasNote) 1 else 0
    val lines = MaterialTheme.typography.run { lineOf(bodyMedium) * 2 + lineOf(bodySmall) * (detailLines + notes) }
    width / COVER_RATIO + lines.toDp() + SPACE * (2 + notes) // The space is between the cover and each of the texts.
}

private const val COVER_RATIO = 0.65f
private const val LOAD_AHEAD = 15
private val SPACE = 2.dp
