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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaLibrary
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.ui.SignOutMenu
import io.github.andr3w7911.hitokoma.ui.TitleBar

private enum class Tab(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Home(R.string.home, R.drawable.ic_home),
    Libraries(R.string.libraries, R.drawable.ic_libraries),
}

/** Where the app opens. Each tab stays as the user left it. */
@Composable
fun TabsScreen(
    onOpenBook: (book: KomgaBook, incognito: Boolean) -> Unit,
    onOpenSeries: (KomgaSeries) -> Unit,
    onOpenLibrary: (KomgaLibrary) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val tabs = rememberSaveableStateHolder()
    BackHandler(enabled = tab != Tab.Home) { tab = Tab.Home }
    Scaffold(
        topBar = { TitleBar(stringResource(tab.title)) { SignOutMenu() } },
        bottomBar = {
            NavigationBar {
                for (entry in Tab.entries) {
                    NavigationBarItem(
                        selected = entry == tab,
                        onClick = { tab = entry },
                        icon = { Icon(painterResource(entry.icon), contentDescription = null) },
                        label = { Text(stringResource(entry.title)) },
                    )
                }
            }
        },
    ) { insets ->
        // By name, because the hash of the enum itself changes when Android restarts the app. Nothing would be restored.
        tabs.SaveableStateProvider(tab.name) {
            when (tab) {
                Tab.Home -> HomeTab(insets, onOpenBook, onOpenSeries)
                Tab.Libraries -> LibrariesTab(insets, onOpenLibrary)
            }
        }
    }
}
