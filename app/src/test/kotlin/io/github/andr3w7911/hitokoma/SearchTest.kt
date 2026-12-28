package io.github.andr3w7911.hitokoma

import android.os.Looper
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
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
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Searching in every library, in the real app. */
class SearchTest : WholeAppTest() {
    private val field = hasSetTextAction()
    private val isBusy = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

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

    private fun row(title: String) = hasScrollToNodeAction() and hasAnySibling(isHeading() and hasText(title))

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
            waitForGroup("Series", listOf("Manga", "1 of 3 read", "Comics"))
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
            search("space/zebra") // Both have to be there.
            waitFor("Nothing found for “space/zebra”.")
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
            assertEquals(listOf("(name:zeb)", "(title:zeb)", "(title:zeb)"), komga.searches.sorted())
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
            komga.slowSearches["(title:mangas)"] = slow
            search("mangas")
            waitUntil { "(title:mangas)" in komga.searches }
            waitABit()
            compose.onNode(isBusy).assertIsDisplayed()
            compose.onNode(result("Series", "Manga")).assertIsDisplayed()
            compose.onNode(hasText("Nothing found", substring = true)).assertDoesNotExist()
            slow.complete(Unit)
            waitFor("Nothing found for “mangas”.")
            compose.onNode(result("Series", "Manga")).assertDoesNotExist()
            compose.onNode(isBusy).assertDoesNotExist()
        }
    }

    @Test
    fun `an older answer that comes late doesn't replace a newer one`() {
        val slow = CompletableDeferred<Unit>()
        komga.slowSearches["(title:manga)"] = slow
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("manga")
            waitUntil { komga.searches.count { it == "(title:manga)" || it == "(name:manga)" } == 3 }
            search("zebra")
            waitFor(result("Series", "Zebra"))
            slow.complete(Unit)
            waitABit()
            compose.onNode(result("Series", "Zebra")).assertIsDisplayed()
            compose.onNode(result("Series", "Manga")).assertDoesNotExist()
        }
    }

    @Test
    fun `doesn't wait long for one that's stuck, and shows it once it's there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitFor(hasText("Volume 2")) // Home lists books too.
            openSearch()
            komga.readyToListBooks = CompletableDeferred()
            komga.readyToList = CompletableDeferred()
            search("volume")
            waitUntil { komga.searches.size == 3 }
            waitABit()
            assertEquals(emptyList<String>(), headings())
            passMaxWait()
            compose.onNode(isBusy).assertIsDisplayed()
            compose.onNode(hasText("Nothing found", substring = true)).assertDoesNotExist()
            search("manga")
            waitUntil { komga.searches.size == 6 }
            passMaxWait()
            waitForGroup("Series", listOf("Manga", "1 of 3 read"))
            assertEquals(listOf("Series", "Books"), headings())
            komga.readyToList.complete(Unit)
            waitForGroup("Series", listOf("Manga", "1 of 3 read", "Comics"))
            komga.readyToListBooks.complete(Unit)
            waitUntil { headings() == listOf("Series") }
        }
    }

    private fun passMaxWait() {
        waitABit()
        shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
        compose.waitForIdle()
    }

    @Test
    fun `finds a book that comes after many without pages`() {
        komga.fillLibrary("usb", count = 120, ofText = true)
        komga.fillLibrary("lib", count = 1)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("book")
            waitForGroup("Books", listOf("Series 1", "Book 1", "Comics"))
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
    fun `rows are as high with a short title as with a long one, also with large text`() {
        komga.rename("strip", "Short")
        komga.rename("one", "Something longer that doesn't fit below the cover, not even on two lines")
        for (scale in listOf(1f, 1.3f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            ActivityScenario.launch(MainActivity::class.java).use {
                if (scale == 1f) signIn()
                openSearch()
                val heights = mapOf("short" to "Zebra", "something longer" to "Space / Patrol?").map { (text, series) ->
                    search(text)
                    waitFor(result("Books", series))
                    compose.onNode(row("Books")).fetchSemanticsNode().size.height
                }
                assertEquals("With text at $scale", heights.first(), heights.last())
            }
        }
    }

    @Test
    fun `a row has the first 20, and there's a page with all of them`() {
        komga.fillLibrary("usb", count = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("series")
            waitFor(result("Series", "Series 1"))
            compose.onNode(row("Series")).performScrollToNode(hasText("Series 20"))
            waitABit()
            assertEquals(listOf("(name:series)", "(title:series)", "(title:series)"), komga.searches.sorted())
            tap("Show all")
            waitFor("Series with “series”")
            waitFor("1 book\nUSB stick")
            waitUntil { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Series 60")) }.isSuccess }
            tap("Series 60")
            waitFor("Book 60")
            goBack()
            waitFor("Series 60")
            goBack()
            waitFor(result("Series", "Series 20"))
            compose.onNode(result("Series", "Series 20")).assertIsDisplayed()
            compose.onNode(field and hasText("series")).assertIsNotFocused()
        }
    }

    @Test
    fun `the page with all books leaves out those without pages, and shows what was read`() {
        komga.fillLibrary("usb", count = 30, ofText = true)
        komga.fillLibrary("lib", count = 30)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("book")
            waitFor(result("Books", "Book 1"))
            tap("Show all")
            waitFor("Books with “book”")
            waitFor("Book 1\n1 page\nComics")
            compose.onNode(hasText("USB stick", substring = true)).assertDoesNotExist()
            holdAndTap("Book 1\n1 page\nComics", "Mark as read")
            waitFor(hasStateDescription("Read"))
            tap("Book 1\n1 page\nComics")
            waitFor("1 of 1")
        }
    }

    @Test
    fun `the page with all read lists opens one, and is still there after Android closed the app`() {
        for (number in 10..40) komga.readLists["Night: part $number"] = listOf("strip")
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openSearch()
            search("night: p")
            waitFor(result("Read lists", "Night: part 10"))
            tap("Show all")
            waitFor("Read lists with “night: p”")
            waitFor("Night: part 10")
            scenario.savedState()
        }
        restoreApp(state) {
            waitFor("Read lists with “night: p”")
            tap("Night: part 10")
            waitFor(hasText("Strip", substring = true))
            goBack()
            waitFor("Read lists with “night: p”")
            goBack()
            waitFor(field and hasText("night: p"))
        }
    }

    @Test
    fun `novels don't take the place of comics in the row`() {
        komga.libraries["disk"] = "Disk"
        komga.fillLibrary("usb", count = 1)
        komga.fillLibrary("lib", count = 30, ofText = true)
        komga.fillLibrary("disk", count = 5)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("book")
            waitFor(result("Books", "Book 1"))
            compose.onNode(row("Books")).performScrollToNode(hasText("Book 5"))
            compose.onNodeWithText("Show all").assertDoesNotExist()
        }
    }

    @Test
    fun `the page with all of them gets the libraries' names later if they can't be loaded`() {
        komga.fillLibrary("usb", count = 30)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("series")
            waitFor(result("Series", "Series 1"))
            komga.broken += "/api/v1/libraries"
            compose.onNodeWithContentDescription("Show all: Series").performClick()
            waitFor("Series with “series”")
            waitUntil { compose.onAllNodesWithText("USB stick", substring = true).fetchSemanticsNodes().isEmpty() }
            waitFor("1 book")
            komga.broken.clear()
            tap("Series 1")
            waitFor("Book 1")
            goBack()
            waitFor("1 book\nUSB stick")
        }
    }

    @Test
    fun `finds a title in a very long text`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("zebra ".repeat(2000))
            waitFor(result("Series", "Zebra"))
            waitABit()
            assertEquals(listOf("Series"), headings())
        }
    }

    @Test
    fun `clearing the text opens the keyboard again if the user has hidden it`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openSearch()
            search("zebra")
            waitFor(result("Series", "Zebra"))
            lateinit var keyboard: InputMethodManager
            scenario.onActivity {
                keyboard = it.getSystemService(InputMethodManager::class.java)
                keyboard.hideSoftInputFromWindow(it.window.decorView.windowToken, 0)
            }
            waitABit()
            compose.onNode(field).assertIsFocused()
            assertFalse(shadowOf(keyboard).isSoftInputVisible)
            compose.onNodeWithContentDescription("Clear").performClick()
            waitUntil { shadowOf(keyboard).isSoftInputVisible }
        }
    }

    @Test
    fun `offers all only if there are more`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("volume")
            waitUntil { group("Books").size == 3 }
            compose.onNodeWithText("Show all").assertDoesNotExist()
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
    fun `the keyboard comes back when the user taps the text field while the results still glide`() {
        komga.fillLibrary("usb", count = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("series")
            waitFor(result("Series", "Series 1"))
            compose.mainClock.autoAdvance = false
            compose.onNode(row("Series")).performTouchInput { swipeLeft(durationMillis = 50) }
            compose.mainClock.advanceTimeByFrame()
            compose.onNode(field).assertIsNotFocused()
            compose.onNode(field).performClick()
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            compose.onNode(field).assertIsFocused()
        }
    }

    @Test
    fun `can try again with the phone on its side and the keyboard open`() {
        RuntimeEnvironment.setQualifiers("w740dp-h360dp-land")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openSearch()
            scenario.onActivity {
                val keyboard = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 200))
                ViewCompat.dispatchApplyWindowInsets(it.window.decorView, keyboard.build())
            }
            komga.failure = SocketTimeoutException()
            search("zebra")
            waitFor("Try again")
            compose.onNode(field).assertIsFocused()
            compose.onNode(hasText("Can’t reach the server.", substring = true)).performTouchInput { swipeUp() }
            compose.onNode(field).assertIsNotFocused()
            komga.failure = null
            compose.onNodeWithText("Try again").performScrollTo().assertIsDisplayed().performClick()
            waitFor(result("Series", "Zebra"))
        }
    }

    @Test
    fun `turning the phone keeps the keyboard if it was there`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openSearch()
            search("zebra")
            waitFor(result("Series", "Zebra"))
            scenario.recreate()
            waitFor(result("Series", "Zebra"))
            compose.onNode(field).assertIsFocused().performImeAction()
            scenario.recreate()
            waitFor(result("Series", "Zebra"))
            compose.onNode(field).assertIsNotFocused()
        }
    }

    @Test
    fun `goes through the results with a hardware keyboard`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        komga.fillLibrary("usb", count = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("series")
            waitFor(result("Series", "Series 1"))
            compose.onNode(result("Series", "Series 1")).requestFocus()
            for (number in 2..10) {
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                compose.waitForIdle()
                compose.onNode(result("Series", "Series $number")).assertIsFocused().assertIsDisplayed()
            }
        }
    }

    @Test
    fun `tells TalkBack that there are results, that there are none, or what went wrong`() {
        val isReadOut = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openSearch()
            search("zebra")
            waitFor(isReadOut and hasContentDescription("Results for “zebra”"))
            search("zebras")
            waitFor(isReadOut and hasText("Nothing found for “zebras”."))
            komga.failure = SocketTimeoutException()
            search("zebra")
            waitFor(isReadOut and hasText("Can’t reach the server.", substring = true))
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
            waitForGroup("Series", listOf("Manga", "1 of 3 read", "Comics"))
            assertFalse(compose.onAllNodes(hasText("Zebra")).fetchSemanticsNodes().isNotEmpty())
        }
    }
}
