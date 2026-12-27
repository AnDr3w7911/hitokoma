package io.github.andr3w7911.hitokoma

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ActivityScenario
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import java.io.IOException

/** Picking a library, and what the tabs show of it, in the real app. */
class LibraryTest : WholeAppTest() {
    private fun ActivityScenario<MainActivity>.goBack() {
        compose.waitForIdle()
        onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    /** Only the list of libraries has this one, unless it's picked. */
    private fun waitForList() = waitFor("All libraries")

    private fun waitUntilGone(text: String) = waitUntil { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    @Test
    fun `asks which library to show the first time, and remembers it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTab("Series")
            waitForList()
            compose.onNodeWithText("Libraries").assertIsDisplayed()
            tap("Comics")
            waitFor("Manga")
            waitUntilGone("Libraries")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            waitFor("Manga")
            compose.onNodeWithText("Comics").assertIsDisplayed()
        }
    }

    @Test
    fun `switches to another library, or to all of them, from the title`() {
        komga.moveSeries("zebra", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitFor("Manga")
            compose.onNodeWithText("Zebra").assertDoesNotExist()
            tap("Comics")
            waitForList()
            tap("USB stick")
            waitFor("Zebra")
            waitUntilGone("Manga")
            tap("USB stick")
            tap("All libraries")
            waitFor("Zebra")
            waitFor("Manga")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            waitFor("Zebra")
            waitFor("Manga")
            compose.onNodeWithText("All libraries").assertIsDisplayed()
        }
    }

    @Test
    fun `tells which library a series is in, but only when they're all shown`() {
        komga.moveSeries("zebra", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTab("Series")
            tap("All libraries")
            waitFor(hasText("Zebra") and hasText("1 book\nUSB stick"))
            waitFor(hasText("Manga") and hasText("3 books\nComics"))
            tap("All libraries")
            tap("Comics")
            waitFor(hasText("Manga") and hasText("3 books"))
        }
    }

    @Test
    fun `asks again when the library is gone`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitFor("Manga")
        }
        komga.libraries.remove("lib")
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            waitForList()
            compose.onNodeWithText("Libraries").assertIsDisplayed()
            compose.onNodeWithText("Comics").assertDoesNotExist()
        }
    }

    @Test
    fun `asks again after signing out`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitFor("Manga")
            compose.onNodeWithContentDescription("More options").performClick()
            tap("Sign out")
            signIn()
            openTab("Series")
            waitForList()
        }
    }

    @Test
    fun `each library stays as the user left it`() {
        komga.fillLibrary("usb", count = 40)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openTab("Series")
            tap("USB stick")
            waitFor("Series 1")
            val list = compose.onNode(hasScrollToNodeAction())
            waitUntil { runCatching { list.performScrollToNode(hasText("Series 20")) }.isSuccess } // It loads a few at a time.
            compose.onNodeWithText("Series 20").assertIsDisplayed()
            tap("USB stick")
            waitForList()
            scenario.goBack()
            waitFor("Series 20")
            tap("USB stick")
            tap("Comics")
            waitFor("Manga")
            tap("Comics")
            tap("USB stick")
            waitFor("Series 20")
            openTab("Home")
            openTab("Series")
            waitFor("Series 20")
            compose.onNodeWithText("Series 20").assertIsDisplayed()
        }
    }

    @Test
    fun `going back leads from the list of libraries to the picked one, and then to Home`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openComics()
            tap("Comics")
            waitForList()
            scenario.recreate()
            waitForList()
            scenario.goBack()
            waitFor("Manga")
            waitUntilGone("All libraries")
            tap("Comics")
            waitForList()
            openTab("Series") // This closes the list too.
            waitFor("Manga")
            waitUntilGone("All libraries")
            scenario.goBack()
            waitFor(isHeading() and hasText("Continue reading"))
        }
    }

    @Test
    fun `shows the library also if the phone is too full to remember it`() {
        val storage = object : DataStore<Preferences> {
            override val data = MutableStateFlow(emptyPreferences())
            var isFull = false

            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
                if (isFull) throw IOException("No space left on device")
                return transform(data.value).also { data.value = it }
            }
        }
        loadKoinModules(module { single { ServerStore(storage, get(), CoroutineScope(Dispatchers.IO)) } })
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            storage.isFull = true
            openComics()
            waitFor("Manga")
        }
    }
}
