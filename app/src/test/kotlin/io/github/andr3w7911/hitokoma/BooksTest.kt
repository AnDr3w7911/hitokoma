package io.github.andr3w7911.hitokoma

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.net.SocketTimeoutException

/** The tabs with every book and with the read lists, in the real app. */
class BooksTest : WholeAppTest() {
    private val anyCover = hasClickAction() and hasAnyAncestor(hasScrollToNodeAction())

    /** A cover with this as its title or as one of the lines below that. */
    private fun cover(line: String) = anyCover and SemanticsMatcher("has the line $line") { line in it.lines() }

    private fun SemanticsNode.lines() =
        config.getOrElse(SemanticsProperties.Text) { emptyList() }.flatMap { it.text.lines() }

    /** What's below each cover on screen, from the start. */
    private fun covers(): List<List<String>> = compose.onAllNodes(anyCover).fetchSemanticsNodes().map { it.lines() }

    private fun waitForCovers(vararg first: List<String>) {
        try {
            waitUntil { covers().take(first.size) == first.toList() }
        } catch (_: Throwable) {
            assertEquals(first.toList(), covers().take(first.size))
        }
    }

    private fun tapCover(line: String) {
        waitFor(cover(line))
        compose.onNode(cover(line)).performClick()
    }

    private fun holdAndTapCover(line: String, action: String) {
        waitFor(cover(line))
        compose.onNode(cover(line)).performTouchInput { longClick() }
        tap(action)
    }

