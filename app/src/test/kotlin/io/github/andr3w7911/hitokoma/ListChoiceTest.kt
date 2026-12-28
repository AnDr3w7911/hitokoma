package io.github.andr3w7911.hitokoma

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ActivityScenario
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import org.robolectric.RuntimeEnvironment
import java.io.IOException
import java.time.LocalDate

/** Sorting the long lists, and leaving out what was read, in the real app. */
class ListChoiceTest : WholeAppTest() {
    private val anyCover = hasClickAction() and hasAnyAncestor(hasScrollToNodeAction())

    private fun cover(title: String) = anyCover and hasText(title, substring = true)

    /** The first lines below the covers on screen: the title of a series, or that of a book's series and its own. */
    private fun covers(lines: Int): List<String> = compose.onAllNodes(anyCover).fetchSemanticsNodes().map { node ->
        node.config[SemanticsProperties.Text].flatMap { it.text.lines() }.take(lines).joinToString()
    }

    private fun waitForCovers(vararg titles: String, lines: Int = 1) {
        try {
            waitUntil { covers(lines) == titles.toList() }
        } catch (_: Throwable) {
            assertEquals(titles.toList(), covers(lines))
        }
    }

    private fun waitForSeries(vararg titles: String) = waitForCovers(*titles)

    private fun waitForBooks(vararg titles: String) = waitForCovers(*titles, lines = 2)

    private fun openTabOf(library: String, tab: String) {
        openTab(tab)
        tap(library)
    }

    private fun option(name: String) = hasText(name) and hasAnyAncestor(isPopup())

    /** Picks a [library] and stops the clock as soon as [there] is something, while it's still opening. */
    private fun pickUntil(library: String, there: SemanticsMatcher) {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(library).performClick()
        // The clock may only move a little, however long it takes to load.
        var pause = 10L
        while (compose.onAllNodes(there).fetchSemanticsNodes().isEmpty()) {
            check(pause < 10_000) { "It isn't there" }
            Thread.sleep(pause)
            compose.mainClock.advanceTimeByFrame()
            pause *= 2
        }
    }

    /** Taps the chip that says this to screen readers, and then an option in its menu. */
    private fun choose(chip: String, option: String) {
        waitFor(hasContentDescription(chip))
        compose.onNodeWithContentDescription(chip).performClick()
        waitFor(option(option))
        compose.onNode(option(option)).performClick()
        waitUntil { compose.onAllNodes(isPopup()).fetchSemanticsNodes().isEmpty() }
    }

