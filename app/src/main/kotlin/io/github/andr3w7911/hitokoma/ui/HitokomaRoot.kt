package io.github.andr3w7911.hitokoma.ui

import android.content.pm.ActivityInfo
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.andr3w7911.hitokoma.ModelDownloads
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.R
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaReadList
import io.github.andr3w7911.hitokoma.data.komga.KomgaSeries
import io.github.andr3w7911.hitokoma.data.local.SavedServer
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import io.github.andr3w7911.hitokoma.ui.browse.BooksScreen
import io.github.andr3w7911.hitokoma.ui.browse.FoundKind
import io.github.andr3w7911.hitokoma.ui.browse.FoundScreen
import io.github.andr3w7911.hitokoma.ui.browse.ReadListScreen
import io.github.andr3w7911.hitokoma.ui.browse.SearchScreen
import io.github.andr3w7911.hitokoma.ui.browse.TabsScreen
import io.github.andr3w7911.hitokoma.ui.connect.ConnectScreen
import io.github.andr3w7911.hitokoma.ui.read.ReaderScreen
import kotlinx.serialization.Serializable
import org.koin.compose.koinInject

// Not private: Navigation looks the routes up by reflection.
@Serializable
internal data object TabsRoute

// Titles have a default so Navigation passes them as optional values, which may hold any text.
@Serializable
internal data class BooksRoute(val seriesId: String, val rightToLeft: Boolean, val title: String = "")

@Serializable
internal data object SearchRoute

@Serializable
internal data class FoundRoute(val kind: FoundKind, val text: String = "")

@Serializable
internal data class ReadListRoute(val readListId: String, val title: String = "")

@Serializable
internal data object LicensesRoute

@Serializable
internal data class LicenseRoute(val libraryId: String, val name: String = "")

/**
 * A book opened from the read list with the ID [readListId] goes on in that list. One opened from its series goes on
 * [inSeries]. From anywhere else, it goes on where the user was reading it before. One that comes after another starts
 * [atPanels] if the user was reading those, with the screen turned to the same [direction].
 */
@Serializable
internal data class ReaderRoute(
    val bookId: String,
    val incognito: Boolean,
    val title: String = "",
    val readListId: String? = null,
    val inSeries: Boolean = false,
    val atPanels: Boolean = false,
    val direction: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
)

/** Shows the sign-in screen until a server is saved, then the comics on it. */
@Composable
fun HitokomaRoot(store: ServerStore = koinInject()) {
    val saved by store.saved.collectAsStateWithLifecycle()
    when (val current = saved) {
        SavedServer.Loading -> Surface(Modifier.fillMaxSize()) {}
        SavedServer.None -> {
            ScreenDirection()
            ConnectScreen()
        }
        is SavedServer.Found -> key(current.server.url) {
            // Without an owner of its own, Navigation would keep the screens' view models until the app closes.
            CompositionLocalProvider(LocalViewModelStoreOwner provides rememberViewModelStoreOwner()) { Comics() }
        }
    }
}

/**
 * Taps are ignored while a screen opens, so this is much shorter than Navigation's own 700. It's still long enough for
 * the second tap of a double tap to be ignored, which would otherwise count on the next screen.
 */
const val FADE_MILLIS = 300

@Composable
private fun Comics(progress: ProgressSaver = koinInject(), models: ModelDownloads = koinInject()) {
    LifecycleEventEffect(Lifecycle.Event.ON_START) { models.onAppOpened() }
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    if (current?.destination?.hasRoute<ReaderRoute>() == false) ScreenDirection() // The reader sets its own.
    val markFailure by progress.markFailure.collectAsStateWithLifecycle()
    markFailure?.let { error ->
        // Here, because the user may be on another screen by the time it fails.
        FailureDialog(
            title = stringResource(R.string.mark_failed),
            text = errorText(error),
            onDismiss = progress::onMarkFailureSeen,
        )
    }
    val openSeries = { series: KomgaSeries ->
        nav.navigate(BooksRoute(series.id, series.rightToLeft, series.metadata.title))
    }
    val openReadList = { list: KomgaReadList -> nav.navigate(ReadListRoute(list.id, list.name)) }
    val openBook = { book: KomgaBook, incognito: Boolean ->
        nav.navigate(ReaderRoute(book.id, incognito, book.metadata.title))
    }
    NavHost(
        nav,
        startDestination = TabsRoute,
        enterTransition = { fadeIn(tween(FADE_MILLIS)) },
        exitTransition = { fadeOut(tween(FADE_MILLIS)) },
    ) {
        composable<TabsRoute> {
            TabsScreen(
                openBook,
                openSeries,
                openReadList,
                onSearch = { nav.navigate(SearchRoute) },
                onLicenses = { nav.navigate(LicensesRoute) },
            )
        }
        composable<LicensesRoute> {
            LicensesScreen(onOpen = { nav.navigate(LicenseRoute(it.uniqueId, it.name)) }, onBack = nav::navigateUp)
        }
        composable<LicenseRoute> { entry ->
            val route = entry.toRoute<LicenseRoute>()
            LicenseScreen(route.libraryId, route.name, onBack = nav::navigateUp)
        }
        composable<SearchRoute> {
            SearchScreen(
                openBook,
                openSeries,
                openReadList,
                onShowAll = { kind, text -> nav.navigate(FoundRoute(kind, text)) },
                onBack = nav::navigateUp,
            )
        }
        composable<FoundRoute> { entry ->
            val route = entry.toRoute<FoundRoute>()
            FoundScreen(route.kind, route.text, openBook, openSeries, openReadList, onBack = nav::navigateUp)
        }
        composable<BooksRoute> { entry ->
            val route = entry.toRoute<BooksRoute>()
            val openInSeries = { book: KomgaBook, incognito: Boolean ->
                nav.navigate(ReaderRoute(book.id, incognito, book.metadata.title, inSeries = true))
            }
            BooksScreen(
                seriesId = route.seriesId,
                title = route.title,
                rightToLeft = route.rightToLeft,
                onOpen = openInSeries,
                onBack = nav::navigateUp,
            )
        }
        composable<ReadListRoute> { entry ->
            val route = entry.toRoute<ReadListRoute>()
            val openInList = { book: KomgaBook, incognito: Boolean ->
                nav.navigate(ReaderRoute(book.id, incognito, book.metadata.title, route.readListId))
            }
            ReadListScreen(route.readListId, route.title, onOpen = openInList, onBack = nav::navigateUp)
        }
        composable<ReaderRoute> { entry ->
            val route = entry.toRoute<ReaderRoute>()
            ReaderScreen(
                route,
                // It takes this book's place, so that going back leads to where the first one was opened.
                onGoOn = { nav.navigate(it) { popUpTo<ReaderRoute> { inclusive = true } } },
                onBack = nav::navigateUp,
            )
        }
    }
}
