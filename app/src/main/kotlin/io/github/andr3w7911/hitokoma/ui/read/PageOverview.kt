package io.github.andr3w7911.hitokoma.ui.read

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.asPainter
import io.github.andr3w7911.hitokoma.PageThumbnails
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.ui.TitleBar
import kotlinx.coroutines.delay

/** How long a page has to stay on screen before Komga is asked for its picture. Those that only fly past aren't worth it. */
private const val WAIT_MILLIS = 150L

/** Room for the slider, which goes over the pages. */
private val SliderSpace = 80.dp

/**
 * All pages of a book as small pictures from these [urls], in the direction it's read. It starts at the [current] page,
 * and a slider scrolls it fast. Tapping a page calls [onGo]. Pages are indexes, which start at 0.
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
    BackHandler(onBack = onClose)
    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = current)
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
                items(urls.size) { PageCell(it, urls[it], isCurrent = it == current, thumbnails, onClick = { onGo(it) }) }
            }
        }
        // The page at the top. At the end of the book, that would never be the last one.
        val page by remember { derivedStateOf { if (grid.canScrollForward) grid.firstVisibleItemIndex else urls.lastIndex } }
        if (grid.canScrollForward || grid.canScrollBackward) Box(Modifier.fillMaxSize().padding(insets)) {
            PageSlider(
                page = page,
                pageCount = urls.size,
                rightToLeft = rightToLeft,
                onDrag = { if (it != null) grid.requestScrollToItem(it) },
                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            )
        }
    }
}

@Composable
private fun PageCell(index: Int, url: String, isCurrent: Boolean, thumbnails: PageThumbnails, onClick: () -> Unit) {
    var picture by remember { mutableStateOf(thumbnails.inMemory(url)) }
    LaunchedEffect(Unit) {
        if (picture != null) return@LaunchedEffect
        delay(WAIT_MILLIS)
        picture = thumbnails.load(url)
    }
    val description = stringResource(R.string.reader_page, index + 1)
    val shape = MaterialTheme.shapes.small
    val color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier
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
        // The description has it too.
        Text("${index + 1}", Modifier.clearAndSetSemantics {}, color, style = MaterialTheme.typography.bodySmall)
    }
}

private const val PAGE_RATIO = 0.65f
