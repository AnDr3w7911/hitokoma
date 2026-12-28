package io.github.andr3w7911.hitokoma.ui.read

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.asPainter
import io.github.andr3w7911.hitokoma.R
import kotlin.math.roundToInt
import coil3.Image as CoilImage

/**
 * The longest book where a key or a screen reader moves the slider by one page. In a longer one, a key moves it by a 100th
 * of the book and a screen reader by a 20th. In a short one, that would be less than a page.
 */
private const val MAX_STEPS = 100

/** Goes over a page. The theme's own colors would get lost on some of them. */
private val Dark = Color.Black.copy(alpha = 0.75f)

/** Material's slider says that a drag has ended when it was cancelled too. This knows the difference. */
private class SliderInteractions(
    private val source: MutableInteractionSource = MutableInteractionSource(),
) : MutableInteractionSource by source {
    var wasCancelled = false

    override suspend fun emit(interaction: Interaction) {
        wasCancelled = interaction is DragInteraction.Cancel
        source.emit(interaction)
    }
}

/**
 * Goes to any page of a book. While the user drags the slider, it shows a small picture of the page they'd get to, which
 * [loadThumbnail] gives or null if there's none. [onGo] is called once they let go. Another button calls [onShowAll]. It
 * gets the focus with [showAllFocus].
 *
 * With [cameFrom], there's also a button to go to that page. See [PageSlider] for the rest.
 */
@Composable
fun SkimBar(
    page: Int,
    pageCount: Int,
    rightToLeft: Boolean,
    cameFrom: Int?,
    loadThumbnail: suspend (page: Int) -> CoilImage?,
    onGo: (page: Int) -> Unit,
    onShowAll: () -> Unit,
    showAllFocus: FocusRequester,
    modifier: Modifier = Modifier,
) {
    var target by remember { mutableStateOf<Int?>(null) }
    Column(modifier, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        target?.let {
            val position = stringResource(R.string.reader_position, it + 1, pageCount)
            Preview(it, position, loadThumbnail, Modifier.weight(1f, fill = false))
        }
        if (cameFrom != null) {
            Button(
                onClick = { onGo(cameFrom) },
                colors = ButtonDefaults.buttonColors(Dark, Color.White),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)), // It's often on black, beside the page.
            ) {
                Text(stringResource(R.string.reader_go_back, cameFrom + 1))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PageSlider(page, pageCount, rightToLeft, onDrag = { target = it }, Modifier.weight(1f), onGo = onGo)
            IconButton(onShowAll, Modifier.background(Dark, CircleShape).focusRequester(showAllFocus)) {
                Icon(painterResource(R.drawable.ic_grid), stringResource(R.string.reader_all_pages), tint = Color.White)
            }
        }
    }
}

/**
 * Picks a [page] of a book, in the direction it's read. [onDrag] tells each one it gets to, and null once the user isn't
 * moving it any more. If they let go of it, [onGo] is called with the last one. All of these are indexes, which start at 0.
 * The [label] says what it does, for screen readers.
 *
 * The book needs at least 3 pages, because a key or a screen reader can't move Material's slider between only 2.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageSlider(
    page: Int,
    pageCount: Int,
    rightToLeft: Boolean,
    onDrag: (page: Int?) -> Unit,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.reader_go_to_page),
    onGo: (page: Int) -> Unit = {},
) {
    /** Where the slider is while the user moves it. */
    var target by remember { mutableStateOf<Int?>(null) }
    fun drag(to: Int?) {
        target = to
        onDrag(to)
    }
    val shown = target ?: page
    val position = stringResource(R.string.reader_position, shown + 1, pageCount)
    val colors = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = Color.White,
        inactiveTrackColor = Color.White.copy(alpha = 0.3f),
    )
    val interactions = remember { SliderInteractions() }
    // The book decides the direction, not the phone's language.
    CompositionLocalProvider(LocalLayoutDirection provides if (rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Surface(modifier, shape = CircleShape, color = Dark) { // Also keeps a touch beside the slider from the page.
            Slider(
                value = shown.toFloat(),
                onValueChange = { drag(it.roundToInt()) },
                onValueChangeFinished = {
                    if (!interactions.wasCancelled) target?.let(onGo)
                    interactions.wasCancelled = false
                    drag(null)
                },
                valueRange = 0f..(pageCount - 1).toFloat(),
                steps = if (pageCount <= MAX_STEPS) pageCount - 2 else 0,
                interactionSource = interactions,
                thumb = {
                    // The slider takes touches as high as this is.
                    Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                        SliderDefaults.Thumb(interactions, colors = colors, thumbSize = DpSize(4.dp, 28.dp))
                    }
                },
                track = {
                    SliderDefaults.Track(
                        it,
                        Modifier.height(6.dp),
                        colors = colors,
                        drawStopIndicator = null,
                        drawTick = { _, _ -> },
                    )
                },
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    // It hears nothing any more of a key that's released after that.
                    .onFocusChanged { if (!it.hasFocus) drag(null) }
                    .semantics {
                        contentDescription = label
                        stateDescription = position
                    }
                    .systemGestureExclusion(), // Dragging it from the side of the screen would be Android's back swipe.
            )
        }
    }
}

/** The number of the page changes right away. The last picture stays until the one of this page is there. */
@Composable
private fun Preview(
    page: Int,
    position: String,
    loadThumbnail: suspend (page: Int) -> CoilImage?,
    modifier: Modifier = Modifier,
) {
    val latestPage by rememberUpdatedState(page)
    val latestLoad by rememberUpdatedState(loadThumbnail)
    var picture by remember { mutableStateOf<CoilImage?>(null) }
    LaunchedEffect(Unit) {
        // One at a time, and then the one the slider is at by then. Those it passed meanwhile are never asked for.
        snapshotFlow { latestPage }.collect { picture = latestLoad(it) }
    }
    Column(
        modifier.background(Dark, MaterialTheme.shapes.medium).padding(8.dp),
        Arrangement.spacedBy(4.dp),
        Alignment.CenterHorizontally,
    ) {
        picture?.let {
            Image(
                it.asPainter(LocalContext.current),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .heightIn(max = 240.dp)
                    .aspectRatio(it.width.toFloat() / it.height, matchHeightConstraintsFirst = true),
            )
        }
        Text(position, color = Color.White)
    }
}