    private fun scrollTo(line: String) =
        waitUntil { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(cover(line)) }.isSuccess }

    /** The same book can be in several of Home's rows. */
    private fun openFromHome(book: String) {
        openTab("Home")
        waitFor(hasText(book) and hasClickAction())
        compose.onAllNodes(hasText(book) and hasClickAction())[0].performClick()
    }

    private fun markAsReadFromHome(book: String) {
        openTab("Home")
        waitFor(hasText(book) and hasClickAction())
        compose.onAllNodes(hasText(book) and hasClickAction())[0].performTouchInput { longClick() }
        tap("Mark as read")
    }

    private fun goBack() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun openTabOf(library: String, tab: String) {
        openTab(tab)
        tap(library)
    }

    @Test
    fun `shows every book of a library, whatever its series, and those the app can't open`() {
        komga.moveSeries("zebra", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            waitForCovers(
                listOf("Space / Patrol?", "Issue 1", "3 pages"),
                listOf("Space / Patrol?", "Issue 2", "No pages to show"),
                listOf("Space / Patrol?", "Novel", "No pages to show"),
                listOf("Manga", "Volume 1", "3 pages"),
            )
            compose.onNode(cover("Novel")).assertIsNotEnabled()
            scrollTo("Volume 3")
            compose.onNode(cover("Page 42 of 180")).assertIsDisplayed()
            compose.onNode(cover("Strip")).assertDoesNotExist()
        }
    }

    @Test
    fun `tells which library a book is in, but only when they're all shown`() {
        komga.moveSeries("ser", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("All libraries", tab = "Books")
            waitForCovers(listOf("Space / Patrol?", "Issue 1", "3 pages", "USB stick"))
            scrollTo("Volume 1")
            waitFor(cover("Volume 1") and cover("Comics"))
            tap("All libraries")
            tap("USB stick")
            waitForCovers(listOf("Space / Patrol?", "Issue 1", "3 pages"))
        }
    }

    @Test
    fun `a read list keeps its own order, and has all its books whatever library is picked`() {
        komga.moveSeries("zebra", libraryId = "usb")
        komga.readLists["Crossover / 1"] = listOf("volume2", "strip", "one", "volume")
        komga.readLists["On the stick"] = listOf("strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("All libraries", tab = "Read lists")
            waitForCovers(listOf("Crossover / 1", "4 books"), listOf("On the stick", "1 book"))
            tap("All libraries")
            tap("Comics")
            waitForCovers(listOf("Crossover / 1", "4 books"))
            compose.onNode(cover("On the stick")).assertDoesNotExist()
            tapCover("Crossover / 1")
            waitForCovers(
                listOf("Manga", "Volume 2", "Page 42 of 180"),
                listOf("Zebra", "Strip", "1 page"),
                listOf("Space / Patrol?", "Issue 1", "3 pages"),
                listOf("Manga", "Volume 1", "3 pages"),
            )
            compose.onNodeWithText("Crossover / 1").assertIsDisplayed()
            goBack()
            waitForCovers(listOf("Crossover / 1", "4 books"))
        }
    }

    @Test
    fun `never asks for the cover of a read list without books, because Komga wouldn't stop making it`() {
        komga.readLists["Empty"] = emptyList()
        komga.readLists["Full"] = listOf("one")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("All libraries", tab = "Read lists")
            waitForCovers(listOf("Empty", "0 books"), listOf("Full", "1 book"))
            waitUntil { "/api/v1/readlists/Full/thumbnail" in komga.sentImages }
            tapCover("Empty")
            waitFor("This read list is empty.")
            goBack()
            waitFor(cover("Empty"))
            waitABit()
            assertFalse("/api/v1/readlists/Empty/thumbnail" in komga.images)
        }
    }

    @Test
    fun `opens manga from right to left and other books from left to right, from each tab`() {
        komga.readLists["Crossover"] = listOf("one", "volume")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            tapCover("Volume 1")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeRight() }
            waitFor("2 of 3")
            goBack()
            waitFor(cover("Page 2 of 3"))
            openTab("Read lists")
            tapCover("Crossover")
            tapCover("Volume 1")
            waitFor(hasContentDescription("Page 2"))
            compose.onNodeWithContentDescription("Page 2").performTouchInput { swipeRight() }
            waitFor("3 of 3")
            goBack()
            waitFor(cover("Volume 1") and hasStateDescription("Read"))
            tapCover("Issue 1")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            waitFor("2 of 3")
        }
    }

    @Test
    fun `holding a book offers the same as in its series`() {
        komga.readLists["Crossover"] = listOf("volume2", "volume")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            holdAndTapCover("Volume 1", "Mark as read")
            waitFor(cover("Volume 1") and hasStateDescription("Read"))
            openTab("Read lists")
            tapCover("Crossover")
            holdAndTapCover("Volume 2", "Reset progress")
            waitFor(cover("Volume 2") and cover("180 pages"))
            holdAndTapCover("Volume 1", "Read incognito")
            waitFor(hasContentDescription("Incognito"))
            goBack()
            goBack()
            openTab("Books")
            scrollTo("Volume 2")
            waitFor(cover("Volume 2") and cover("180 pages")) // It was changed in the read list.
        }
    }

    @Test
    fun `the books show what was read from Home meanwhile`() {
        komga.progress["one"] = FakeKomga.Progress(1)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            waitFor(cover("Issue 1") and cover("Page 1 of 3"))
            openFromHome("Issue 1")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            waitFor("2 of 3")
            goBack()
            openTab("Books")
            waitFor(cover("Issue 1") and cover("Page 2 of 3"))
        }
    }

    @Test
    fun `the books show how far another device got in a book that was only opened, from Home`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            scrollTo("Volume 2")
            waitFor(cover("Volume 2") and cover("Page 42 of 180"))
            komga.progress["volume2"] = FakeKomga.Progress(100)
            openFromHome("Volume 2")
            waitFor("100 of 180")
            goBack()
            openTab("Books")
            waitFor(cover("Volume 2") and cover("Page 100 of 180"))
        }
    }

    @Test
    fun `the books show how far another device got while the app was in the background`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openFromHome("Volume 2")
            waitFor("42 of 180")
            goBack()
            openTabOf("Comics", tab = "Books") // The list is made after the book was opened.
            scrollTo("Volume 2")
            waitFor(cover("Volume 2") and cover("Page 42 of 180"))
            for (page in listOf(100, 120)) {
                scenario.moveToState(Lifecycle.State.CREATED)
                komga.progress["volume2"] = FakeKomga.Progress(page)
                scenario.moveToState(Lifecycle.State.RESUMED)
                waitFor(cover("Volume 2") and cover("Page $page of 180"))
            }
        }
    }

    @Test
    fun `a book that's marked while the list is loading isn't shown as it was before`() {
        komga.progress["one"] = FakeKomga.Progress(1)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("All libraries")
            tap("Comics")
            waitFor("Issue 1") // Home has to be there before the lists get slow.
            val slow = CompletableDeferred<Unit>()
            komga.readyToListBooks = slow
            openTab("Books")
            waitABit() // Komga looks the books up.
            markAsReadFromHome("Issue 1")
            waitUntil { komga.progress["one"]?.completed == true }
            openTab("Books")
            waitABit()
            slow.complete(Unit)
            waitFor(cover("Issue 1") and hasStateDescription("Read"))
        }
    }

    @Test
    fun `a book that's marked after it was opened, while the list is loading, isn't shown as it was before`() {
        komga.progress["one"] = FakeKomga.Progress(1)
        komga.progress["volume"] = FakeKomga.Progress(1)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("All libraries")
            tap("Comics")
            waitFor("Issue 1") // Home has to be there before the lists get slow.
            val slow = CompletableDeferred<Unit>()
            komga.readyToListBooks = slow
            openTab("Books")
            openFromHome("Issue 1")
            waitFor("1 of 3")
            goBack()
            openTab("Books")
            waitABit() // Now the list wants to ask about the book once it has loaded.
            komga.readyToSave = CompletableDeferred()
            markAsReadFromHome("Issue 1")
            slow.complete(Unit)
            waitABit()
            markAsReadFromHome("Volume 1") // The list always asks about the last one, so that can't be Issue 1.
            komga.readyToSave.complete(Unit)
            waitUntil { komga.progress["one"]?.completed == true }
            openTab("Books")
            waitFor(cover("Issue 1") and hasStateDescription("Read"))
        }
    }

    @Test
    fun `a book that's marked shows that right away, also while more books are loading`() {
        komga.fillLibrary("usb", count = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("USB stick", tab = "Books")
            waitFor(cover("Book 1"))
            val slow = CompletableDeferred<Unit>()
            komga.readyToListBooks = slow
            scrollTo("Book 50")
            holdAndTapCover("Book 50", "Mark as read")
            waitFor(cover("Book 50") and hasStateDescription("Read"))
            slow.complete(Unit)
            scrollTo("Book 60")
        }
    }

    @Test
    fun `a new list shows every change that Komga was slow to save`() {
        komga.readLists["Crossover"] = listOf("one", "volume")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            komga.readyToSave = CompletableDeferred()
            holdAndTapCover("Issue 1", "Mark as read")
            holdAndTapCover("Volume 1", "Mark as read")
            openTab("Read lists")
            tapCover("Crossover")
            waitForCovers(listOf("Space / Patrol?", "Issue 1", "3 pages"), listOf("Manga", "Volume 1", "3 pages"))
            komga.readyToSave.complete(Unit)
            waitUntil { compose.onAllNodes(anyCover and hasStateDescription("Read")).fetchSemanticsNodes().size == 2 }
        }
    }

    @Test
    fun `a list doesn't ask about a book it doesn't have`() {
        komga.moveSeries("zebra", libraryId = "usb")
        komga.progress["one"] = FakeKomga.Progress(1)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("USB stick", tab = "Books")
            waitFor(cover("Strip"))
            compose.onNodeWithContentDescription("Search").performClick() // Home doesn't have it either.
            waitFor(hasSetTextAction())
            compose.onNode(hasSetTextAction()).performTextReplacement("Issue 1")
            val found = hasText("Issue 1") and hasClickAction() and !hasSetTextAction()
            waitFor(found)
            compose.onNode(found).performTouchInput { longClick() }
            tap("Mark as read")
            waitFor(found and hasStateDescription("Read")) // The search asks about it, but the list shouldn't.
            waitABit()
            komga.toldAbout.clear()
            goBack()
            waitFor(cover("Strip"))
            waitABit()
            assertEquals(emptyList<String>(), komga.toldAbout)
        }
    }

    @Test
    fun `shows more read lists, and more books in one, than Komga sends at a time`() {
        komga.fillLibrary("usb", count = 60)
        for (number in 11..70) komga.readLists["List $number"] = (60 downTo 1).map { "usb$it-book" }
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Read lists")
            waitFor("No read list has a book in this library.")
            tap("Comics")
            tap("USB stick")
            scrollTo("List 70")
            tapCover("List 70")
            waitForCovers(listOf("Series 60", "Book 60", "1 page"), listOf("Series 59", "Book 59", "1 page"))
            scrollTo("Book 1")
        }
    }

    @Test
    fun `a read list stays open when Android restores the app in one of its books`() {
        komga.readLists["Crossover"] = listOf("strip", "one")
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openTabOf("Comics", tab = "Read lists")
            tapCover("Crossover")
            tapCover("Issue 1")
            waitFor(hasContentDescription("Page 1"))
            scenario.savedState()
        }
        restoreApp(state) {
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            waitFor("2 of 3")
            goBack()
            waitForCovers(listOf("Zebra", "Strip", "1 page"), listOf("Space / Patrol?", "Issue 1", "Page 2 of 3"))
            compose.onNodeWithText("Crossover").assertIsDisplayed()
            goBack()
            waitForCovers(listOf("Crossover", "2 books"))
        }
    }

    @Test
    fun `each tab stays as the user left it, and picking a library starts all of them at the top`() {
        komga.fillLibrary("usb", count = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("USB stick", tab = "Books")
            waitForCovers(listOf("Series 1", "Book 1", "1 page"))
            scrollTo("Book 60") // It loads 50 at a time.
            scrollTo("Book 20")
            openTab("Series")
            waitFor(cover("Series 1"))
            openTab("Books")
            waitFor(cover("Book 20"))
            compose.onNode(cover("Book 20")).assertIsDisplayed()
            openTab("Series")
            tap("USB stick")
            tap("USB stick")
            waitFor(cover("Series 1"))
            openTab("Books")
            waitForCovers(listOf("Series 1", "Book 1", "1 page"))
        }
    }

    @Test
    fun `says so when there's nothing to show`() {
        komga.readLists["Nothing left"] = listOf("one")
        komga.deleted += "one"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("USB stick", tab = "Books")
            waitFor("This library is empty.")
            openTab("Read lists")
            waitFor("No read list has a book in this library.")
            tap("USB stick")
            tap("All libraries")
            tapCover("Nothing left")
            waitFor("This read list is empty.")
            goBack()
            komga.readLists.clear()
            komga.deleted += listOf("two", "novel", "volume", "volume2", "volume3", "strip")
            tap("All libraries")
            tap("All libraries")
            waitFor("There are no read lists yet.")
            openTab("Books")
            waitFor("These libraries are empty.")
        }
    }

    @Test
    fun `says what went wrong, and tries again`() {
        komga.readLists["Crossover"] = listOf("one")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Series")
            waitFor("Manga")
            komga.failure = SocketTimeoutException()
            for ((tab, book) in listOf("Books" to "Issue 1", "Read lists" to "Crossover")) {
                openTab(tab)
                waitFor(hasText("Can’t reach the server.", substring = true))
                komga.failure = null
                tap("Try again")
                waitFor(cover(book))
                komga.failure = SocketTimeoutException()
            }
            komga.failure = null
            komga.readLists.clear()
            tapCover("Crossover")
            waitFor("Komga can’t find this any more.")
            komga.readLists["Crossover"] = listOf("one")
            tap("Try again")
            waitFor(cover("Issue 1"))
        }
    }
}
