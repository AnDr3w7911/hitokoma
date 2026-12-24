package io.github.andr3w7911.hitokoma.reader

import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.flow.filter
import me.saket.telephoto.zoomable.DoubleClickToZoomListener
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.ZoomableContentLocation
import me.saket.telephoto.zoomable.ZoomableState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import java.util.UUID
import kotlin.math.abs

/** One page to show. [number] starts at 1. */
data class ReaderPage(val number: Int, val imageUrl: String)

/** How large a page can get, compared to when all of it fits on the screen. */
private const val MAX_ZOOM = 5f

private const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * Shows a book one whole page at a time. Swiping goes to the next page, in the direction the book is read. Pinching or
 * tapping twice zooms in, and then dragging moves the page until its edge is reached.
 *
 * [explain] says why a page couldn't be loaded, or returns null if there's nothing to add. [tapLabel] says what [onTap]
 * does, for screen readers.
 */
@Composable
fun PagedReader(
    pages: List<ReaderPage>,
    state: PagerState,
    rightToLeft: Boolean,
    explain: @Composable (Throwable) -> String?,
    tapLabel: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Images in memory are used without asking the server, so only for as long as the book is open. It may change later.
    val visit = rememberSaveable { UUID.randomUUID().toString() }
    // The book decides the direction, not the phone's language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        HorizontalPager(
            state = state,
            reverseLayout = rightToLeft,
            beyondViewportPageCount = 1,
            key = { pages[it].number },
            modifier = modifier.fillMaxSize(),
        ) { index ->
            val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = MAX_ZOOM))
            LaunchedEffect(zoom) {
                // `settledPage` changes too early, when the finger is lifted and part of this page is still on screen.
                snapshotFlow { abs(state.getOffsetDistanceInPages(index)) > 0.99f }
                    .filter { isOffScreen -> isOffScreen }
                    .collect { zoom.resetZoom(snap()) }
            }
            Page(pages[index], visit, zoom, explain, tapLabel, onTap)
        }
    }
}

@Composable
private fun Page(
    page: ReaderPage,
    visit: String,
    zoom: ZoomableState,
    explain: @Composable (Throwable) -> String?,
    tapLabel: String,
    onTap: () -> Unit,
) {
    val latestOnTap by rememberUpdatedState(onTap) // The zoom only keeps the first one it gets.
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalPlatformContext.current
    key(attempt) {
        val request = remember {
            ImageRequest.Builder(context)
                .data(page.imageUrl)
                .memoryCacheKeyExtra("visit", visit)
                // What failed may have been cached, so trying again asks the server.
                .diskCachePolicy(if (attempt == 0) CachePolicy.ENABLED else CachePolicy.WRITE_ONLY)
                .build()
        }
        SubcomposeAsyncImage(
            model = request,
            contentDescription = stringResource(R.string.reader_page_description, page.number),
            contentScale = ContentScale.Fit,
            loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
            error = { failure ->
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.reader_page_failed, page.number), color = Color.White)
                    explain(failure.result.throwable)?.let { Text(it, color = Color.White, textAlign = TextAlign.Center) }
                    Button({ attempt++ }) { Text(stringResource(R.string.reader_retry)) }
                }
            },
            success = {
                zoom.setContentLocation(ZoomableContentLocation.scaledInsideAndCenterAligned(painter.intrinsicSize))
                Box(Modifier.zoomable(zoom, onClick = { latestOnTap() }, onDoubleClick = ZoomInOrOut)) {
                    // The zoom makes a small page as large as the screen, so it's only made smaller here.
                    this@SubcomposeAsyncImage.SubcomposeAsyncImageContent(
                        Modifier.fillMaxSize(),
                        contentScale = ContentScale.Inside,
                    )
                    val zoomedIn by remember(zoom) { derivedStateOf { zoom.isZoomedIn } }
                    if (zoomedIn) SharpPage(request)
                }
            },
            // The zoom takes the taps on a loaded page. This is for one that isn't, and for screen readers.
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = tapLabel,
                    onClick = onTap,
                ),
        )
    }
}

/**
 * The page in full size, up to Coil's limit of 4096 pixels a side. It goes over the one that was made to fit the screen,
 * which can be seen until this is loaded, and also if that fails.
 */
@Composable
private fun SharpPage(request: ImageRequest) {
    // The page was saved a moment ago. The server is only asked for it again if that file is gone.
    var savedOnly by remember { mutableStateOf(true) }
    key(savedOnly) { // Coil wouldn't load it again for another cache policy alone.
        AsyncImage(
            model = remember {
                request.newBuilder()
                    .size(Size.ORIGINAL)
                    .memoryCachePolicy(CachePolicy.READ_ONLY) // It would push the other pages out.
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .networkCachePolicy(if (savedOnly) CachePolicy.DISABLED else CachePolicy.ENABLED)
                    .build()
            },
            contentDescription = null,
            onError = { savedOnly = false },
            contentScale = ContentScale.Inside,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Telephoto's own version goes by the size of the image, so it would hardly zoom into a small one. */
private val ZoomInOrOut = DoubleClickToZoomListener { zoom, tappedAt ->
    if (zoom.isZoomedIn) zoom.resetZoom() else zoom.zoomBy(DOUBLE_TAP_ZOOM, tappedAt)
}

private val ZoomableState.isZoomedIn get() = (zoomFraction ?: 0f) > 0.01f
