package io.github.andr3w7911.hitokoma

import android.content.pm.ActivityInfo
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.get
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.io.IOException

/** Goes to other parts of a manga in the overview of all its 180 pages. The user left it at page 42. */
class OverviewTest : WholeAppTest() {
    /** A page in the overview. In the reader, a page can't be selected. */
    private fun cell(page: Int) = hasContentDescription("Page $page") and isSelectable()

    /** The page the reader shows, which the overview is over. */
    private fun page(number: Int) = hasContentDescription("Page $number") and !isSelectable()

    /** The slider of the overview. */
    private val scroller = hasContentDescription("Scroll to page")

    /** The server's small pictures are blue, and nothing else on the screen is. */
    private fun showsPicture(page: Int): Boolean {
        val picture = compose.onNode(cell(page)).captureToImage().asAndroidBitmap()
        return picture[picture.width / 2, picture.height / 2] == Color.BLUE
    }

    private fun thumbnail(page: Int) = "/api/v1/books/volume2/pages/$page/thumbnail"

    private fun openOverview() {
        waitFor(page(42))
        compose.onNodeWithContentDescription("All pages").performClick()
        waitFor(cell(42))
        waitUntil { compose.onAllNodesWithText("42 of 180").fetchSemanticsNodes().isEmpty() }
    }

    private fun closeWithBack(scenario: ActivityScenario<MainActivity>) {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForReader(42)
    }

    /** The overview is gone, and the reader shows this page. */
    private fun waitForReader(page: Int) {
        waitFor("$page of 180")
        waitFor(page(page))
        compose.onNode(cell(page)).assertDoesNotExist()
    }

    /** The pages the app asked for a small picture of, in order. */
    private fun askedFor() = komga.images.filter { it.endsWith("/thumbnail") && "/pages/" in it }
        .map { it.removeSuffix("/thumbnail").substringAfterLast('/').toInt() }

    private fun left(page: Int) = compose.onNode(cell(page)).fetchSemanticsNode().boundsInRoot.left

    private val nothing = emptyList<Pair<String, Int?>>()

