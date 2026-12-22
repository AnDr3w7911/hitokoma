package io.github.andr3w7911.hitokoma.ui.browse

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaLibrary
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.TitleBar
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun LibrariesScreen(onOpen: (KomgaLibrary) -> Unit, model: LibrariesViewModel = koinViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    if (model.signOutFailed) SignOutFailed(onDismiss = model::onSignOutFailureSeen)
    Scaffold(
        topBar = { TitleBar(stringResource(R.string.libraries), actions = { Menu(onSignOut = model::signOut) }) },
    ) { padding ->
        val modifier = Modifier.padding(padding)
        when (val now = state) {
            Load.Loading -> CenteredProgress(modifier)
            is Load.Failed -> CenteredError(now.error, modifier, onRetry = model::retry)
            is Load.Ready ->
                if (now.value.isEmpty()) {
                    CenteredMessage(stringResource(R.string.libraries_empty), modifier, onRetry = model::retry)
                } else {
                    LazyColumn(contentPadding = padding) {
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
}

@Composable
private fun SignOutFailed(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onDismiss) { Text(stringResource(R.string.ok)) } },
        title = { Text(stringResource(R.string.sign_out_failed)) },
        text = { Text(stringResource(R.string.sign_out_failed_help)) },
    )
}

@Composable
private fun Menu(onSignOut: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.more_options))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sign_out)) },
                onClick = { open = false; onSignOut() },
            )
        }
    }
}
