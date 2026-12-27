package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.SignOutMenu
import io.github.andr3w7911.hitokoma.ui.TitleBar
import org.koin.compose.viewmodel.koinViewModel

/** The title of a tab that shows the picked library. Tapping its name is how the user gets to pick another one. */
@Composable
fun LibraryTitleBar(isPicking: Boolean, onPick: () -> Unit, model: LibrariesViewModel = koinViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val libraries = (state as? Load.Ready)?.value
    val picked = libraries?.picked
    if (isPicking || picked == null) {
        TitleBar(stringResource(R.string.libraries)) { SignOutMenu() }
    } else {
        val name = picked.id?.let(libraries::nameOf) ?: stringResource(R.string.all_libraries)
        TitleBar(name, onTitle = onPick, titleAction = stringResource(R.string.pick_library)) { SignOutMenu() }
    }
}

/**
 * Shows the [content] of the picked library, and keeps it as the user left it for when they come back to that library.
 * While the user [isPicking], or if there's no picked one, it's the list of libraries.
 */
@Composable
fun InLibrary(
    insets: PaddingValues,
    isPicking: Boolean,
    onPicked: () -> Unit,
    model: LibrariesViewModel = koinViewModel(),
    content: @Composable (PickedLibrary, Libraries) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val contents = rememberSaveableStateHolder()
    val modifier = Modifier.padding(insets)
    when (val now = state) {
        Load.Loading -> CenteredProgress(modifier)
        is Load.Failed -> CenteredError(now.error, modifier, onRetry = model::retry)
        is Load.Ready -> {
            val picked = now.value.picked
            when {
                now.value.all.isEmpty() ->
                    CenteredMessage(stringResource(R.string.libraries_empty), modifier, onRetry = model::retry)
                isPicking || picked == null -> LibraryList(now.value, insets) {
                    model.pick(it)
                    onPicked()
                }
                else -> contents.SaveableStateProvider(picked.id.orEmpty()) { content(picked, now.value) }
            }
        }
    }
}

@Composable
private fun LibraryList(libraries: Libraries, insets: PaddingValues, onPick: (PickedLibrary) -> Unit) {
    LazyColumn(contentPadding = insets) {
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.all_libraries)) },
                modifier = Modifier.clickable { onPick(PickedLibrary(null)) },
            )
        }
        items(libraries.all, key = { it.id }) { library ->
            ListItem(
                headlineContent = { Text(library.name) },
                supportingContent = if (library.unavailable) {
                    { Text(stringResource(R.string.library_unavailable)) }
                } else {
                    null
                },
                modifier = Modifier.clickable { onPick(PickedLibrary(library.id)) },
            )
        }
    }
}