    @Test
    fun `opens at the page the user is at, and tapping another one goes there without saving it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            openOverview()
            compose.onNode(cell(42)).assertIsDisplayed().assertIsSelected()
            compose.onNode(cell(47)).assertIsDisplayed().assertIsNotSelected().performClick()
            waitForReader(47)
            waitABit()
            assertEquals(nothing, sentProgress("volume2"))
            compose.onNodeWithContentDescription("Page 47").performTouchInput { swipeRight() }
            waitFor("48 of 180")
            assertEquals("Reading on there counts", listOf("volume2" to 48), sentProgress("volume2"))
            tap("Back to page 42")
            waitForReader(42)
            assertEquals("volume2" to 42, sentProgress("volume2").last())
        }
    }

    @Test
    fun `going back, or tapping the same page, only closes it`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            closeWithBack(scenario)
            openOverview()
            compose.onNodeWithContentDescription("Back").performClick()
            waitForReader(42)
            openOverview()
            compose.onNode(cell(42)).performClick()
            waitForReader(42)
            compose.onNodeWithText("Back to page", substring = true).assertDoesNotExist()
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `the pages follow the direction the book is read`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            openOverview()
            assertTrue("A manga goes from right to left", left(43) > left(44))
            compose.onNodeWithContentDescription("Back").performClick()
            waitForReader(42)
            goBackTo("Volume 2")
            goBackTo("Manga")
            tap("Space / Patrol?")
            tap("Issue 1")
            waitFor("1 of 3")
            compose.onNodeWithContentDescription("All pages").performClick()
            waitFor(cell(3))
            assertTrue("A comic goes from left to right", left(1) < left(2) && left(2) < left(3))
            compose.onNode(scroller).assertDoesNotExist() // All pages are on the screen.
        }
    }

    private fun goBackTo(title: String) {
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor(title)
    }

    @Test
    fun `the slider scrolls through all pages, and only the ones it stops at are asked for`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            openOverview()
            compose.onNode(scroller).performTouchInput {
                down(Offset(width * 0.7f, centerY))
                repeat(8) { moveBy(Offset(-15f, 0f)) }
                up()
            }
            val top = sliderPage()
            assertTrue("$top", top > 80)
            compose.onNode(cell(top)).assertIsDisplayed()
            waitUntil { compose.mainClock.advanceTimeBy(100); top + 5 in askedFor() }
            assertEquals(emptyList<Int>(), askedFor().filter { it in 55 until top - 6 })
            scrollTo(180)
            waitFor(cell(180))
            assertEquals(180, sliderPage())
            compose.onNode(cell(180)).performClick()
            waitForReader(180)
            assertEquals("Looking at the last page doesn't count", nothing, sentProgress("volume2"))
        }
    }

    /** Moves the slider like a screen reader does. */
    private fun scrollTo(page: Int) =
        compose.onNode(scroller).performSemanticsAction(SemanticsActions.SetProgress) { it(page - 1f) }

    private fun sliderPage(): Int {
        compose.waitForIdle()
        return compose.onNode(scroller).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)!!
            .substringBefore(" of ").toInt()
    }

    @Test
    fun `a key and a screen reader move the slider by one page at a time in a short book, from both ends`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        komga.replaceFile("volume2", pages = 60)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor("1 of 60")
            compose.onNodeWithContentDescription("All pages").performClick()
            waitFor(cell(1))
            compose.onNode(scroller).requestFocus()
            for (page in 2..5) {
                compose.onNode(scroller).performKeyInput { pressKey(Key.DirectionLeft) }
                assertEquals(page, sliderPage())
            }
            compose.onNode(cell(5)).assertIsDisplayed()
            for (page in listOf(6, 60, 59, 58)) {
                scrollTo(page)
                assertEquals(page, sliderPage())
                compose.onNode(cell(page)).assertIsDisplayed()
            }
        }
    }

    @Test
    fun `asks Komga for four pictures at a time, and not again for those it has`() {
        for (page in 1..180) komga.slowImages[thumbnail(page)] = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            waitUntil { askedFor().size == 4 }
            compose.mainClock.advanceTimeBy(1_000)
            waitABit()
            assertEquals(4, askedFor().size)
            assertFalse(showsPicture(47))
            komga.slowImages.values.forEach { it.complete(Unit) }
            waitUntil { compose.mainClock.advanceTimeBy(100); showsPicture(47) }
            waitABit()
            closeWithBack(scenario)
            val asked = askedFor()
            openOverview()
            compose.mainClock.advanceTimeBy(1_000)
            waitABit()
            assertEquals(asked, askedFor())
        }
    }

    @Test
    fun `pictures that are saved don't wait for the ones Komga is slow to send`() {
        val slow = 43..46
        for (page in slow) komga.missingOnce += thumbnail(page)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            waitUntil { compose.mainClock.advanceTimeBy(100); showsPicture(42) && showsPicture(47) }
            assertFalse(slow.any { showsPicture(it) })
            closeWithBack(scenario)
            thumbnails.memoryCache!!.clear() // As after an app restart.
            for (page in slow) komga.slowImages[thumbnail(page)] = CompletableDeferred()
            openOverview()
            waitUntil { compose.mainClock.advanceTimeBy(100); showsPicture(42) && showsPicture(47) }
            assertFalse(slow.any { showsPicture(it) })
        }
    }

    @Test
    fun `a page without its picture has its number, and can be opened`() {
        komga.imageFailure = IOException("no route to host")
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor("42 of 180")
            compose.onNodeWithContentDescription("All pages").performClick()
            waitUntil { compose.mainClock.advanceTimeBy(100); 45 in askedFor() }
            waitABit()
            assertFalse(showsPicture(45))
            compose.onNode(cell(45)).assertTextEquals("45")
            komga.imageFailure = null
            compose.onNode(cell(45)).performClick()
            waitForReader(45)
        }
    }

    @Test
    fun `a picture that couldn't be loaded is tried again after a while, and when the user comes back to the app`() {
        komga.imageFailure = IOException("no route to host")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            compose.onNodeWithContentDescription("All pages").performClick()
            fun timesAsked() = askedFor().count { it == 45 }
            waitUntil { compose.mainClock.advanceTimeBy(100); timesAsked() == 1 }
            waitABit()
            compose.mainClock.advanceTimeBy(5_000)
            waitABit()
            assertEquals("Not right away", 1, timesAsked())
            compose.mainClock.advanceTimeBy(6_000)
            waitUntil { timesAsked() == 2 }
            waitABit()
            komga.imageFailure = null
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.mainClock.advanceTimeBy(200)
            waitUntil { showsPicture(45) }
            assertEquals(3, timesAsked())
        }
    }

    @Test
    fun `the second tap of a double tap on the button does nothing`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(page(42))
            val button = compose.onNodeWithContentDescription("All pages").fetchSemanticsNode().boundsInRoot.center
            compose.mainClock.autoAdvance = false
            repeat(2) {
                compose.onRoot().performTouchInput { click(button) }
                compose.mainClock.advanceTimeBy(150)
            }
            compose.mainClock.autoAdvance = true
            waitFor(cell(42))
            waitABit()
            compose.onNode(cell(42)).assertIsDisplayed()
            compose.onRoot().performTouchInput { click(button) } // Now it's the end of the slider.
            waitUntil { sliderPage() != 40 }
        }
    }

    @Test
    fun `going back twice quickly leaves the book`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            compose.mainClock.autoAdvance = false
            repeat(2) {
                scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                compose.waitForIdle()
                compose.mainClock.advanceTimeBy(100)
            }
            compose.mainClock.autoAdvance = true
            waitFor("Volume 1")
        }
    }

    @Test
    fun `keys don't get to the reader, also if its page had the focus before`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(page(42))
            compose.onNode(page(42)).requestFocus()
            openOverview()
            compose.onNode(cell(42)).assertIsFocused()
            compose.onRoot().performKeyInput { pressKey(Key.Enter) }
            waitForReader(42) // Its title would be hidden if the page had got the key.
        }
    }

    @Test
    fun `pressing a key twice doesn't leave the book, and closing the overview gives the focus back to its button`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(page(42))
            val button = compose.onNodeWithContentDescription("All pages")
            button.requestFocus()
            compose.mainClock.autoAdvance = false
            repeat(2) {
                compose.onRoot().performKeyInput { pressKey(Key.Enter) }
                compose.waitForIdle()
                compose.mainClock.advanceTimeBy(100)
            }
            compose.mainClock.autoAdvance = true
            waitFor(cell(42))
            compose.onNode(cell(42)).assertIsFocused()
            compose.onNode(cell(47)).requestFocus()
            compose.onRoot().performKeyInput { pressKey(Key.Enter) }
            waitForReader(47)
            button.assertIsFocused()
            compose.onRoot().performKeyInput { pressKey(Key.Enter) }
            waitFor(cell(47))
            compose.onNodeWithContentDescription("Back").requestFocus()
            compose.onRoot().performKeyInput { pressKey(Key.Enter) }
            waitForReader(47)
            button.assertIsFocused()
        }
    }

    @Test
    fun `a tap on the page just before opening it doesn't hide the bars behind it`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor(page(42))
            val button = compose.onNodeWithContentDescription("All pages").fetchSemanticsNode().boundsInRoot.center
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { click() }
            compose.mainClock.advanceTimeBy(150)
            compose.onRoot().performTouchInput { click(button) }
            compose.mainClock.autoAdvance = true
            waitFor(cell(42))
            waitABit()
            closeWithBack(scenario)
        }
    }

    @Test
    fun `can be restored in a low window for a book that has only one page by now`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor(page(42))
            compose.onNodeWithContentDescription("All pages").performClick()
            waitFor(cell(42))
            scenario.savedState()
        }
        komga.replaceFile("volume2", pages = 1)
        RuntimeEnvironment.setQualifiers("w640dp-h260dp-land")
        restoreApp(state) {
            waitFor(cell(1))
            compose.onNode(scroller).assertDoesNotExist()
            compose.onNode(cell(1)).performClick()
            waitFor("1 of 1")
        }
    }

    @Test
    fun `stays open when the phone is turned, the app is left, and Android closes it`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            waitFor(cell(42))
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor(cell(42))
            scenario.savedState()
        }
        restoreApp(state) {
            waitFor(cell(43))
            compose.onNode(cell(43)).performClick()
            waitForReader(43)
            waitFor("Back to page 42")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `closes when the user goes to the page of another device`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.progress["volume2"] = FakeKomga.Progress(60)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("Go to page 60?")
            tap("Go")
            waitForReader(60)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a screen reader and the keyboard don't get to the reader below it`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            compose.onNode(page(42)).assertDoesNotExist()
            compose.onNode(isSelected()).assertIsDisplayed()
            repeat(3) {
                compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                assertEquals(
                    "Something in the overview has the focus after $it",
                    1,
                    compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes().size,
                )
            }
            closeWithBack(scenario)
        }
    }

    @Test
    fun `can also be scrolled by hand`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            openOverview()
            compose.onRoot().performTouchInput { swipeUp() }
            waitUntil { sliderPage() > 45 }
            compose.onNode(cell(42)).assertDoesNotExist()
            scrollTo(100)
            assertEquals(100, sliderPage())
            compose.onRoot().performTouchInput { swipeUp() }
            waitUntil { sliderPage() > 105 }
        }
    }
}
