package io.github.andr3w7911.hitokoma

import android.os.Looper
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

/** What the covers show about how far the user got, and what screen readers say about that, in the real app. */
class ReadMarksTest : WholeAppTest() {
    private fun cover(title: String) = hasClickAction() and hasText(title)

    private fun inRow(row: String) = hasAnyAncestor(hasAnyChild(isHeading() and hasText(row)))

    private fun waitForState(cover: SemanticsMatcher, state: String) = waitFor(cover and hasStateDescription(state))

    private fun goBack() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun search(text: String) {
        waitFor(hasContentDescription("Search"))
        compose.onNodeWithContentDescription("Search").performClick()
        waitFor(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextReplacement(text)
    }

    /** How much of the place for a mark is white, and how much is darker than the cover, which is blue. */
    private fun corner(cover: SemanticsMatcher): Pair<Float, Float> {
        val pixels = compose.onNode(cover).captureToImage().toPixelMap()
        val colors = (6 until 30).flatMap { y -> (6 until 30).map { x -> pixels[pixels.width - 1 - x, y] } }
        fun part(count: Int) = count.toFloat() / colors.size
        return part(colors.count { it.luminance() > 0.9f }) to part(colors.count { it.blue < 0.5f })
    }

    @Test
    fun `a series shows how many of its books aren't finished, and has a tick once they all are`() {
        // Komga doesn't call a book unread that was started, so it has nothing unread in the first series.
        komga.progress += listOf("one", "two").associateWith { FakeKomga.Progress(1, completed = true) }
        komga.progress["novel"] = FakeKomga.Progress(42)
        komga.progress["strip"] = FakeKomga.Progress(1, completed = true)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitForState(cover("Space / Patrol?"), "1 left to read")
            waitForState(cover("Manga"), "2 left to read")
            waitForState(cover("Zebra"), "Read")
            waitUntil { corner(cover("Zebra")).second > 0.2f }
            val (whiteOfNumber, _) = corner(cover("Manga"))
            val (whiteOfTick, darkOfTick) = corner(cover("Zebra"))
            assertTrue("$whiteOfNumber", whiteOfNumber > 0.5f)
            assertTrue("$whiteOfTick, $darkOfTick", whiteOfTick in 0.01f..0.2f && darkOfTick > 0.5f)
        }
    }

    @Test
    fun `a book is unread, started or read, also when the app can't open it`() {
        komga.progress["two"] = FakeKomga.Progress(1) // It was fine until its file was replaced by a broken one.
        komga.progress["novel"] = FakeKomga.Progress(312, completed = true)
        komga.progress["volume2"] = FakeKomga.Progress(43) // That's 23.9%.
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Space / Patrol?")
            waitForState(cover("Issue 1") and hasText("3 pages"), "Unread")
            waitForState(cover("Issue 2"), "Started, 0%")
            waitFor(hasReadBar(0f) and SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
            waitForState(cover("Novel") and hasText("No pages to show"), "Read")
            goBack()
            tap("Manga")
            waitForState(cover("Volume 1"), "Unread")
            waitForState(cover("Volume 2") and hasText("Page 43 of 180"), "Started, 24%")
            waitForState(cover("Volume 3") and hasText("190 pages"), "Read")
            waitUntil { corner(cover("Volume 3")).second > 0.2f }
            assertEquals("There's no mark on an unread book", 0f to 0f, corner(cover("Volume 1")))
        }
    }

