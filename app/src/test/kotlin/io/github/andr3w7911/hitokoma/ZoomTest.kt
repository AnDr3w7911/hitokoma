package io.github.andr3w7911.hitokoma

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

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

    /** Where a page is, including what doesn't fit on the screen. */
    private fun boundsOf(number: Int): Rect {
        val picture = compose.onNodeWithContentDescription("Page $number", useUnmergedTree = true)
            .fetchSemanticsNode().layoutInfo.coordinates
        return picture.findRootCoordinates().localBoundingBoxOf(picture, clipBounds = false)
    }

    private fun touch(number: Int, gesture: TouchInjectionScope.() -> Unit) {
        waitFor(hasContentDescription("Page $number"))
        page(number).performTouchInput(gesture)
        compose.waitForIdle()
    }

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
            touch(1) { pinch(center - Offset(20f, 0f), center - Offset(80f, 0f), center + Offset(20f, 0f), center + Offset(80f, 0f)) }
            assertTrue("${boundsOf(1)}", boundsOf(1).width > 720f)
            touch(1) { pinch(center - Offset(150f, 0f), center - Offset(10f, 0f), center + Offset(150f, 0f), center + Offset(10f, 0f)) }
            assertEquals(360f, boundsOf(1).width, 1f)
            compose.onNodeWithText("Issue 1").assertExists("The title bar was hidden")
            compose.onNodeWithText("1 of 3").assertExists()
            assertEquals(emptyList<Any>(), sentProgress("one"))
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
