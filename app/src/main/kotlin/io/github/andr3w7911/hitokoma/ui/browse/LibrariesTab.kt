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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaLibrary
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.Load
import org.koin.compose.viewmodel.koinViewModel

/** The tab with the user's libraries. */
@Composable
fun LibrariesTab(insets: PaddingValues, onOpen: (KomgaLibrary) -> Unit, model: LibrariesViewModel = koinViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val modifier = Modifier.padding(insets)
    when (val now = state) {
        Load.Loading -> CenteredProgress(modifier)
        is Load.Failed -> CenteredError(now.error, modifier, onRetry = model::retry)
        is Load.Ready ->
            if (now.value.isEmpty()) {
                CenteredMessage(stringResource(R.string.libraries_empty), modifier, onRetry = model::retry)
            } else {
                LazyColumn(contentPadding = insets) {
                    items(now.value, key = { it.id }) { library ->
                        ListItem(
                            headlineContent = { Text(library.name) },
                            supportingContent = if (library.unavailable) {
                                { Text(stringResource(R.string.library_unavailable)) }
                            } else {
                                null
                            },
                            modifier = Modifier.clickable(onClick = dropUnlessResumed { onOpen(library) }),
                        )
                    }
                }
            }
    }
}