    @Test
    fun `the marks are the same on Home and in the search`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForState(cover("Volume 2") and inRow("Continue reading"), "Started, 23%")
            waitForState(cover("Strip") and inRow("Recently added"), "Unread")
            waitForState(cover("Manga") and inRow("Recent series"), "2 left to read")
            waitForState(cover("Zebra") and inRow("Discover"), "1 left to read")
            waitForState(cover("Volume 3") and inRow("Recently finished"), "Read")
            search("volume")
            waitForState(cover("Volume 1"), "Unread")
            waitForState(cover("Volume 2"), "Started, 23%")
            search("manga")
            waitForState(cover("Manga"), "2 left to read")
        }
    }

    @Test
    fun `the list of series follows when a book is finished, and when it's marked as unread again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            for (page in 1..2) {
                waitFor(hasContentDescription("Page $page"))
                compose.onNodeWithContentDescription("Page $page").performTouchInput { swipeRight() }
            }
            waitFor("3 of 3")
            goBack()
            waitForState(cover("Volume 1"), "Read")
            goBack()
            waitForState(cover("Manga"), "1 left to read")
            tap("Manga")
            holdAndTap("Volume 1", "Mark as unread")
            waitForState(cover("Volume 1"), "Unread")
            goBack()
            waitForState(cover("Manga"), "2 left to read")
        }
    }

    @Test
    fun `the list of series follows when a book is marked in another tab`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitForState(cover("Manga"), "2 left to read")
            openTab("Books")
            holdAndTap("Volume 1\n3 pages", "Mark as read")
            waitForState(cover("Volume 1\n3 pages"), "Read")
            openTab("Series")
            waitForState(cover("Manga"), "1 left to read")
        }
    }

    @Test
    fun `an answer from before another book of the series was marked doesn't replace a newer one`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 1", "Mark as read")
            sentProgress("volume")
            val slow = CompletableDeferred<Unit>()
            komga.readyToTellSeries = slow
            goBack()
            waitUntil { komga.toldAboutSeries.lastOrNull() == "manga" }
            komga.readyToTellSeries = CompletableDeferred(Unit)
            tap("Manga")
            holdAndTap("Volume 2", "Mark as read")
            sentProgress("volume2")
            goBack()
            waitForState(cover("Manga"), "Read")
            slow.complete(Unit)
            waitABit()
            waitForState(cover("Manga"), "Read")
        }
    }

    @Test
    fun `what the search found follows too, in the rows and in the whole list`() {
        komga.fillLibrary("lib", count = 30)
        ActivityScenario.launch(MainActivity::class.java).use {
            fun markInSeries(action: String) {
                holdAndTap("Book 1", action)
                goBack()
            }
            signIn()
            search("series")
            waitForState(cover("Series 1"), "1 left to read")
            compose.onNode(cover("Series 1")).performClick()
            markInSeries("Mark as read")
            waitForState(cover("Series 1"), "Read")
            compose.onNodeWithContentDescription("Show all: Series").performClick()
            waitForState(cover("Series 1"), "Read")
            compose.onNode(cover("Series 1")).performClick()
            markInSeries("Mark as unread")
            waitForState(cover("Series 1"), "1 left to read")
        }
    }

    @Test
    fun `a series shows that another device changed the book that was read last here`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 1", "Mark as read")
            goBack()
            waitForState(cover("Manga"), "1 left to read")
            komga.progress.remove("volume")
            scenario.moveToState(Lifecycle.State.STARTED).moveToState(Lifecycle.State.RESUMED)
            waitForState(cover("Manga"), "2 left to read")
        }
    }

    @Test
    fun `marking a book in the search also changes its series there`() {
        komga.rename("volume", "Manga 1")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            search("manga")
            waitForState(cover("Manga") and inRow("Series"), "2 left to read")
            holdAndTap("Manga 1", "Mark as read")
            waitForState(cover("Manga") and inRow("Series"), "1 left to read")
            holdAndTap("Manga 1", "Mark as unread")
            waitForState(cover("Manga") and inRow("Series"), "2 left to read")
        }
    }

    @Test
    fun `the search finds series without waiting for a page that takes long to save`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitFor(hasText("Strip"))
            komga.readyToSave = CompletableDeferred()
            holdAndTap("Strip", "Mark as read")
            search("zebra")
            repeat(2) { // Once to stop typing, and once for the longest that the search waits for all of its lists.
                waitABit()
                shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            }
            waitABit()
            compose.onNode(cover("Zebra") and hasStateDescription("1 left to read")).assertExists()
            komga.readyToSave.complete(Unit)
            waitForState(cover("Zebra"), "Read")
        }
    }

    @Test
    fun `the search doesn't ask about a book that was read before`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            holdAndTap("Strip", "Mark as read")
            sentProgress("strip")
            search("zebra")
            waitForState(cover("Zebra"), "Read")
            waitABit()
            assertEquals(emptyList<String>(), komga.toldAbout)
        }
    }

    @Test
    fun `Discover keeps its series, but shows what's left of them`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            val series = cover("Space / Patrol?") and inRow("Discover")
            fun openSeries() {
                // Only the closest list scrolls, so this takes one step for the row and one for the cover in it.
                compose.onNode(hasScrollAction() and hasAnySibling(isHeading() and hasText("Discover"))).performScrollTo()
                compose.onNode(series).performScrollTo().performClick()
            }
            signIn()
            waitForState(series, "3 left to read")
            openSeries()
            holdAndTap("Issue 1", "Mark as read")
            goBack()
            waitForState(series, "2 left to read")
            openSeries()
            holdAndTap("Issue 1", "Mark as unread")
            goBack()
            waitForState(series, "3 left to read")
            assertEquals(1, komga.randomPicks)
        }
    }

    @Test
    fun `Discover shows a book that took long to save, also when the app was just opened`() {
        val series = cover("Zebra") and inRow("Discover")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForState(series, "1 left to read")
            komga.readyToSave = CompletableDeferred()
            holdAndTap("Strip", "Mark as read")
            compose.waitForIdle()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForState(series, "1 left to read") // It doesn't wait forever.
            komga.readyToSave.complete(Unit)
            waitForState(series, "Read")
        }
    }

    @Test
    fun `a series stays as it was while Komga can't say what's left of it, and doesn't hold up the others`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun comeBack() = scenario.moveToState(Lifecycle.State.STARTED).moveToState(Lifecycle.State.RESUMED)
            fun discovered(title: String) = cover(title) and inRow("Discover")
            signIn()
            openComics()
            waitForState(cover("Zebra"), "1 left to read")
            openTab("Home")
            waitForState(discovered("Space / Patrol?"), "3 left to read")
            komga.progress["one"] = FakeKomga.Progress(3, completed = true)
            comeBack()
            waitForState(discovered("Space / Patrol?"), "2 left to read")
            komga.broken += "/api/v1/series/ser"
            komga.fillLibrary("usb", count = 20) // So many series were read later that this one isn't among the last.
            for (number in 1..20) komga.progress["usb$number-book"] = FakeKomga.Progress(1, completed = true)
            komga.progress["strip"] = FakeKomga.Progress(1, completed = true)
            komga.progress.remove("one")
            comeBack()
            waitForState(discovered("Zebra"), "Read")
            waitForState(discovered("Space / Patrol?"), "2 left to read")
            komga.broken.clear()
            comeBack()
            waitForState(discovered("Space / Patrol?"), "3 left to read")

            openTab("Books")
            holdAndTap("Issue 1\n3 pages", "Mark as read")
            waitForState(cover("Issue 1\n3 pages"), "Read")
            komga.broken += "/api/v1/series/ser"
            openTab("Series")
            waitABit()
            waitForState(cover("Space / Patrol?"), "3 left to read")
            komga.broken.clear()
            comeBack()
            waitForState(cover("Space / Patrol?"), "2 left to read")
        }
    }
}
