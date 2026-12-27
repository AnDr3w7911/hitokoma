package io.github.andr3w7911.hitokoma

import android.os.Looper
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/** Searching in every library, in the real app. */
class SearchTest : WholeAppTest() {
    private val field = hasSetTextAction()

    private fun inGroup(title: String) = hasClickAction() and hasAnyAncestor(hasAnyChild(isHeading() and hasText(title)))

    private fun result(group: String, line: String) = inGroup(group) and hasText(line)

    /** The text below each cover in this group, from the start. */
    private fun group(title: String): List<List<String>> = compose.onAllNodes(inGroup(title)).fetchSemanticsNodes()
        .map { node -> node.config[SemanticsProperties.Text].map { it.text } }

    private fun waitForGroup(title: String, vararg results: List<String>) {
        try {
            waitUntil { group(title) == results.toList() }
        } catch (_: Throwable) {
            assertEquals(title, results.toList(), group(title))
        }
    }

    private fun headings() = compose.onAllNodes(isHeading()).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.Text].single().text }

    private fun openSearch() {
        waitFor(hasContentDescription("Search"))
        compose.onNodeWithContentDescription("Search").performClick()
        waitFor(field)
    }

    /** Replaces the text, and waits as long as the app does to see if the user goes on typing. */
    private fun search(text: String) {
        compose.onNode(field).performTextReplacement(text)
        compose.waitForIdle()
        stopTyping()
    }

    private fun stopTyping() = shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)

    private fun goBack() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    @Test
    fun `groups what it finds in every library, whichever one is picked`() {
        komga.moveSeries("zebra", libraryId = "usb")
        komga.rename("strip", "The manga strip")
        komga.readLists["Manga night"] = listOf("one", "volume")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            openSearch()
            search("manga")
            waitForGroup("Series", listOf("Manga", "3 books", "Comics"))
            waitForGroup("Books", listOf("Zebra", "The manga strip", "USB stick"))
            waitForGroup("Read lists", listOf("Manga night", "2 books"))
            assertEquals(listOf("Series", "Books", "Read lists"), headings())
        }
    }

    @Test
    fun `leaves out empty groups, what's deleted and books without pages`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("issue") // Komga couldn't read Issue 2.
            waitForGroup("Books", listOf("Space / Patrol?", "Issue 1", "Comics"))
            assertEquals(listOf("Books"), headings())
            search("novel")
            waitFor("Nothing found for “novel”.")
            assertEquals(emptyList<String>(), headings())
            komga.deleted += listOf("one", "zebra")
            for (text in listOf("issue", "zebra")) {
                search(text)
                waitFor("Nothing found for “$text”.")
            }
        }
    }

    @Test
    fun `opens a series, a book or a read list with signs in its title`() {
        komga.rename("one", "Issue 1: What?")
        komga.readLists["Summer: 2024 (best of)"] = listOf("strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("space / patrol?")
            waitFor(result("Series", "Space / Patrol?"))
            compose.onNode(result("Series", "Space / Patrol?")).performClick()
            waitFor("Issue 1: What?")
            goBack()
            search("1: w")
            waitFor(result("Books", "Issue 1: What?"))
            compose.onNode(result("Books", "Issue 1: What?")).performClick()
            waitFor("1 of 3")
            goBack()
            search("summer: 2024 (b")
            waitFor(result("Read lists", "Summer: 2024 (best of)"))
            compose.onNode(result("Read lists", "Summer: 2024 (best of)")).performClick()
            waitFor(hasText("Strip", substring = true))
        }
    }

    @Test
    fun `finds the start of a word from its first letter, and nothing for signs alone`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("z")
            waitForGroup("Series", listOf("Zebra", "1 book", "Comics"))
            komga.searches.clear()
            search("?!")
            waitFor("Nothing found for “?!”.")
            assertEquals(emptyList<String>(), komga.searches)
        }
    }

    @Test
    fun `asks once the user stops typing`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            for (letter in listOf("z", "e", "b")) {
                compose.onNode(field).performTextInput(letter)
                compose.waitForIdle()
                shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
            }
            stopTyping()
            waitForGroup("Series", listOf("Zebra", "1 book", "Comics"))
            assertEquals(List(3) { "(zeb)" }, komga.searches)
            search("zeb ") // A keyboard may add a space after a word.
            waitABit()
            assertEquals(3, komga.searches.size)
        }
    }

    @Test
    fun `keeps the results until the next ones are there, and says there are none only after that`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("manga")
            waitFor(result("Series", "Manga"))
            val slow = CompletableDeferred<Unit>()
            komga.slowSearches["(mangas)"] = slow
            search("mangas")
            waitUntil { "(mangas)" in komga.searches }
            waitABit()
            compose.onNode(result("Series", "Manga")).assertIsDisplayed()
            compose.onNode(hasText("Nothing found", substring = true)).assertDoesNotExist()
            slow.complete(Unit)
            waitFor("Nothing found for “mangas”.")
            compose.onNode(result("Series", "Manga")).assertDoesNotExist()
        }
    }

    @Test
    fun `an older answer that comes late doesn't replace a newer one`() {
        val slow = CompletableDeferred<Unit>()
        komga.slowSearches["(manga)"] = slow
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("manga")
            waitUntil { komga.searches.count { it == "(manga)" } == 3 }
            search("zebra")
            waitFor(result("Series", "Zebra"))
            slow.complete(Unit)
            waitABit()
            compose.onNode(result("Series", "Zebra")).assertIsDisplayed()
            compose.onNode(result("Series", "Manga")).assertDoesNotExist()
        }
    }

    @Test
    fun `shows the other groups if one can't be loaded, and tries that one again`() {
        komga.rename("strip", "Zebra strip")
        komga.readLists["Zebras"] = listOf("strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitFor(hasText("Zebra strip")) // Home has to be there before Komga has a problem.
            openSearch()
            komga.broken += "/api/v1/books/list"
            search("zebra")
            waitFor(result("Series", "Zebra"))
            waitFor(result("Read lists", "Zebras"))
            assertEquals(listOf("Series", "Books", "Read lists"), headings())
            compose.onNodeWithText("Komga had a problem (error 500).").assertIsDisplayed()
            komga.broken.clear()
            tap("Try again")
            waitFor(result("Books", "Zebra strip"))
        }
    }

    @Test
    fun `says what went wrong if nothing could be loaded, and tries again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            komga.failure = SocketTimeoutException()
            search("zebra")
            waitFor(hasText("Can’t reach the server.", substring = true))
            assertEquals(emptyList<String>(), headings())
            komga.failure = null
            tap("Try again")
            waitFor(result("Series", "Zebra"))
        }
    }

    @Test
    fun `doesn't say there's nothing if one of the lists couldn't be loaded`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            komga.broken += "/api/v1/readlists"
            search("nothing like this")
            waitFor("Komga had a problem (error 500).")
            komga.broken.clear()
            tap("Try again")
            waitFor("Nothing found for “nothing like this”.")
        }
    }

    @Test
    fun `keeps the text and the results when the user comes back, and shows what they read`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            compose.onNode(field).assertIsFocused()
            search("volume 1")
            waitForGroup("Books", listOf("Manga", "Volume 1", "Comics"))
            val asked = komga.searches.size
            compose.onNode(result("Books", "Volume 1")).performClick()
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeRight() } // It's manga.
            waitFor("2 of 3")
            goBack()
            waitFor(result("Books", "Volume 1"))
            waitFor(hasReadBar(2 / 3f) and hasAnyAncestor(hasAnyChild(isHeading() and hasText("Books"))))
            compose.onNode(field and hasText("volume 1")).assertIsNotFocused()
            stopTyping()
            waitABit()
            assertEquals(asked, komga.searches.size)
        }
    }

    @Test
    fun `finds the same again after Android closed the app`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openSearch()
            search("volume 1")
            waitFor(result("Books", "Volume 1"))
            compose.onNode(result("Books", "Volume 1")).performClick()
            waitFor("1 of 3")
            scenario.savedState()
        }
        restoreApp(state) {
            waitFor("1 of 3")
            goBack()
            waitFor(field and hasText("volume 1"))
            compose.waitForIdle()
            stopTyping()
            waitFor(result("Books", "Volume 1"))
            goBack()
            waitFor("Home")
        }
    }

    @Test
    fun `loads more of a group as the user scrolls, and stays there when they come back`() {
        komga.fillLibrary("usb", count = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("series")
            waitFor(result("Series", "Series 1"))
            val row = hasScrollToNodeAction() and hasAnySibling(isHeading() and hasText("Series"))
            waitUntil { runCatching { compose.onNode(row).performScrollToNode(hasText("Series 60")) }.isSuccess }
            compose.onNode(result("Series", "Series 60")).performClick()
            waitFor("Book 60")
            goBack()
            waitFor(result("Series", "Series 60"))
            compose.onNode(result("Series", "Series 60")).assertIsDisplayed()
            search("serie")
            waitFor(result("Series", "Series 1"))
            compose.onNode(result("Series", "Series 1")).assertIsDisplayed()
        }
    }

    @Test
    fun `holding a book offers the same as elsewhere`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("volume 2")
            waitFor(result("Books", "Volume 2"))
            waitFor(hasReadBar(42 / 180f))
            compose.onNode(result("Books", "Volume 2")).performTouchInput { longClick() }
            tap("Mark as read")
            waitUntil { compose.onAllNodes(hasReadBar(42 / 180f)).fetchSemanticsNodes().isEmpty() }
            compose.onNode(result("Books", "Volume 2")).performTouchInput { longClick() }
            tap("Read incognito")
            waitFor(hasContentDescription("Incognito"))
        }
    }

    @Test
    fun `can be opened from every tab, and goes back there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            for (tab in listOf("Home", "Series", "Books", "Read lists")) {
                openTab(tab)
                openSearch()
                goBack()
                waitFor(if (tab == "Home") hasText("Continue reading") else hasText("Comics"))
            }
        }
    }

    @Test
    fun `the button in the text field clears it and the results`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            compose.onNodeWithContentDescription("Clear").assertDoesNotExist()
            search("zebra")
            waitFor(result("Series", "Zebra"))
            compose.onNode(field).performImeAction()
            compose.onNode(field).assertIsNotFocused()
            compose.onNodeWithContentDescription("Clear").performClick()
            waitUntil { headings().isEmpty() }
            compose.onNode(field).assertIsFocused()
            compose.onNodeWithText("Series, books and read lists").assertIsDisplayed()
        }
    }

    @Test
    fun `the keyboard goes away when the user scrolls, with the phone on its side`() {
        RuntimeEnvironment.setQualifiers("w740dp-h360dp-land")
        komga.readLists["Manga night"] = listOf("one")
        komga.rename("strip", "Manga strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("manga")
            waitFor(result("Read lists", "Manga night"))
            compose.onNode(field).assertIsFocused()
            compose.onRoot().performTouchInput { swipeUp() }
            compose.onNode(field).assertIsNotFocused()
            compose.onNode(result("Read lists", "Manga night")).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `tells TalkBack that there are results, or that there are none`() {
        val isReadOut = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("zebra")
            waitFor(isReadOut and hasContentDescription("Results for “zebra”"))
            search("zebras")
            waitFor(isReadOut and hasText("Nothing found for “zebras”."))
        }
    }

    @Test
    fun `shows results without the libraries' names if those can't be loaded, and with them the next time`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            komga.broken += "/api/v1/libraries"
            search("zebra")
            waitForGroup("Series", listOf("Zebra", "1 book"))
            komga.broken.clear()
            search("manga")
            waitForGroup("Series", listOf("Manga", "3 books", "Comics"))
            assertFalse(compose.onAllNodes(hasText("Zebra")).fetchSemanticsNodes().isNotEmpty())
        }
    }
}
