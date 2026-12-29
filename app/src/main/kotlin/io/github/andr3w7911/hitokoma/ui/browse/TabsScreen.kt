package io.github.andr3w7911.hitokoma.ui.browse

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.AppMenu
import io.github.andr3w7911.hitokoma.ui.Load
import org.koin.compose.viewmodel.koinViewModel

private enum class Tab(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Home(R.string.home, R.drawable.ic_home),
    Series(R.string.series, R.drawable.ic_libraries),
    Books(R.string.books, R.drawable.ic_book),
    ReadLists(R.string.read_lists, R.drawable.ic_read_list),
}

/** Where the app opens. Each tab stays as the user left it, and they all show the library the user picked. */
@Composable
fun TabsScreen(
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onOpenReadList: (KomgaReadList) -> Unit,
    onSearch: () -> Unit,
    onLicenses: () -> Unit,
    model: LibrariesViewModel = koinViewModel(),
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var isPicking by rememberSaveable { mutableStateOf(false) }
    val tabs = rememberSaveableStateHolder()
    val state by model.state.collectAsStateWithLifecycle()
    val libraries = (state as? Load.Ready)?.value
    val onHome by model.onHome.collectAsStateWithLifecycle()
    val library = if (tab == Tab.Home) onHome else libraries?.picked
    fun open(other: Tab) {
        tab = other
        isPicking = false
    }
    BackHandler(enabled = tab != Tab.Home) { open(Tab.Home) }
    // When Android restores the app, Home shows its rows until the list is there. It shouldn't take their place then.
    val showsRowsInstead = tab == Tab.Home && libraries == null
    LaunchedEffect(showsRowsInstead) { if (showsRowsInstead) isPicking = false }
    Scaffold(
        topBar = {
            LibraryTitleBar(stringResource(tab.title), libraries, library, isPicking, onPick = { isPicking = true }) {
                SearchButton(onSearch)
                AppMenu(onLicenses)
            }
        },
        bottomBar = {
            NavigationBar {
                for (entry in Tab.entries) {
                    NavigationBarItem(
                        selected = entry == tab,
                        onClick = { open(entry) },
                        icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                        label = { Text(stringResource(entry.title), textAlign = TextAlign.Center) }, // Large text needs two lines.
                    )
                }
            }
        },
    ) { insets ->
        /** The name of the library that something is in, but only if they're all shown. */
        fun nameOf(libraryId: String) = if (library?.id == null) libraries?.nameOf(libraryId) else null

        // By name, because the hash of the enum itself changes when Android restarts the app. Nothing would be restored.
        tabs.SaveableStateProvider(tab.name) {
            InLibrary(
                model,
                library,
                insets,
                isPicking,
                onDone = { isPicking = false },
                // The other tabs show the picked library too, so they also start at the top.
                onPicked = { (Tab.entries - tab).forEach { tabs.removeState(it.name) } },
            ) { shown ->
                when (tab) {
                    // If the library is gone, Komga only says that it's empty.
                    Tab.Home -> HomeTab(shown, insets, onOpenBook, onOpenSeries, onLoad = model::refresh)
                    Tab.Series -> SeriesTab(shown, ::nameOf, insets, onOpenSeries)
                    Tab.Books -> BooksTab(shown, ::nameOf, insets, onOpenBook)
                    Tab.ReadLists -> ReadListsTab(shown, insets, onOpenReadList)
                }
            }
        }
    }
}
