package io.github.andr3w7911.hitokoma.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaLibrary
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.CenteredError
import io.github.andr3w7911.hitokoma.ui.CenteredMessage
import io.github.andr3w7911.hitokoma.ui.CenteredProgress
import io.github.andr3w7911.hitokoma.ui.FADE_MILLIS
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.TitleBar
import kotlinx.coroutines.launch

/**
 * The title of a tab that shows this [library]. Tapping its name is how the user gets to pick another one. It's the
 * [tabTitle] until the [libraries] have loaded.
 */
@Composable
fun LibraryTitleBar(
    tabTitle: String,
    libraries: Libraries?,
    library: PickedLibrary?,
    isPicking: Boolean,
    onPick: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    // One bar for all of them. With another one for each, an open menu would close when the libraries arrive.
    TitleBar(
        title = when {
            libraries == null -> tabTitle
            isPicking || library == null -> stringResource(R.string.libraries)
            else -> library.id?.let(libraries::nameOf) ?: stringResource(R.string.all_libraries)
        },
        onTitle = onPick.takeIf { !libraries?.all.isNullOrEmpty() && library != null && !isPicking },
        titleAction = stringResource(R.string.pick_library),
        actions = actions,
    )
}

/**
 * Shows the [content] of this [library], which stays as the user left it until they pick again. While the user
 * [isPicking], or if there's no [library], it's the list of libraries. [onDone] closes that list, if there's a library
 * to show. [onPicked] is for what else has to start over then.
 */
@Composable
fun InLibrary(
    model: LibrariesViewModel,
    library: PickedLibrary?,
    insets: PaddingValues,
    isPicking: Boolean,
    onDone: () -> Unit,
    onPicked: () -> Unit,
    content: @Composable (PickedLibrary) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val now = state
    // Home has a library before they have all loaded. There's no list to pick from until then.
    val showsList = now is Load.Ready && (isPicking || library == null)
    val contents = rememberSaveableStateHolder()
    // The content opens like a screen does. Otherwise, the second tap of a double tap on a library would count on it.
    val opening = remember { Animatable(1f) }
    var isOpening by remember { mutableStateOf(false) }
    // Not resumed below the list either. A change only takes effect once the content is there, so Home would load twice.
    val owner = rememberLifecycleOwner(
        if (showsList || isOpening) Lifecycle.State.STARTED else Lifecycle.State.RESUMED,
    )
    val scope = rememberCoroutineScope()
    val modifier = Modifier.padding(insets)
    when {
        now is Load.Ready && now.value.all.isEmpty() -> {
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refresh() } // The user may see some by now.
            CenteredMessage(stringResource(R.string.libraries_empty), modifier, onRetry = model::retry)
        }
        library != null && !showsList -> Box(Modifier.graphicsLayer { alpha = opening.value }) {
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalViewModelStoreOwner provides model) {
                contents.SaveableStateProvider(library.id.orEmpty()) { content(library) }
            }
        }
        now is Load.Failed -> CenteredError(now.error, modifier, onRetry = model::retry)
        now is Load.Ready -> {
            BackHandler(enabled = library != null, onBack = onDone)
            LibraryList(now.value.all, library, insets) {
                contents.removeState(it.id.orEmpty())
                model.pick(it)
                onPicked()
                isOpening = true
                scope.launch {
                    opening.snapTo(0f)
                    opening.animateTo(1f, tween(FADE_MILLIS))
                    isOpening = false
                }
                onDone()
            }
        }
        else -> CenteredProgress(modifier)
    }
}

@Composable
private fun LibraryList(
    libraries: List<KomgaLibrary>,
    picked: PickedLibrary?,
    insets: PaddingValues,
    onPick: (PickedLibrary) -> Unit,
) {
    LazyColumn(Modifier.selectableGroup(), contentPadding = insets) {
        item {
            val all = PickedLibrary(null)
            LibraryItem(stringResource(R.string.all_libraries), picked == all, onClick = { onPick(all) })
        }
        items(libraries, key = { it.id }) {
            val library = PickedLibrary(it.id)
            LibraryItem(it.name, picked == library, onClick = { onPick(library) }, it.unavailable)
        }
    }
}

@Composable
private fun LibraryItem(name: String, isPicked: Boolean, onClick: () -> Unit, unavailable: Boolean = false) = ListItem(
    headlineContent = { Text(name) },
    supportingContent = if (unavailable) {
        { Text(stringResource(R.string.library_unavailable)) }
    } else {
        null
    },
    trailingContent = if (isPicked) {
        { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
    } else {
        null
    },
    modifier = Modifier.selectable(isPicked, role = Role.RadioButton, onClick = onClick),
)
