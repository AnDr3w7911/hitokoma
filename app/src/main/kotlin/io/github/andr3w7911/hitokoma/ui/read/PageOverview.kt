package io.github.andr3w7911.hitokoma.ui.read

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.asPainter
import io.github.andr3w7911.hitokoma.PageThumbnails
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.ui.TitleBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

/** How long a page has to stay on screen before Komga is asked for its picture. Those that only fly past aren't worth it. */
private const val WAIT_MILLIS = 150L

/** When to try again if that failed. */
private const val RETRY_MILLIS = 10_000L

/** Room for the slider, which goes over the pages. */
private val SliderSpace = 80.dp

/**
 * All pages of a book as small pictures from these [urls], in the direction it's read. It starts at the [current] page,
 * and a slider scrolls it fast. Tapping a page calls [onGo], and the back button [onClose]. Pages are indexes, which
 * start at 0.
 */
@Composable
fun PageOverview(
    urls: List<String>,
    current: Int,
    rightToLeft: Boolean,
    thumbnails: PageThumbnails,
    onGo: (page: Int) -> Unit,
    onClose: () -> Unit,
) {
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = current)
    /** Where the user moved the slider, until they scroll by hand. */
    var picked by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(grid) { snapshotFlow { grid.isScrollInProgress }.filter { it }.collect { picked = null } }
    val focus = LocalFocusManager.current
    val currentFocus = remember { FocusRequester() }
    // With a keyboard, the focus goes along to the page the user is at. The reader would still get the keys otherwise.
    LaunchedEffect(Unit) {
        val shown = snapshotFlow { grid.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
        focus.clearFocus()
        if (shown.any { it.index == current }) currentFocus.requestFocus()
    }
    Scaffold(topBar = { TitleBar(stringResource(R.string.reader_all_pages), onClose) }) { insets ->
        // The book decides the direction, not the phone's language.
        val direction = if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 96.dp),
                state = grid,
                contentPadding = PaddingValues(
                    start = insets.calculateStartPadding(direction) + 16.dp,
                    top = insets.calculateTopPadding() + 8.dp,
                    end = insets.calculateEndPadding(direction) + 16.dp,
                    bottom = insets.calculateBottomPadding() + SliderSpace,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(urls.size) {
                    val isCurrent = it == current
                    val modifier = if (isCurrent) Modifier.focusRequester(currentFocus) else Modifier
                    PageCell(it, urls[it], isCurrent, thumbnails, onClick = { onGo(it) }, modifier)
                }
            }
        }
        // The first page on the screen is always the first of its row, and never the last of the book. So with only
        // that, small steps with a key or a screen reader would get nowhere.
        val page by remember {
            derivedStateOf { picked ?: if (grid.canScrollForward) grid.firstVisibleItemIndex else urls.lastIndex }
        }
        val canScroll = grid.canScrollForward || grid.canScrollBackward
        if (canScroll && urls.size > 2) Box(Modifier.fillMaxSize().padding(insets)) {
            PageSlider(
                page = page,
                pageCount = urls.size,
                rightToLeft = rightToLeft,
                onDrag = {
                    if (it != null) {
                        picked = it
                        grid.requestScrollToItem(it)
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                label = stringResource(R.string.reader_scroll_to_page),
            )
        }
    }
}

@Composable
private fun PageCell(
    index: Int,
    url: String,
    isCurrent: Boolean,
    thumbnails: PageThumbnails,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var picture by remember { mutableStateOf(thumbnails.inMemory(url)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var wait = WAIT_MILLIS
            while (picture == null) {
                delay(wait)
                picture = thumbnails.load(url)
                wait = RETRY_MILLIS
            }
        }
    }
    val description = stringResource(R.string.reader_page, index + 1)
    val shape = MaterialTheme.shapes.small
    val color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = description
                selected = isCurrent
            },
        Arrangement.spacedBy(2.dp),
        Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(PAGE_RATIO)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(if (isCurrent) Modifier.border(3.dp, color, shape) else Modifier),
        ) {
            picture?.let { Image(it.asPainter(LocalContext.current), contentDescription = null, Modifier.fillMaxSize()) }
        }
        Text("${index + 1}", color = color, style = MaterialTheme.typography.bodySmall)
    }
}

private const val PAGE_RATIO = 0.65f
