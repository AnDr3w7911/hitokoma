package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.ReadBar
import kotlin.math.roundToInt

/** How far the user got in a book or a series. */
sealed interface ReadState {
    data object Unread : ReadState

    /** How much of the book was read, from 0 to 1. */
    data class Started(val part: Float) : ReadState

    /** How many books in the series aren't finished. */
    data class Left(val books: Int) : ReadState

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
        booksLeft > 0 -> ReadState.Left(booksLeft)
        booksCount > 0 -> ReadState.Finished
        else -> null
    }

/** What screen readers say about a [state]. */
@Composable
fun readStateText(state: ReadState): String = when (state) {
    ReadState.Unread -> stringResource(R.string.book_unread)
    is ReadState.Started -> stringResource(R.string.book_started, (state.part * 100).roundToInt().coerceAtMost(99))
    is ReadState.Left -> pluralStringResource(R.plurals.books_left, state.books, state.books)
    ReadState.Finished -> stringResource(R.string.book_read)
}

/**
 * Shows a [state] on a cover. An unread book has no mark. Like the [ReadBar], the others are black and white in both
 * themes, so they don't get lost on any cover. Screen readers skip them, because the cell already says [readStateText].
 */
@Composable
fun BoxScope.ReadMark(state: ReadState, rightToLeft: Boolean) {
    val corner = Modifier
        .align(Alignment.TopEnd)
        .padding(4.dp)
        .clearAndSetSemantics {}
        .background(Color.Black.copy(alpha = 0.75f), CircleShape)
    when (state) {
        ReadState.Unread -> {}
        is ReadState.Started -> {
            // Otherwise, TalkBack would stop at the bar too, after it has already said how much was read.
            val bottom = Modifier.align(Alignment.BottomCenter).semantics { hideFromAccessibility() }
            ReadBar({ state.part }, rightToLeft, bottom)
        }
        is ReadState.Left -> Text(
            state.books.toString(),
            corner
                .padding(2.dp)
                .background(Color.White, CircleShape)
                .widthIn(min = 24.dp)
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = Color.Black,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        ReadState.Finished -> Icon(
            painterResource(R.drawable.ic_check),
            contentDescription = null,
            corner.padding(4.dp).size(20.dp),
            tint = Color.White,
        )
    }
}
