package io.github.andr3w7911.hitokoma.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.SubcomposeAsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest

/** One page to show. [number] starts at 1. */
data class ReaderPage(val number: Int, val imageUrl: String)

/** Shows a book one whole page at a time. Swiping goes to the next page, in the direction the book is read. */
@Composable
fun PagedReader(
    pages: List<ReaderPage>,
    state: PagerState,
    rightToLeft: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The book decides the direction, not the phone's language.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        HorizontalPager(
            state = state,
            reverseLayout = rightToLeft,
            beyondViewportPageCount = 1,
            key = { pages[it].number },
            modifier = modifier.fillMaxSize(),
        ) { index ->
            Page(
                pages[index],
                Modifier.clickable(remember { MutableInteractionSource() }, indication = null, onClick = onTap),
            )
        }
    }
}

@Composable
private fun Page(page: ReaderPage, modifier: Modifier) {
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalPlatformContext.current
    key(attempt) {
        SubcomposeAsyncImage(
            model = remember {
                ImageRequest.Builder(context)
                    .data(page.imageUrl)
                    // What failed may have been cached, so trying again asks the server.
                    .diskCachePolicy(if (attempt == 0) CachePolicy.ENABLED else CachePolicy.WRITE_ONLY)
                    .build()
            },
            contentDescription = stringResource(R.string.reader_page_description, page.number),
            contentScale = ContentScale.Fit,
            loading = { Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() } },
            error = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.reader_page_failed, page.number), color = Color.White)
                    Button({ attempt++ }) { Text(stringResource(R.string.reader_retry)) }
                }
            },
            modifier = modifier.fillMaxSize(),
        )
    }
}
