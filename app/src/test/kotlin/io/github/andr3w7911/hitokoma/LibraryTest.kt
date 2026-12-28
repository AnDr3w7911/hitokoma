package io.github.andr3w7911.hitokoma

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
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
import kotlinx.coroutines.CompletableDeferred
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
            compose.onNodeWithText("Comics").assert(
                SemanticsMatcher("says what a tap does") {
                    it.config.getOrNull(SemanticsActions.OnClick)?.label == "Pick another library"
                },
            )
            tap("Comics")
            waitForList()
            compose.onNodeWithText("Comics").assertIsSelected()
            compose.onNodeWithText("USB stick").assertIsNotSelected()
            compose.onNodeWithText("All libraries").assertIsNotSelected()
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
            waitFor(hasText("Manga") and hasText("1 of 3 read\nComics"))
            tap("All libraries")
            tap("Comics")
            waitFor(hasText("Manga") and hasText("1 of 3 read"))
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
    fun `picking a library again shows what's new in it`() {
        val cover = "/api/v1/series/zebra/thumbnail"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTab("Series")
            tap("USB stick")
            waitFor("This library is empty.")
            komga.moveSeries("zebra", libraryId = "usb")
            tap("USB stick")
            tap("USB stick")
            waitFor("Zebra")
            waitUntil { images.memoryCache!!.keys.any { cover in it.key } }
            komga.imageVersions += cover to 1
            komga.sentImages.clear()
            tap("USB stick")
            tap("USB stick")
            waitUntil { cover in komga.sentImages }
        }
    }

    @Test
    fun `says so if no library has anything in it`() {
        komga.deleted += listOf("ser", "manga", "zebra")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTab("Series")
            tap("All libraries")
            waitFor("These libraries are empty.")
        }
    }

    @Test
    fun `the second tap of a double tap on a library doesn't open a series`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForLibraries()
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("Comics").performClick()
            // The clock may only move a little, however long the list takes to load.
            var pause = 10L
            while (compose.onAllNodes(hasText("Manga")).fetchSemanticsNodes().isEmpty()) {
                check(pause < 10_000) { "The list didn't load" }
                Thread.sleep(pause)
                compose.mainClock.advanceTimeByFrame()
                pause *= 2
            }
            compose.onNodeWithText("Manga").performClick()
            compose.mainClock.autoAdvance = true
            waitABit()
            compose.onNodeWithText("Comics").assertIsDisplayed()
            tap("Manga")
            waitFor("Volume 1")
        }
    }

    @Test
    fun `the library stays as the user left it until they pick again`() {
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
            openTab("Home")
            openTab("Series")
            tap("Series 20")
            waitFor(hasContentDescription("Back"))
            scenario.goBack()
            waitFor(hasText("Series 20") and hasText("1 book"))
            compose.onNodeWithText("Series 20").assertIsDisplayed()
            tap("USB stick")
            tap("USB stick")
            waitFor("Series 1")
            compose.onNodeWithText("Series 1").assertIsDisplayed()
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
    fun `going back leads to Home right away if the picked library is gone`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openComics()
            tap("Comics")
            waitForList()
            scenario.savedState()
        }
        komga.libraries.remove("lib")
        restoreApp(state) { activity ->
            waitForList()
            compose.waitForIdle()
            activity.onBackPressedDispatcher.onBackPressed()
            waitFor(isHeading() and hasText("Continue reading"))
        }
    }

    @Test
    fun `the menu stays open when the libraries arrive`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitFor("Manga")
        }
        komga.readyToList = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            compose.onNodeWithContentDescription("More options").performClick()
            waitFor("Sign out")
            komga.readyToList.complete(Unit)
            waitFor("Manga")
            compose.onNodeWithText("Sign out").assertIsDisplayed()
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