    private fun scrollTo(title: String) =
        waitUntil { runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(cover(title)) }.isSuccess }

    private fun holdAndTapCover(title: String, action: String) {
        waitFor(cover(title))
        compose.onNode(cover(title)).performTouchInput { longClick() }
        tap(action)
    }

    private fun goBack() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun read(vararg books: String) =
        books.forEach { komga.progress[it] = FakeKomga.Progress(1, completed = true) }

    @Test
    fun `sorts series by title, or by when they were added, updated or released`() {
        komga.updatedSeries += "manga"
        komga.releaseDates += mapOf(
            "one" to LocalDate.of(1990, 1, 1),
            "two" to LocalDate.of(2026, 1, 1), // Komga goes by the first book of a series.
            "strip" to LocalDate.of(2010, 1, 1),
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitForSeries("Space / Patrol?", "Manga", "Zebra")
            choose("Sorted by: Title", "Recently added")
            waitForSeries("Zebra", "Manga", "Space / Patrol?")
            choose("Sorted by: Recently added", "Recently updated")
            waitForSeries("Manga", "Zebra", "Space / Patrol?")
            choose("Sorted by: Recently updated", "Release date")
            waitForSeries("Zebra", "Space / Patrol?", "Manga")
            choose("Sorted by: Release date", "Title")
            waitForSeries("Space / Patrol?", "Manga", "Zebra")
        }
    }

    @Test
    fun `sorts books by series, or by when they were added or released`() {
        komga.deleted += listOf("two", "novel", "volume3")
        komga.releaseDates += mapOf("volume2" to LocalDate.of(2001, 1, 1), "one" to LocalDate.of(2020, 1, 1))
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            waitForBooks("Space / Patrol?, Issue 1", "Manga, Volume 1", "Manga, Volume 2", "Zebra, Strip")
            compose.onNodeWithContentDescription("Sorted by: Series").performClick()
            waitFor(option("Recently added"))
            compose.onNode(option("Recently updated")).assertDoesNotExist()
            compose.onNode(option("Recently added")).performClick()
            waitForBooks("Zebra, Strip", "Manga, Volume 2", "Manga, Volume 1", "Space / Patrol?, Issue 1")
            choose("Sorted by: Recently added", "Release date")
            waitForBooks("Space / Patrol?, Issue 1", "Manga, Volume 2", "Manga, Volume 1", "Zebra, Strip")
        }
    }

    @Test
    fun `shows only series that aren't finished, or that the user is reading`() {
        read("one", "strip") // Nothing is open in the first series, but it isn't finished.
        komga.progress -= listOf("volume2", "volume3")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitForSeries("Space / Patrol?", "Manga", "Zebra")
            choose("Showing: Everything", "Not finished")
            waitForSeries("Space / Patrol?", "Manga")
            choose("Showing: Not finished", "Reading")
            waitForSeries("Space / Patrol?")
            choose("Showing: Reading", "Everything")
            waitForSeries("Space / Patrol?", "Manga", "Zebra")
        }
    }

    @Test
    fun `shows only books that aren't finished, or that the user is reading`() {
        komga.deleted += listOf("ser", "one", "two", "novel")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            waitForBooks("Manga, Volume 1", "Manga, Volume 2", "Manga, Volume 3", "Zebra, Strip")
            choose("Showing: Everything", "Not finished")
            waitForBooks("Manga, Volume 1", "Manga, Volume 2", "Zebra, Strip")
            choose("Sorted by: Series", "Recently added") // What's left out stays that way.
            waitForBooks("Zebra, Strip", "Manga, Volume 2", "Manga, Volume 1")
            choose("Showing: Not finished", "Reading")
            waitForBooks("Manga, Volume 2")
        }
    }

    @Test
    fun `says why there's nothing left, and offers to show everything`() {
        read("one", "two", "novel", "volume", "volume2", "volume3", "strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            choose("Sorted by: Title", "Recently added")
            choose("Showing: Everything", "Not finished")
            waitFor("There’s nothing unfinished in this library.")
            tap("Show everything")
            waitForSeries("Zebra", "Manga", "Space / Patrol?")
            waitFor(hasContentDescription("Showing: Everything"))
            tap("Comics")
            tap("All libraries")
            openTab("Books")
            choose("Showing: Everything", "Reading")
            waitFor("You’re not reading anything in these libraries.")
            tap("Show everything")
            waitFor(cover("Issue 1"))
        }
    }

    @Test
    fun `an empty library has nothing to show again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("USB stick", tab = "Series")
            waitFor("This library is empty.")
            compose.onNode(hasText("Show everything")).assertDoesNotExist()
        }
    }

    @Test
    fun `remembers the choice of each tab for every library, until the user signs out`() {
        komga.moveSeries("zebra", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            choose("Sorted by: Title", "Recently added")
            choose("Showing: Everything", "Not finished")
            waitForSeries("Manga", "Space / Patrol?")
            openTab("Books")
            waitFor(hasContentDescription("Sorted by: Series"))
            waitFor(hasContentDescription("Showing: Everything"))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            waitForSeries("Manga", "Space / Patrol?")
            tap("Comics")
            tap("USB stick")
            waitForSeries("Zebra")
            waitFor(hasContentDescription("Sorted by: Recently added"))
            waitFor(hasContentDescription("Showing: Not finished"))
            compose.onNodeWithContentDescription("More options").performClick()
            tap("Sign out")
            signIn()
            openComics()
            waitFor(hasContentDescription("Sorted by: Title"))
            waitFor(hasContentDescription("Showing: Everything"))
        }
    }

    @Test
    fun `a book that's finished stays with its mark until the list loads again`() {
        komga.deleted += listOf("two", "novel")
        komga.progress["one"] = FakeKomga.Progress(2)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("Comics", tab = "Books")
            choose("Showing: Everything", "Not finished")
            waitForBooks("Space / Patrol?, Issue 1", "Manga, Volume 1", "Manga, Volume 2", "Zebra, Strip")
            compose.onNode(cover("Issue 1")).performClick()
            waitFor(hasContentDescription("Page 2"))
            compose.onNodeWithContentDescription("Page 2").performTouchInput { swipeLeft() }
            waitFor("3 of 3")
            goBack()
            waitFor(cover("Issue 1") and hasStateDescription("Read"))
            holdAndTapCover("Volume 1", "Mark as read")
            waitFor(cover("Volume 1") and hasStateDescription("Read"))
            holdAndTapCover("Volume 1", "Mark as unread")
            waitFor(cover("Volume 1") and hasStateDescription("Unread"))
            waitForBooks("Space / Patrol?, Issue 1", "Manga, Volume 1", "Manga, Volume 2", "Zebra, Strip")
            tap("Comics")
            tap("Comics")
            waitForBooks("Manga, Volume 1", "Manga, Volume 2", "Zebra, Strip")
        }
    }

    @Test
    fun `a series that's finished stays with its mark until something else is chosen`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            choose("Showing: Everything", "Not finished")
            waitForSeries("Space / Patrol?", "Manga", "Zebra")
            compose.onNode(cover("Zebra")).performClick()
            holdAndTapCover("Strip", "Mark as read")
            goBack()
            waitFor(cover("Zebra") and hasStateDescription("Read"))
            choose("Sorted by: Title", "Recently added")
            waitForSeries("Manga", "Space / Patrol?")
        }
    }

    @Test
    fun `skips no book when some are finished while a part of the list is loaded`() {
        komga.fillLibrary("usb", count = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTabOf("USB stick", tab = "Books")
            choose("Showing: Everything", "Not finished")
            for (book in listOf("Series 1\nBook 1", "Series 2\nBook 2")) {
                val (series, title) = book.lines()
                val cover = anyCover and hasText(series) and hasText(title, substring = true)
                waitFor(cover)
                compose.onNode(cover).performTouchInput { longClick() }
                tap("Mark as read")
                waitFor(cover and hasStateDescription("Read"))
            }
            for (number in 49..60) scrollTo("Book $number") // Komga sends 50 at a time.
        }
    }

    @Test
    fun `starts at the top after a choice, and stays in place after a book, also when Android restarts the app`() {
        komga.fillLibrary("usb", count = 40)
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openTabOf("USB stick", tab = "Books")
            scrollTo("Book 30")
            choose("Sorted by: Series", "Recently added")
            waitFor(cover("Book 40"))
            compose.onNode(cover("Book 40")).assertIsDisplayed()
            scrollTo("Book 12")
            choose("Sorted by: Recently added", "Recently added") // It already is.
            compose.onNode(cover("Book 12")).assertIsDisplayed()
            compose.onNode(cover("Book 12")).performClick()
            waitFor(hasContentDescription("Page 1"))
            goBack()
            waitFor(cover("Book 12"))
            compose.onNode(cover("Book 12")).assertIsDisplayed()
            scenario.savedState()
        }
        restoreApp(state) {
            waitFor(cover("Book 12"))
            compose.onNode(cover("Book 12")).assertIsDisplayed()
        }
    }

    @Test
    fun `has the series the user just started, also if Komga is slow to save that`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            choose("Showing: Everything", "Reading")
            waitForSeries("Manga")
            komga.readyToSave = CompletableDeferred()
            openTab("Books")
            waitFor(cover("Issue 1"))
            compose.onNode(cover("Issue 1")).performClick()
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            waitFor("2 of 3")
            goBack()
            openTab("Series")
            tap("Comics")
            tap("Comics") // The list loads again.
            waitABit()
            komga.readyToSave.complete(Unit)
            waitForSeries("Space / Patrol?", "Manga")
        }
    }

    @Test
    fun `an empty list has the book the user started meanwhile`() {
        komga.progress.clear()
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            openTab("Books")
            choose("Showing: Everything", "Reading")
            waitFor("You’re not reading anything in this library.")
            openTab("Series")
            tap("Space / Patrol?")
            waitFor(cover("Issue 1"))
            compose.onNode(cover("Issue 1")).performClick()
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            waitFor("2 of 3")
            goBack()
            goBack()
            openTab("Books")
            waitFor(cover("Issue 1"))
        }
    }

    @Test
    fun `sorts the list also if the phone is too full to remember it`() {
        val storage = FillableStorage()
        loadKoinModules(module { single { ServerStore(storage, get(), CoroutineScope(Dispatchers.IO)) } })
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitForSeries("Space / Patrol?", "Manga", "Zebra")
            storage.isFull = true
            choose("Sorted by: Title", "Recently added")
            waitForSeries("Zebra", "Manga", "Space / Patrol?")
        }
    }

    @Test
    fun `keeps the choice when Komga can't be reached, and offers to try again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitForSeries("Space / Patrol?", "Manga", "Zebra")
            komga.failure = IOException("No connection")
            choose("Sorted by: Title", "Recently added")
            waitFor("Try again")
            komga.failure = null
            tap("Try again")
            waitForSeries("Zebra", "Manga", "Space / Patrol?")
        }
    }

    @Test
    fun `the second tap of a double tap on a library doesn't open a menu`() {
        val chip = hasContentDescription("Sorted by: Title")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForLibraries()
            compose.waitForIdle()
            pickUntil("All libraries", chip)
            compose.onNode(chip).performClick()
            compose.mainClock.autoAdvance = true
            waitABit()
            compose.onAllNodes(isPopup()).assertCountEquals(0)
            choose("Sorted by: Title", "Recently added")
            waitForSeries("Zebra", "Manga", "Space / Patrol?")
        }
    }

    @Test
    fun `an empty list isn't loaded twice when Komga answers before the library has opened`() {
        val started = komga.progress.toMap()
        komga.progress.clear()
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            choose("Showing: Everything", "Reading")
            waitFor("You’re not reading anything in this library.")
            tap("Comics")
            waitFor("All libraries")
            compose.waitForIdle()
            pickUntil("Comics", hasText("You’re not reading anything in this library."))
            komga.progress += started // It would show these if it loaded again.
            compose.mainClock.autoAdvance = true
            waitABit()
            compose.onNodeWithText("You’re not reading anything in this library.").assertIsDisplayed()
        }
    }

    @Test
    fun `large text can be scrolled when nothing is left on a phone that's held sideways`() {
        komga.progress.clear()
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            choose("Showing: Everything", "Reading")
            waitFor("Show everything")
        }
        RuntimeEnvironment.setQualifiers("w740dp-h312dp")
        RuntimeEnvironment.setFontScale(2f)
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            waitFor("Show everything")
            val button = compose.onNodeWithText("Show everything").performScrollTo()
            assertTrue(button.getUnclippedBoundsInRoot().height >= 40.dp)
            button.performClick()
            waitFor(hasContentDescription("Showing: Everything"))
        }
    }

    @Test
    fun `screen readers say what each chip shows, and which option is on`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            val chip = hasContentDescription("Showing: Everything")
            waitFor(chip and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
            compose.onNode(chip).performClick()
            waitFor(option("Everything"))
            compose.onNode(option("Everything")).assertIsSelected()
            compose.onNode(option("Not finished")).assertIsNotSelected()
            compose.onNode(option("Reading")).assertIsNotSelected()
        }
    }

    @Test
    fun `the chips go below each other when large text leaves no room`() {
        RuntimeEnvironment.setFontScale(2f)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            choose("Sorted by: Title", "Recently updated")
            choose("Showing: Everything", "Not finished")
            waitFor(cover("Zebra"))
            val order = compose.onNodeWithContentDescription("Sorted by: Recently updated").fetchSemanticsNode().boundsInRoot
            val filter = compose.onNodeWithContentDescription("Showing: Not finished").fetchSemanticsNode().boundsInRoot
            val first = compose.onNode(cover("Zebra")).fetchSemanticsNode().boundsInRoot
            assertTrue("$order, $filter", filter.top >= order.bottom && filter.left == order.left)
            assertTrue("$filter, $first", first.top >= filter.bottom)
        }
    }
}
