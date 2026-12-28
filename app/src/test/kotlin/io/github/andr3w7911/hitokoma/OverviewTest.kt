package io.github.andr3w7911.hitokoma

import android.content.pm.ActivityInfo
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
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
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Goes to other parts of a manga in the overview of all its 180 pages. The user left it at page 42. */
class OverviewTest : WholeAppTest() {
    /** A page in the overview. In the reader, a page can't be selected. */
    private fun cell(page: Int) = hasContentDescription("Page $page") and isSelectable()

    /** The page the reader shows, which the overview is over. */
    private fun page(number: Int) = hasContentDescription("Page $number") and !isSelectable()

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
            compose.onNode(slider).assertDoesNotExist() // All pages are on the screen.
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
            compose.onNode(slider).performTouchInput {
                down(Offset(width * 0.7f, centerY))
                repeat(8) { moveBy(Offset(-15f, 0f)) }
                up()
            }
            val top = sliderPage()
            assertTrue("$top", top > 80)
            compose.onNode(cell(top)).assertIsDisplayed()
            waitUntil { compose.mainClock.advanceTimeBy(100); top + 5 in askedFor() }
            assertEquals(emptyList<Int>(), askedFor().filter { it in 55 until top - 6 })
            compose.onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) { it(179f) }
            waitFor(cell(180))
            assertEquals(180, sliderPage())
            compose.onNode(cell(180)).performClick()
            waitForReader(180)
            assertEquals("Looking at the last page doesn't count", nothing, sentProgress("volume2"))
        }
    }

    private fun sliderPage(): Int {
        compose.waitForIdle()
        return compose.onNode(slider).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)!!
            .substringBefore(" of 180").toInt()
    }

    @Test
    fun `asks Komga for four pictures at a time, and not again for those it has`() {
        for (page in 1..180) komga.slowImages["/api/v1/books/volume2/pages/$page/thumbnail"] = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            openOverview()
            waitUntil { askedFor().size == 4 }
            compose.mainClock.advanceTimeBy(1_000)
            waitABit()
            assertEquals(4, askedFor().size)
            komga.slowImages.values.forEach { it.complete(Unit) }
            waitUntil { compose.mainClock.advanceTimeBy(100); 50 in askedFor() }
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
    fun `a page without its picture has its number, and can be opened`() {
        komga.imageFailure = IOException("no route to host")
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor("42 of 180")
            compose.onNodeWithContentDescription("All pages").performClick()
            waitUntil { compose.mainClock.advanceTimeBy(100); 45 in askedFor() }
            waitABit()
            komga.imageFailure = null
            compose.onNode(cell(45)).performClick()
            waitForReader(45)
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
        }
    }
}
