package io.github.andr3w7911.hitokoma.ui.browse

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.local.PickedLibrary
import io.github.andr3w7911.hitokoma.ui.SignOutMenu
import io.github.andr3w7911.hitokoma.ui.TitleBar

private enum class Tab(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Home(R.string.home, R.drawable.ic_home),
    Series(R.string.series, R.drawable.ic_libraries),
    Books(R.string.books, R.drawable.ic_book),
    ReadLists(R.string.read_lists, R.drawable.ic_read_list),
}

/** Where the app opens. Each tab stays as the user left it. All but Home show the library the user picked. */
@Composable
fun TabsScreen(
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onOpenReadList: (KomgaReadList) -> Unit,
    onSearch: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var isPicking by rememberSaveable { mutableStateOf(false) }
    val tabs = rememberSaveableStateHolder()
    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }
    Scaffold(
        topBar = {
            val actions: @Composable RowScope.() -> Unit = {
                SearchButton(onSearch)
                SignOutMenu()
            }
            if (tab == Tab.Home) {
                TitleBar(stringResource(tab.title), actions = actions)
            } else {
                LibraryTitleBar(stringResource(tab.title), isPicking, onPick = { isPicking = true }, actions)
            }
        },
        bottomBar = {
            NavigationBar {
                for (entry in Tab.entries) {
                    NavigationBarItem(
                        selected = entry == tab,
                        onClick = {
                            tab = entry
                            isPicking = false
                        },
                        icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                        label = { Text(stringResource(entry.title), textAlign = TextAlign.Center) }, // Large text needs two lines.
                    )
                }
            }
        },
    ) { insets ->
        /** [content] also gets a way to look up a library's name, which only gives one if they're all shown. */
        @Composable
        fun Library(content: @Composable (PickedLibrary, nameOf: (libraryId: String) -> String?) -> Unit) = InLibrary(
            insets,
            isPicking,
            onDone = { isPicking = false },
            // The other tabs show the picked library too, so they also start at the top.
            onPicked = { (Tab.entries - Tab.Home - tab).forEach { tabs.removeState(it.name) } },
        ) { library, libraries ->
            content(library) { id -> if (library.id == null) libraries.nameOf(id) else null }
        }

        // By name, because the hash of the enum itself changes when Android restarts the app. Nothing would be restored.
        tabs.SaveableStateProvider(tab.name) {
            when (tab) {
                Tab.Home -> HomeTab(insets, onOpenBook, onOpenSeries)
                Tab.Series -> Library { library, nameOf -> SeriesTab(library, nameOf, insets, onOpenSeries) }
                Tab.Books -> Library { library, nameOf -> BooksTab(library, nameOf, insets, onOpenBook) }
                Tab.ReadLists -> Library { library, _ -> ReadListsTab(library, insets, onOpenReadList) }
            }
        }
    }
}
