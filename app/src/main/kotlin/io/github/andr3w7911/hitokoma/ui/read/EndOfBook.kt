package io.github.andr3w7911.hitokoma.ui.read

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.ReadingPlaces
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.reader.MIDDLE
import io.github.andr3w7911.hitokoma.ui.HitokomaTheme
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.Loader
import io.github.andr3w7911.hitokoma.ui.browse.Caption
import io.github.andr3w7911.hitokoma.ui.browse.CoverCell
import io.github.andr3w7911.hitokoma.ui.browse.Covered
import io.github.andr3w7911.hitokoma.ui.browse.bookCaption
import io.github.andr3w7911.hitokoma.ui.browse.detail
import io.github.andr3w7911.hitokoma.ui.browse.readState
import io.github.andr3w7911.hitokoma.ui.errorText
import io.github.andr3w7911.hitokoma.ui.rememberLocalNetworkRequest
import java.util.UUID

/**
 * The [book] after the one that's open, or null if that's the last one. [place] is the name of the series or read list
 * they're in, and [readListId] is null for a series.
 */
data class NextBook(val book: Covered<KomgaBook>?, val place: String, val readListId: String?)

/**
 * Finds the book after this one, in the read list it was opened from if there's a [readListId], or else in its series. If
 * it was opened from neither, which is when it isn't [inSeries] either, it goes on in the list that [places] remembers.
 * When reading [incognito], nothing that's remembered changes.
 */
class NextBookViewModel(
    private val bookId: String,
    private val readListId: String?,
    private val inSeries: Boolean,
    private val incognito: Boolean,
    private val api: KomgaApi,
    private val places: ReadingPlaces,
) : ViewModel() {
    private val loader = Loader(viewModelScope, eager = false) {
        val listId = readListId ?: if (inSeries) null else places.findReadList(bookId)
        // A server that's starting can say for a while that nothing is there. Once it has the book, a list that it can't
        // find is really gone.
        val book = api.book(bookId)
        val list = listId?.let { findList(it) }
        if (list != null) {
            NextBook(api.nextInReadList(list, bookId).withCover(), list.name, list.id)
        } else {
            val next = api.nextInSeries(book).withCover()
            if (listId != null) forgetReadList() // Not before that, because the server may also have stopped just now.
            NextBook(next, book.seriesTitle, readListId = null)
        }
    }
    val state = loader.state
    private var hasLooked = false

    init {
        when {
            readListId != null -> if (!incognito) places.saveReadList(bookId, readListId)
            inSeries -> forgetReadList()
        }
    }

    private fun forgetReadList() {
        if (!incognito) places.forgetReadList(bookId)
    }

    /** Has to be called when the user goes on to the next book. The list is remembered for that one then. */
    fun onGoOn() = forgetReadList()

    /** Null if the list is gone, or the book isn't in it any more. */
    private suspend fun findList(id: String): KomgaReadList? = try {
        api.readList(id).takeIf { bookId in it.bookIds }
    } catch (_: KomgaException.NotFound) {
        null
    }

    private fun KomgaBook?.withCover() = this?.let { Covered(it, api.bookCoverUrl(it.id)) }

    /** Does nothing if the book is known by now, or still being looked for. If there was none, Komga may have one now. */
    fun look() {
        val before = state.value
        when {
            !hasLooked || before is Load.Failed -> loader.load()
            before is Load.Ready && before.value.book == null -> loader.refresh()
        }
        hasLooked = true
    }
}

/**
 * Says that the user has finished the book with this [title], and shows the next one. [onGoOn] opens that, or tries again
 * if it couldn't be found. It's looked for as soon as this is beside the page on screen. If there was none, or that failed,
 * it's looked for again when this [isShown] and when the user comes back to the app. The [bars] are what covers the edges
 * of the screen, besides what Android shows there.
 */
@Composable
fun EndOfBook(
    title: String,
    rightToLeft: Boolean,
    isShown: Boolean,
    bars: PaddingValues,
    model: NextBookViewModel,
    onGoOn: () -> Unit,
    onClose: () -> Unit,
) {
    LifecycleStartEffect(model, isShown) {
        model.look()
        onStopOrDispose {}
    }
    val state by model.state.collectAsStateWithLifecycle()
    HitokomaTheme(darkTheme = true) { // It's on black, like the pages.
        MaterialTheme(typography = MaterialTheme.typography.withOwnDirection()) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(
                    // It scrolls, because it doesn't fit on a phone that's held sideways.
                    modifier = Modifier
                        .fillMaxSize() // So that a swipe anywhere scrolls it.
                        .safeDrawingPadding()
                        .padding(bars)
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val large = MaterialTheme.typography.titleLarge
                    Text(stringResource(R.string.end_finished, title), style = large, textAlign = TextAlign.Center)
                    when (val now = state) {
                        Load.Loading -> CircularProgressIndicator()
                        is Load.Failed -> {
                            Message(errorText(now.error))
                            if (now.error is KomgaException.LocalNetworkBlocked) {
                                val ask = rememberLocalNetworkRequest(onAnswer = model::look)
                                Middle { Button(ask) { ButtonText(R.string.allow_access) } }
                            } else {
                                Middle { Button(onGoOn) { ButtonText(R.string.retry) } }
                            }
                            CloseButton(onClose)
                        }
                        is Load.Ready -> Next(now.value, rightToLeft, onGoOn, onClose)
                    }
                }
            }
        }
    }
}

@Composable
private fun Next(next: NextBook, rightToLeft: Boolean, onOpen: () -> Unit, onClose: () -> Unit) {
    val book = next.book
    if (book == null) {
        Message(stringResource(R.string.end_last, next.place))
        CloseButton(onClose)
        return
    }
    Message(stringResource(R.string.end_next, next.place))
    val caption = if (next.readListId == null) {
        Caption(book.item.metadata.title, detail(book.item), readState = book.item.readState)
    } else {
        bookCaption(book.item, detail(book.item)) // It can be from another series.
    }
    val visit = rememberSaveable { UUID.randomUUID().toString() } // The cover may change until the book is opened again.
    Middle {
        CoverCell(
            book.coverUrl,
            visit,
            caption,
            onClick = onOpen,
            modifier = Modifier.widthIn(max = 144.dp),
            rightToLeft = rightToLeft && next.readListId == null,
            centered = true,
        )
    }
    Middle { Button(onOpen) { ButtonText(R.string.end_read) } }
}

/** For what can be tapped. In guided view, a tap on either side of the screen goes on or back. */
@Composable
private fun Middle(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth(MIDDLE), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun CloseButton(onClose: () -> Unit) = Middle {
    OutlinedButton(dropUnlessResumed(block = onClose)) { ButtonText(R.string.end_close) }
}

@Composable
private fun ButtonText(@StringRes text: Int) = Text(stringResource(text), textAlign = TextAlign.Center)

@Composable
private fun Message(text: String) =
    Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)

/**
 * Every text here has the direction of its language, not the book's. The layout has to keep the book's, or a screen
 * reader that asks for something in here while the page is turned would stop it halfway.
 */
private fun Typography.withOwnDirection(): Typography {
    fun TextStyle.own() = copy(textDirection = TextDirection.Content)
    return copy(
        titleLarge = titleLarge.own(),
        bodyLarge = bodyLarge.own(),
        bodyMedium = bodyMedium.own(),
        bodySmall = bodySmall.own(),
        labelLarge = labelLarge.own(),
    )
}
