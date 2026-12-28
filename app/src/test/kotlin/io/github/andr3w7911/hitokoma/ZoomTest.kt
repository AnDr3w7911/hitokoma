package io.github.andr3w7911.hitokoma

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.min

/** Zooms into pages and moves them around, in the real app. The screen is 360 pixels wide. */
class ZoomTest : WholeAppTest() {
    private val page1 = "/api/v1/books/one/pages/1"

    /** Lines of one pixel, on a page twice as wide as the screen. They blend into gray unless it's shown in full size. */
    @Before
    fun drawFineLines() {
        val page = Bitmap.createBitmap(720, 1080, Bitmap.Config.ARGB_8888)
        page.setPixels(IntArray(720 * 1080) { if (it % 2 == 0) Color.BLACK else Color.WHITE }, 0, 720, 0, 0, 720, 1080)
        komga.pageImage = ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun page(number: Int) = compose.onNodeWithContentDescription("Page $number")

    private fun touch(number: Int, gesture: TouchInjectionScope.() -> Unit) {
        waitFor(hasContentDescription("Page $number"))
        page(number).performTouchInput(gesture)
        compose.waitForIdle()
    }

    private fun TouchInjectionScope.pinchOut(around: Offset = center) =
        pinch(around - Offset(20f, 0f), around - Offset(80f, 0f), around + Offset(20f, 0f), around + Offset(80f, 0f))

    private fun TouchInjectionScope.pinchIn() =
        pinch(center - Offset(150f, 0f), center - Offset(10f, 0f), center + Offset(150f, 0f), center + Offset(10f, 0f))

    /** Which part of page 1 is in the middle of the screen, from 0 to 1. */
    private fun middleOfScreen(): Offset {
        val screen = compose.onRoot().fetchSemanticsNode().size.center.toOffset()
        val box = boundsOf(1)
        val scale = min(box.width / 720, box.height / 1080) // The page has this much of the box, in the middle.
        return Offset(0.5f + (screen.x - box.center.x) / (720 * scale), 0.5f + (screen.y - box.center.y) / (1080 * scale))
    }

    private fun assertSamePart(expected: Offset, actual: Offset) =
        assertEquals("$expected became $actual", 0f, (expected - actual).getDistance(), 0.01f)

    private fun showsFineLines(number: Int): Boolean {
        val pixels = page(number).captureToImage().toPixelMap()
        val middle = (100..260).map { pixels[it, pixels.height / 2].luminance() }
        return middle.max() - middle.min() > 0.5f
    }

    @Test
    fun `tapping twice zooms in to where the user tapped, and tapping twice again zooms out`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { doubleClick(Offset(90f, centerY)) }
            assertEquals(900f, boundsOf(1).width, 1f)
            assertEquals("Stays under the finger", -135f, boundsOf(1).left, 1f)
            touch(1) { doubleClick() }
            assertEquals(Rect(0f, 0f, 360f, 740f), boundsOf(1))
            compose.onNodeWithText("Issue 1").assertExists("The title bar was hidden")
        }
    }

    @Test
    fun `tapping twice also zooms into a page that's smaller than the screen`() {
        komga.pageImage = null
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            val before = boundsOf(1).width
            touch(1) { doubleClick() }
            assertEquals(2.5f, boundsOf(1).width / before, 0.01f)
        }
    }

    @Test
    fun `pinching zooms in and out, and neither hides the title nor turns the page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { pinchOut() }
            assertTrue("${boundsOf(1)}", boundsOf(1).width > 720f)
            touch(1) { pinchIn() }
            assertEquals(360f, boundsOf(1).width, 1f)
            compose.onNodeWithText("Issue 1").assertExists("The title bar was hidden")
            compose.onNodeWithText("1 of 3").assertExists()
            assertEquals(emptyList<Any>(), sentProgress("one"))
        }
    }

    @Test
    fun `a page gets five times as large as the screen, and no larger`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            repeat(4) { touch(1) { pinchOut() } }
            assertEquals(1800f, boundsOf(1).width, 1f)
        }
    }

    @Test
    fun `one tap hides and shows the title and progress, also when zoomed in`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { doubleClick() }
            page(1).performClick()
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            page(1).performClick()
            waitFor(hasTitle)
            assertEquals(900f, boundsOf(1).width, 1f)
        }
    }

    private val hasTitle = hasContentDescription("Back")

    @Test
    fun `screen readers can hide and show the title and progress`() {
        fun saysOnTap(label: String) = SemanticsMatcher("says '$label'") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            page(1).assert(saysOnTap("Hide the title and progress")).performSemanticsAction(SemanticsActions.OnClick)
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            page(1).assert(saysOnTap("Show the title and progress")).performSemanticsAction(SemanticsActions.OnClick)
            waitFor(hasTitle)
        }
    }

    @Test
    fun `dragging moves a page that's zoomed in, and turns it once its edge is reached`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { doubleClick() }
            touch(1) { swipeLeft() }
            assertEquals(360f, boundsOf(1).right, 1f)
            compose.onNodeWithText("1 of 3").assertExists()
            assertEquals(emptyList<Any>(), sentProgress("one"))
            touch(1) { swipeLeft() }
            waitFor("2 of 3")
            assertEquals(listOf("one" to 2), sentProgress("one"))
        }
    }

    @Test
    fun `dragging a page of manga that's zoomed in does the same the other way`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            touch(1) { doubleClick() }
            touch(1) { swipeRight() }
            assertEquals(0f, boundsOf(1).left, 1f)
            compose.onNodeWithText("1 of 3").assertExists()
            assertEquals(emptyList<Any>(), sentProgress("volume"))
            touch(1) { swipeRight() }
            waitFor("2 of 3")
            assertEquals(listOf("volume" to 2), sentProgress("volume"))
        }
    }

    @Test
    fun `a tap that's quickly followed by a swipe is still a tap`() {
        fun TouchInjectionScope.tapAndDrag(by: Offset, from: Offset = center) {
            click()
            advanceEventTime(120)
            down(from)
            repeat(5) { moveBy(by / 5f) }
            up()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { tapAndDrag(Offset(30f, 0f)) } // There's no page on that side, so it goes back.
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            assertEquals(360f, boundsOf(1).width, 1f)
            touch(1) { doubleClick() }
            val before = boundsOf(1)
            touch(1) { tapAndDrag(Offset(100f, 0f)) }
            waitFor(hasTitle)
            assertEquals(900f, boundsOf(1).width, 1f)
            assertTrue("${boundsOf(1)}", boundsOf(1).left > before.left + 50f)
            touch(1) { doubleClick() }
            touch(1) { tapAndDrag(Offset(-250f, 0f), from = centerRight - Offset(10f, 0f)) }
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            page(2).assertIsDisplayed()
            assertEquals(listOf("one" to 2), sentProgress("one"))
        }
    }

    @Test
    fun `quick swipes up aren't taps, also where the page can't move any further`() {
        fun TouchInjectionScope.swipeUpQuickly() = repeat(3) {
            swipeUp(durationMillis = 100)
            advanceEventTime(150)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { swipeUpQuickly() }
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals(360f, boundsOf(1).width, 1f)
            compose.onNode(hasTitle).assertExists()
            touch(1) { doubleClick() }
            touch(1) { swipeUpQuickly() }
            compose.mainClock.advanceTimeBy(1_000)
            assertEquals(900f, boundsOf(1).width, 1f)
            compose.onNode(hasTitle).assertExists()
        }
    }

    @Test
    fun `a finger that leaves the screen for a moment only taps once`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) {
                click()
                advanceEventTime(10)
                click()
            }
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            assertEquals(360f, boundsOf(1).width, 1f)
        }
    }

    @Test
    fun `a pinch right after a tap still zooms in`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) {
                click()
                advanceEventTime(120)
                pinchOut()
            }
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            assertTrue("${boundsOf(1)}", boundsOf(1).width > 720f)
        }
    }

    @Test
    fun `a page can be turned right after it was zoomed out`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { doubleClick() }
            compose.mainClock.autoAdvance = false
            page(1).performTouchInput { doubleClick() }
            compose.mainClock.advanceTimeBy(300)
            page(1).performTouchInput { swipeLeft() }
            compose.mainClock.autoAdvance = true
            waitFor("2 of 3")
        }
    }

    @Test
    fun `a page that was pinched too small gets its size back, also when tapped right away`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            compose.mainClock.autoAdvance = false
            page(1).performTouchInput { pinchIn() }
            compose.mainClock.advanceTimeByFrame()
            assertTrue("${boundsOf(1)}", boundsOf(1).width < 359f)
            page(1).performTouchInput { click() }
            compose.mainClock.autoAdvance = true
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            assertEquals(360f, boundsOf(1).width, 1f)
        }
    }

    @Test
    fun `the arrow keys of a keyboard turn pages`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            page(1).requestFocus()
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            waitFor("2 of 3")
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            waitFor("3 of 3")
        }
    }

    @Test
    fun `every page starts out whole, also one that was zoomed in before`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            touch(1) { doubleClick() }
            repeat(2) { touch(1) { swipeLeft() } }
            waitFor("2 of 3")
            assertEquals(Rect(0f, 0f, 360f, 740f), boundsOf(2))
            touch(2) { swipeRight() }
            waitFor("1 of 3")
            assertEquals(Rect(0f, 0f, 360f, 740f), boundsOf(1))
        }
    }

    @Test
    fun `a page is whole again after a look at another part of the book, but not after only opening the overview`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            touch(42) { doubleClick() }
            assertEquals(900f, boundsOf(42).width, 1f)
            compose.onNodeWithContentDescription("All pages").performClick()
            waitFor("All pages")
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("42 of 180")
            assertEquals(900f, boundsOf(42).width, 1f)
            slideTo(100)
            waitFor(hasContentDescription("Page 100"))
            tap("Back to page 42")
            waitFor(hasContentDescription("Page 42"))
            waitUntil { boundsOf(42).width == 360f }
        }
    }

    @Test
    fun `a page stays zoomed in when the phone is turned`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            touch(1) { doubleClick() }
            scenario.recreate()
            waitFor(hasContentDescription("Page 1"))
            assertEquals(900f, boundsOf(1).width, 1f)
            waitUntil { showsFineLines(1) }
        }
    }

    @Test
    fun `the same part of a page stays in the middle when the phone is turned, also if the page can't load at first`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            repeat(4) { touch(1) { pinchOut(around = Offset(100f, 250f)) } }
            val before = middleOfScreen()
            RuntimeEnvironment.setQualifiers("w740dp-h360dp-land")
            scenario.recreate()
            waitFor(hasContentDescription("Page 1"))
            assertEquals(3700f, boundsOf(1).width, 1f)
            assertSamePart(before, middleOfScreen())

            images.memoryCache!!.clear()
            images.diskCache!!.clear()
            komga.imageFailure = IOException()
            RuntimeEnvironment.setQualifiers("w360dp-h740dp-port")
            scenario.recreate()
            waitFor("Couldn’t load page 1")
            scenario.recreate()
            waitFor("Couldn’t load page 1")
            komga.imageFailure = null
            compose.onAllNodesWithText("Try again").onFirst().performClick() // Page 2 has one too.
            waitFor(hasContentDescription("Page 1"))
            waitUntil { boundsOf(1).width > 360f }
            assertEquals(1800f, boundsOf(1).width, 1f)
            assertSamePart(before, middleOfScreen())
        }
    }

    @Test
    fun `turning the phone and turning it back shows the same part of a page, also if all of its width fit in between`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            touch(1) { doubleClick(Offset(5f, 250f)) }
            val before = middleOfScreen()
            scenario.turnTo("w740dp-h360dp-land")
            scenario.turnTo("w360dp-h740dp-port")
            assertEquals(900f, boundsOf(1).width, 1f)
            assertSamePart(before, middleOfScreen())

            // Zooming out and in again somewhere else starts over.
            scenario.turnTo("w740dp-h360dp-land")
            repeat(2) { touch(1) { doubleClick() } }
            scenario.turnTo("w360dp-h740dp-port")
            assertSamePart(Offset(0.5f, 0.5f), middleOfScreen())
        }
    }

    private fun ActivityScenario<MainActivity>.turnTo(screen: String) {
        RuntimeEnvironment.setQualifiers(screen)
        recreate()
        waitFor(hasContentDescription("Page 1"))
    }

    @Test
    fun `a page that can't load is also whole again after the user went to another one`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            touch(1) { doubleClick() }
            images.memoryCache!!.clear()
            images.diskCache!!.clear()
            komga.imageFailure = IOException()
            scenario.recreate()
            waitFor("Couldn’t load page 1")
            compose.onRoot().performTouchInput { swipeLeft() }
            waitFor("2 of 3")
            compose.onRoot().performTouchInput { swipeRight() }
            waitFor("1 of 3")
            komga.imageFailure = null
            compose.onAllNodesWithText("Try again").onFirst().performClick()
            waitFor(hasContentDescription("Page 1"))
            waitABit()
            assertEquals(360f, boundsOf(1).width, 1f)
        }
    }

    @Test
    fun `a page is also whole again if it was pinched right after the phone was turned`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            touch(1) { doubleClick() }
            compose.mainClock.autoAdvance = false
            scenario.recreate()
            var waited = 0
            while (compose.onAllNodes(hasContentDescription("Page 1")).fetchSemanticsNodes().isEmpty()) {
                assertTrue("The page didn't appear", waited++ < 500)
                Thread.sleep(10)
                compose.mainClock.advanceTimeByFrame()
            }
            page(1).performTouchInput { pinchOut() }
            compose.mainClock.autoAdvance = true
            while (compose.onAllNodesWithText("1 of 3").fetchSemanticsNodes().isNotEmpty()) touch(1) { swipeLeft() }
            touch(2) { swipeRight() }
            waitFor("1 of 3")
            assertEquals(360f, boundsOf(1).width, 1f)
        }
    }

    @Test
    fun `a page is sharp when zoomed in, without being downloaded again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            assertEquals(false, showsFineLines(1))
            touch(1) { doubleClick() }
            waitUntil { showsFineLines(1) }
            repeat(2) { touch(1) { doubleClick() } }
            waitUntil { showsFineLines(1) }
            assertEquals(1, komga.images.count { it == page1 })
        }
    }

    @Test
    fun `asks for a page again when zooming in if it isn't saved any more, and keeps showing it if that fails`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            images.diskCache!!.clear()
            komga.imageFailure = IOException()
            touch(1) { doubleClick() }
            waitUntil { komga.images.count { it == page1 } == 2 }
            waitABit()
            assertEquals(900f, boundsOf(1).width, 1f)
            compose.onNodeWithText("Couldn’t load page 1").assertDoesNotExist()
            komga.imageFailure = null
            repeat(2) { touch(1) { doubleClick() } }
            waitUntil { showsFineLines(1) }
            assertEquals(3, komga.images.count { it == page1 })
        }
    }

    @Test
    fun `a page that failed to load can be tried again, and zoomed into after that`() {
        komga.damagedOnce += page1
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            tap("Try again")
            touch(1) { doubleClick() }
            assertEquals(900f, boundsOf(1).width, 1f)
            waitUntil { showsFineLines(1) }
            assertEquals(2, komga.images.count { it == page1 })
        }
    }
}
