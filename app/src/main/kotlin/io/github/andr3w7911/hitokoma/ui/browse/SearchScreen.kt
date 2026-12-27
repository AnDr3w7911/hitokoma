package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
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
    Scaffold(
        topBar = { SearchBar(text, onBack) },
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
    ) { insets ->
        Box(Modifier.nestedScroll(remember(focus) { HidesKeyboard(focus) })) {
            state.found?.let { found ->
                // With a key, so that other results start at the top. It's the text, to find the place again after a restart.
                key(found.text) {
                    Results(found, state.libraries, visit, insets, onOpenBook, onOpenSeries, onOpenReadList)
                }
            }
            if (state.isSearching) LinearProgressIndicator(Modifier.padding(insets).fillMaxWidth())
        }
    }
}

/** Without the focus, the text field has no keyboard. It covers most of the results. */
private class HidesKeyboard(private val focus: FocusManager) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        focus.clearFocus()
        return Offset.Zero
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(text: TextFieldState, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Not when the user comes back from a result, because the keyboard would cover the others.
    var isNew by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (isNew) focus.requestFocus()
        isNew = false
    }
    TopAppBar(
        title = {
            val label = stringResource(R.string.search)
            TextField(
                state = text,
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = label },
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
                }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_clear))
                }
            }
        },
    )
}

/** A row for each kind of result. It's left out if there are none. */
@Composable
private fun Results(
    found: Found,
    libraries: Map<String, String>,
    visit: String,
    insets: PaddingValues,
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onOpenReadList: (KomgaReadList) -> Unit,
) {
    val series by found.series.state.collectAsStateWithLifecycle()
    val books by found.books.state.collectAsStateWithLifecycle()
    val readLists by found.readLists.state.collectAsStateWithLifecycle()
    val lists = listOf(series, books, readLists)
    if (lists.all { it.items.isEmpty() }) {
        val modifier = Modifier.padding(insets)
        val error = lists.firstNotNullOfOrNull { it.error }
        when {
            lists.any { it.loading } -> CenteredProgress(modifier)
            error != null -> CenteredError(error, modifier, onRetry = found::retry)
            else -> CenteredMessage(
                stringResource(R.string.search_empty, found.text),
                modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            )
        }
        return
    }
    // TalkBack reads this out, because the user is still in the text field when the results come in.
    val label = stringResource(R.string.search_results, found.text)
    val announcement = Modifier.semantics {
        contentDescription = label
        liveRegion = LiveRegionMode.Polite
    }
    CoverRows(insets, announcement) { sides ->
        CoverRow(
            title = stringResource(R.string.series),
            list = series,
            id = { it.id },
            caption = { seriesCaption(it).inLibrary(libraries[it.libraryId]) },
            visit = visit,
            padding = sides,
            onOpen = onOpenSeries,
            onLoadMore = found.series::loadMore,
            hasNotes = true,
        )
        CoverRow(
            title = stringResource(R.string.books),
            list = books,
            id = { it.id },
            caption = { bookCaption(it).inLibrary(libraries[it.libraryId]) },
            visit = visit,
            padding = sides,
            onOpen = { onOpenBook(it, false) },
            onLoadMore = found.books::loadMore,
            detailLines = 2, // The book's own title is what was searched.
            hasNotes = true,
            actions = {
                bookActions(it, { onOpenBook(it, true) }, { found.books.markRead(it) }, { found.books.markUnread(it) })
            },
        )
        CoverRow(
            title = stringResource(R.string.read_lists),
            list = readLists,
            id = { it.id },
            caption = { Caption(it.name, bookCount(it.bookIds.size)) },
            visit = visit,
            padding = sides,
            onOpen = onOpenReadList,
            onLoadMore = found.readLists::loadMore,
        )
    }
}

/** Puts the library's name below the rest. */
private fun Caption.inLibrary(name: String?) = if (detail.isEmpty()) copy(detail = name.orEmpty()) else copy(note = name)
