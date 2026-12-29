package io.github.andr3w7911.hitokoma

import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.withKeyDown
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reads with a keyboard or a screen reader. The user left the manga at page 42, and its page 43 is on the left. */
@OptIn(ExperimentalTestApi::class)
class TurnPagesTest : WholeAppTest() {
    private fun openManga2() = openManga("Volume 2")

    private fun press(key: Key) = compose.onRoot().performKeyInput { pressKey(key) }

    /** Faster than the screen is drawn, as when the app is busy for a moment. */
    private fun pressAtOnce(keys: List<Key>) {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnUiThread {
            for (key in keys) for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                view.dispatchKeyEvent(KeyEvent(action, key.nativeKeyCode))
            }
        }
    }

    /** Opens the book with a keyboard, which has the focus on the page at first. */
    private fun read(page: Int, open: () -> Unit, block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            open()
            waitFor(hasContentDescription("Page $page"))
            compose.onNodeWithContentDescription("Page $page").requestFocus()
            block()
        }
    }

    private fun assertOnPage(number: Int) {
        waitFor(hasText("$number of ", substring = true))
        waitFor(hasContentDescription("Page $number"))
        compose.waitForIdle()
        assertEquals("The page is in the middle of the screen", 180f, boundsOf(number).center.x, 1f)
    }

    private fun tabThroughTheScreen(page: Int) {
        for (next in listOf("Back", "Guided view", "More options", "Go to page", "All pages", "Page $page")) {
            press(Key.Tab)
            compose.onNodeWithContentDescription(next).assertIsFocused()
            assertOnPage(page)
        }
        for (previous in listOf("All pages", "Go to page", "More options", "Guided view", "Back", "Page $page")) {
            compose.onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
            compose.onNodeWithContentDescription(previous).assertIsFocused()
            assertOnPage(page)
        }
    }

    @Test
    fun `Tab goes from the page to the title and the slider, not to the page beside it`() = read(42, ::openManga2) {
        tabThroughTheScreen(page = 42)
    }

    @Test
    fun `Tab does the same in a book that's read from left to right`() = read(1, ::openIssue1) {
        press(Key.DirectionRight)
        assertOnPage(2)
        tabThroughTheScreen(page = 2)
    }

    @Test
    fun `Tab stays on the page while the title and the slider are hidden`() = read(42, ::openManga2) {
        press(Key.Enter)
        compose.onNodeWithContentDescription("Back").assertDoesNotExist()
        press(Key.Tab)
        compose.onNodeWithContentDescription("Page 42").assertIsFocused()
        press(Key.Enter)
        assertOnPage(42)
    }

    @Test
    fun `the arrow keys turn the pages of manga the other way`() = read(42, ::openManga2) {
        for (page in 43..45) {
            press(Key.DirectionLeft)
            assertOnPage(page)
            compose.onNodeWithContentDescription("Page $page").assertIsFocused()
        }
        for (page in 44 downTo 41) {
            press(Key.DirectionRight)
            assertOnPage(page)
            compose.onNodeWithContentDescription("Page $page").assertIsFocused()
        }
    }

    @Test
    fun `Page Down goes on and Page Up goes back in manga`() = read(42, ::openManga2) {
        for (page in 43..45) {
            press(Key.PageDown)
            assertOnPage(page)
            compose.onNodeWithContentDescription("Page $page").assertIsFocused()
        }
        for (page in 44 downTo 41) {
            press(Key.PageUp)
            assertOnPage(page)
            compose.onNodeWithContentDescription("Page $page").assertIsFocused()
        }
    }

    @Test
    fun `the arrow keys start from the page that Page Down went to`() = read(42, ::openManga2) {
        compose.mainClock.autoAdvance = false
        repeat(4) { press(Key.PageDown) }
        compose.mainClock.autoAdvance = true
        assertOnPage(46)
        press(Key.DirectionLeft)
        assertOnPage(47)
        press(Key.PageUp)
        assertOnPage(46)
        press(Key.DirectionRight)
        assertOnPage(45)
    }

    @Test
    fun `Page Down and Page Up start from the page that's moving into place`() = read(42, ::openManga2) {
        for ((keys, page) in listOf(
            listOf(Key.PageDown) to 44,
            listOf(Key.PageUp) to 44,
            listOf(Key.PageDown, Key.PageDown, Key.PageDown) to 48,
        )) {
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { swipeRight(centerX - 50, centerX + 50, durationMillis = 50) }
            compose.mainClock.advanceTimeBy(16)
            pressAtOnce(keys)
            compose.mainClock.autoAdvance = true
            assertOnPage(page)
        }
    }

    @Test
    fun `pressing Page Up again on the first page doesn't lead back there later`() {
        komga.progress["volume2"] = FakeKomga.Progress(1)
        read(1, ::openManga2) {
            compose.mainClock.autoAdvance = false
            repeat(3) {
                pressAtOnce(listOf(Key.PageUp))
                compose.mainClock.advanceTimeByFrame()
            }
            compose.mainClock.autoAdvance = true
            for (page in listOf(2, 3, 4)) {
                press(Key.DirectionLeft)
                assertOnPage(page)
            }
            for (page in listOf(3, 2)) {
                press(Key.DirectionRight)
                assertOnPage(page)
            }
        }
    }

    @Test
    fun `Page Down with Ctrl isn't for turning pages`() = read(42, ::openManga2) {
        compose.onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.PageDown) } }
        assertOnPage(42)
    }

    @Test
    fun `Page Down goes on and Page Up goes back in a book that's read from left to right`() = read(1, ::openIssue1) {
        press(Key.PageUp)
        assertOnPage(1)
        press(Key.PageDown)
        assertOnPage(2)
        compose.onNodeWithContentDescription("Page 2").assertIsFocused()
        press(Key.PageUp)
        assertOnPage(1)
    }

    @Test
    fun `Tab only gets to the button of a page that failed to load while that's on screen`() {
        komga.broken += "/api/v1/books/volume2/pages/43"
        read(42, ::openManga2) {
            waitFor("Couldn’t load page 43")
            press(Key.Tab)
            compose.onNodeWithContentDescription("Back").assertIsFocused()
            compose.onNodeWithContentDescription("Page 42").requestFocus()
            press(Key.DirectionLeft)
            waitFor("43 of 180")
            press(Key.Tab)
            compose.onNodeWithText("Try again").assertIsFocused()
            press(Key.Tab)
            compose.onNodeWithContentDescription("Back").assertIsFocused()
            waitFor("43 of 180")
        }
    }

    /** The full stop at its end would come first in a text that's written from right to left. */
    private fun drawReasonOfPage1(): IntArray {
        val reason = "Your Komga user isn’t allowed to do this."
        waitFor("Couldn’t load page 1")
        compose.waitForIdle()
        val reasons = compose.onAllNodes(hasText(reason), useUnmergedTree = true)
        val onScreen = reasons.fetchSemanticsNodes().indexOfFirst { it.positionInRoot.x in 0f..359f }
        val image = reasons[onScreen].captureToImage()
        return IntArray(image.width * image.height).also { image.readPixels(it) }
    }

    @Test
    fun `why a page of manga failed to load is written like in other books`() {
        komga.mayReadPages = false
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            val inOtherBook = drawReasonOfPage1()
            repeat(2) { compose.onNodeWithContentDescription("Back").performClick() }
            tap("Manga")
            tap("Volume 1")
            assertArrayEquals(inOtherBook, drawReasonOfPage1())
        }
    }

    /** Does what a screen reader does. */
    private fun SemanticsNode.perform(action: Int) {
        val view = (root as ViewRootForTest).view
        compose.runOnUiThread { assertTrue(view.accessibilityNodeProvider.performAction(id, action, null)) }
    }

    private fun findPager() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.PageLeft)).fetchSemanticsNode()

    private fun scroll(action: Int) = findPager().perform(action)

    /** What a screen reader can do with the pager. */
    private fun offeredActions(): List<Int> {
        val pager = findPager()
        val view = (pager.root as ViewRootForTest).view
        return compose.runOnUiThread { view.accessibilityNodeProvider.createAccessibilityNodeInfo(pager.id)!!.actionList.map { it.id } }
    }

    @Test
    fun `a page of manga moves into place when a screen reader asks for it while it's turned`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga2()
            assertOnPage(42)
            for ((action, page) in listOf(
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD to 43,
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD to 42,
            )) {
                compose.mainClock.autoAdvance = false
                scroll(action)
                compose.mainClock.advanceTimeBy(96)
                compose.onNodeWithContentDescription("Page $page").fetchSemanticsNode()
                    .perform(AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
                compose.mainClock.autoAdvance = true
                assertOnPage(page)
            }
        }
    }

    @Test
    fun `a screen reader goes forward and back in the order the book is read`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga2()
            assertOnPage(42)
            scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            assertOnPage(43)
            scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            assertOnPage(42)
            scroll(AccessibilityAction.ACTION_SCROLL_LEFT.id)
            assertOnPage(43)
            scroll(AccessibilityAction.ACTION_SCROLL_RIGHT.id)
            assertOnPage(42)
        }
    }

    @Test
    fun `a screen reader gets to the end of manga and back, with actions that go the right way`() {
        komga.progress["volume2"] = FakeKomga.Progress(179)
        read(179, ::openManga2) {
            scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            assertOnPage(180)
            scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            waitUntil {
                compose.onAllNodes(hasText("You’ve finished Volume 2")).fetchSemanticsNodes().any { it.boundsInRoot.width > 359f }
            }
            val pageActions = listOf(AccessibilityAction.ACTION_PAGE_LEFT.id, AccessibilityAction.ACTION_PAGE_RIGHT.id)
            assertEquals(emptyList<Int>(), offeredActions().filter { it in pageActions })
            scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
            assertOnPage(180)
        }
    }

    @Test
    fun `a screen reader is only offered actions that go the right way`() {
        val pageActions = listOf(AccessibilityAction.ACTION_PAGE_LEFT.id, AccessibilityAction.ACTION_PAGE_RIGHT.id)
        val scrollActions = listOf(AccessibilityAction.ACTION_SCROLL_LEFT.id, AccessibilityAction.ACTION_SCROLL_RIGHT.id)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            assertOnPage(1)
            scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            assertOnPage(2) // The first page has no action for going back.
            assertTrue(offeredActions().containsAll(pageActions + scrollActions))
            repeat(2) { compose.onNodeWithContentDescription("Back").performClick() }
            tap("Manga")
            tap("Volume 2")
            assertOnPage(42)
            assertEquals(scrollActions, offeredActions().filter { it in pageActions + scrollActions }.sorted())
        }
    }
}
