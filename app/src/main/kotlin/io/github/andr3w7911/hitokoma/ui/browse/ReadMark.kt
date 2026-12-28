package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.ReadBar
import kotlin.math.roundToInt

/** How far the user got in a book or a series. */
sealed interface ReadState {
    data object Unread : ReadState

    /** How much of the book was read, or how many of a series' books, from 0 to 1. */
    data class Started(val part: Float) : ReadState

    data object Finished : ReadState
}

/** Komga only estimates how many pages an ebook made of text has, but the saved page comes from that same number. */
val KomgaBook.readState: ReadState
    get() {
        val saved = readProgress ?: return ReadState.Unread
        if (saved.completed) return ReadState.Finished
        // The file may have been replaced by one with fewer pages, or with none.
        val part = if (media.pagesCount > 0) saved.page.toFloat() / media.pagesCount else 0f
        return ReadState.Started(part.coerceAtMost(1f))
    }

/** Null for a series without books. */
val KomgaSeries.readState: ReadState?
    get() = when {
        booksCount == 0 -> null
        booksReadCount >= booksCount -> ReadState.Finished
        booksReadCount + booksInProgressCount > 0 -> ReadState.Started(booksReadCount.toFloat() / booksCount)
        else -> ReadState.Unread
    }

/** What screen readers say about a [state]. */
@Composable
fun readStateText(state: ReadState): String = when (state) {
    ReadState.Unread -> stringResource(R.string.book_unread)
    is ReadState.Started -> stringResource(R.string.book_started, (state.part * 100).roundToInt().coerceAtMost(99))
    ReadState.Finished -> stringResource(R.string.book_read)
}

/**
 * Shows a [state] on a cover. What's unread has no mark. Like the [ReadBar], the tick is black and white in both themes,
 * so it doesn't get lost on any cover. Screen readers skip them, because the cell already says [readStateText].
 */
@Composable
fun BoxScope.ReadMark(state: ReadState, rightToLeft: Boolean) {
    when (state) {
        ReadState.Unread -> {}
        is ReadState.Started -> {
            // Otherwise, TalkBack would stop at the bar too, after it has already said how much was read.
            val bottom = Modifier.align(Alignment.BottomCenter).semantics { hideFromAccessibility() }
            ReadBar(state.part, rightToLeft, bottom)
        }
        ReadState.Finished -> Icon(
            painterResource(R.drawable.ic_check),
            contentDescription = null,
            Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .background(Color.Black.copy(alpha = 0.75f), CircleShape)
                .padding(4.dp)
                .size(20.dp),
            tint = Color.White,
        )
    }
}
