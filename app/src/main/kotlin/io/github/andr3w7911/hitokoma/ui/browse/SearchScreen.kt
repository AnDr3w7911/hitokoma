package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.BackButton
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.LoadedList
import org.koin.compose.viewmodel.koinViewModel
import java.util.UUID

/** The button at the top of each tab that opens the [SearchScreen]. */
@Composable
fun SearchButton(onSearch: () -> Unit) {
    IconButton(onClick = dropUnlessResumed(block = onSearch)) {
        Icon(painterResource(R.drawable.ic_search), stringResource(R.string.search))
    }
}

/** Finds series, books and read lists by their title while the user types, in every library. */
@Composable
fun SearchScreen(
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onOpenReadList: (KomgaReadList) -> Unit,
    onShowAll: (kind: FoundKind, text: String) -> Unit,
    onBack: () -> Unit,
    model: SearchViewModel = koinViewModel(),
) {
    val text = rememberTextFieldState()
    LaunchedEffect(text, model) { snapshotFlow { text.text.toString() }.collect(model::search) }
    val state by model.state.collectAsStateWithLifecycle()
    // Not before the reader is gone, because it may still save a page when it goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onShown() }
    // Covers in memory are used without asking the server until the search is closed.
    val visit = rememberSaveable { UUID.randomUUID().toString() }
    val focus = LocalFocusManager.current
    // Whether the text field has the focus, and with it the keyboard. When the phone is turned, the field also loses the
    // focus, but by then the screen has stopped. So the new screen gives it back.
    var isTyping by rememberSaveable { mutableStateOf(true) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val onTyping = { it: Boolean -> if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) isTyping = it }
    Scaffold(
        topBar = { SearchBar(text, isTyping, onTyping, onBack) },
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
    ) { insets ->
        Box(Modifier.nestedScroll(remember(focus) { HidesKeyboard(focus) { isTyping } })) {
            state.found?.let { found ->
                // With a key, so that other results start at the top. It's the text, to find the place again after a restart.
                key(found.text) {
                    // When the user comes back from a result, the keyboard would cover the others.
                    Results(
                        found,
                        state.libraries,
                        visit,
                        insets,
                        onOpenBook = { book, incognito ->
                            focus.clearFocus()
                            onOpenBook(book, incognito)
                        },
                        onOpenSeries = {
                            focus.clearFocus()
                            onOpenSeries(it)
                        },
                        onOpenReadList = {
                            focus.clearFocus()
                            onOpenReadList(it)
                        },
                        onShowAll = {
                            focus.clearFocus()
                            onShowAll(it, found.text)
                        },
                    )
                }
            }
            if (state.isSearching) LinearProgressIndicator(Modifier.padding(insets).fillMaxWidth())
        }
    }
}

/**
 * Without the focus, the text field has no keyboard. It covers most of the results. The user can tap the field again
 * while they still glide, and only a finger takes the focus away.
 */
private class HidesKeyboard(private val focus: FocusManager, private val isTyping: () -> Boolean) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (isTyping() && source == NestedScrollSource.UserInput) focus.clearFocus()
        return Offset.Zero
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(text: TextFieldState, isTyping: Boolean, onTyping: (Boolean) -> Unit, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (isTyping) focus.requestFocus() }
    TopAppBar(
        title = {
            val label = stringResource(R.string.search)
            TextField(
                state = text,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onFocusChanged { onTyping(it.isFocused) }
                    .semantics { contentDescription = label },
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
                onKeyboardAction = { focusManager.clearFocus() }, // It's already searching.
                lineLimits = TextFieldLineLimits.SingleLine,
                contentPadding = TextFieldDefaults.contentPaddingWithoutLabel(start = 0.dp), // Like any other title.
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        },
        navigationIcon = { BackButton(onBack) },
        actions = {
            if (text.text.isNotEmpty()) {
                IconButton({
                    text.clearText()
                    focus.requestFocus()
                    keyboard?.show() // The user may have hidden it. Then the field still has the focus.
                }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_clear))
                }
            }
        },
    )
}

/** A row for each kind of result, with the best matches. It's left out if there are none. */
@Composable
private fun Results(
    found: Found,
    libraries: Map<String, String>,
    visit: String,
    insets: PaddingValues,
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onOpenReadList: (KomgaReadList) -> Unit,
    onShowAll: (FoundKind) -> Unit,
) {
    val series by found.series.state.collectAsStateWithLifecycle()
    val books by found.books.state.collectAsStateWithLifecycle()
    val readLists by found.readLists.state.collectAsStateWithLifecycle()
    val lists = listOf(series, books, readLists)
    // TalkBack reads out what came in, because the user is still in the text field.
    if (lists.all { it.items.isEmpty() }) {
        val error = lists.firstNotNullOfOrNull { it.error }
        BoxWithConstraints(Modifier.padding(insets)) {
            // It scrolls because the keyboard doesn't leave enough space for it when the phone is on its side.
            val message = Modifier
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            when {
                lists.any { it.loading } -> CenteredProgress()
                error != null -> CenteredError(error, message, onRetry = found::retry)
                else -> CenteredMessage(stringResource(R.string.search_empty, found.text), message)
            }
        }
        return
    }
    val label = stringResource(R.string.search_results, found.text)
    val announcement = Modifier.semantics {
        contentDescription = label
        liveRegion = LiveRegionMode.Polite
    }
    CoverRows(insets, announcement) { sides ->
        CoverRow(
            title = stringResource(FoundKind.Series.title),
            list = series,
            id = { it.id },
            caption = { seriesCaption(it).inLibrary(libraries[it.libraryId]) },
            visit = visit,
            padding = sides,
            onOpen = onOpenSeries,
            onShowAll = { onShowAll(FoundKind.Series) },
            onRetry = found.series::loadMore,
            hasNotes = true,
        )
        CoverRow(
            title = stringResource(FoundKind.Books.title),
            list = books.start(),
            id = { it.id },
            caption = { bookCaption(it).inLibrary(libraries[it.libraryId]) },
            visit = visit,
            padding = sides,
            onOpen = { onOpenBook(it, false) },
            onShowAll = { onShowAll(FoundKind.Books) },
            onRetry = found.books::loadMore,
            detailLines = 2, // The book's own title is what was searched.
            hasNotes = true,
            actions = {
                bookActions(it, { onOpenBook(it, true) }, { found.books.markRead(it) }, { found.books.markUnread(it) })
            },
        )
        CoverRow(
            title = stringResource(FoundKind.ReadLists.title),
            list = readLists,
            id = { it.id },
            caption = { Caption(it.name, bookCount(it.bookIds.size)) },
            visit = visit,
            padding = sides,
            onOpen = onOpenReadList,
            onShowAll = { onShowAll(FoundKind.ReadLists) },
            onRetry = found.readLists::loadMore,
        )
    }
}

/** Only as many as fit in a row. The books come in larger slices than the others. */
private fun <T> LoadedList<T>.start() =
    if (items.size > MAX_IN_ROW) copy(items = items.take(MAX_IN_ROW), complete = false) else this

private const val MAX_IN_ROW = 20

/** Puts the library's name below the rest. */
private fun Caption.inLibrary(name: String?) = if (detail.isEmpty()) copy(detail = name.orEmpty()) else copy(note = name)
