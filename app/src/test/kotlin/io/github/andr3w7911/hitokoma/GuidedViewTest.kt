package io.github.andr3w7911.hitokoma

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.andr3w7911.hitokoma.data.local.ReadingSettings
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.PageBox
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.GlobalContext
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Reads books panel by panel, in the real app. Every page has two panels at the top, and a wide one below. */
class GuidedViewTest : WholeAppTest() {
    private val topLeft = PageBox(0.05f, 0.05f, 0.48f, 0.45f, score = 1f)
    private val topRight = PageBox(0.52f, 0.05f, 0.95f, 0.45f, score = 1f)
    private val bottom = PageBox(0.05f, 0.5f, 0.95f, 0.95f, score = 1f)
    private val wholePage = PageBox(0f, 0f, 1f, 1f, score = 1f)

    @Volatile
    private var found: Detection = Detection.Found(listOf(bottom, topRight, topLeft), emptyList())

    /** The detector finishes a page only once this completes. */
    @Volatile
    private var ready = CompletableDeferred(Unit)

    @Before
    fun drawPagesAndFindPanels() {
        // Lines of one pixel blend into gray unless the page is shown in full size.
        drawPages(720, 1080) { x, _ -> if (x % 2 == 0) Color.BLACK else Color.WHITE }
        replaceDetector {
            ready.await()
            found
        }
    }

    private fun drawPages(width: Int, height: Int, color: (x: Int, y: Int) -> Int) {
        val page = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        page.setPixels(IntArray(width * height) { color(it % width, it / width) }, 0, width, 0, 0, width, height)
        val png = ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.PNG, 100, it) }
        komga.pageImage = png.toByteArray()
    }

    private fun page(number: Int) = compose.onNodeWithContentDescription("Page $number")

    /** Where a panel is on the screen. */
    private fun areaOf(number: Int, panel: PageBox): Rect {
        val box = boundsOf(number)
        val scale = min(box.width / 720, box.height / 1080) // The page has this much of the box, in the middle.
        val left = box.center.x - 360 * scale
        val top = box.center.y - 540 * scale
        return Rect(
            left + panel.left * 720 * scale,
            top + panel.top * 1080 * scale,
            left + panel.right * 720 * scale,
            top + panel.bottom * 1080 * scale,
        )
    }

    /** True if [panel] is in the middle of the screen, and as large as fits. */
    private fun shows(number: Int, panel: PageBox): Boolean {
        val screen = compose.onRoot().fetchSemanticsNode().size
        val shown = areaOf(number, panel)
        val filled = max(shown.width / screen.width, shown.height / screen.height)
        return filled in 0.95f..1.001f && (shown.center - screen.toSize().center).getDistance() < 1f
    }

    private fun waitForPanel(number: Int, panel: PageBox) {
        waitFor(hasContentDescription("Page $number"))
        waitUntil { shows(number, panel) }
    }

    private fun waitForPanelsOnTwoPages() {
        waitForPanel(1, topLeft)
        repeat(3) { tapRight() }
        waitForPanel(2, topLeft)
        repeat(3) { tapLeft() }
        waitForPanel(1, topLeft)
    }

    private val hasTitle = hasContentDescription("Back")

    private fun assertTitle(isShown: Boolean) =
        assertEquals(if (isShown) 1 else 0, compose.onAllNodes(hasTitle).fetchSemanticsNodes().size)

    private fun touch(gesture: TouchInjectionScope.() -> Unit) {
        compose.onRoot().performTouchInput(gesture)
        compose.waitForIdle()
    }

    private fun tapLeft() = touch { click(Offset(20f, centerY)) }
    private fun tapCenter() = touch { click(center) }
    private fun tapRight() = touch { click(Offset(right - 20f, centerY)) }

    private fun TouchInjectionScope.pinchFromTheSide() =
        pinch(Offset(90f, centerY), Offset(20f, centerY), Offset(180f, centerY), Offset(340f, centerY))

    /** Taps the right side while something is still moving. A real finger also moves a little, unlike in [click]. */
    private fun tapRightAfter(millis: Long) {
        compose.mainClock.advanceTimeBy(millis)
        compose.onRoot().performTouchInput { down(Offset(right - 20f, centerY)) }
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().performTouchInput { moveBy(Offset(2f, 2f)) }
        compose.mainClock.advanceTimeByFrame()
        compose.onRoot().performTouchInput { up() }
    }

    /** The end of the book comes after its last page. */
    private fun waitForEnd() = waitUntil {
        compose.onAllNodes(hasText("You’ve finished Issue 1")).fetchSemanticsNodes().any { abs(it.boundsInRoot.center.x - 180f) < 1f }
    }

    private fun turnOn() {
        waitFor(hasContentDescription("Guided view"))
        compose.onNodeWithContentDescription("Guided view").performClick()
        compose.waitForIdle()
    }

    @Test
    fun `reads a book from panel to panel, from the first page to the last and back`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            assertTrue("The page isn't whole before it's turned on", shows(1, wholePage))
            turnOn()
            val panels = (1..3).flatMap { page -> listOf(topLeft, topRight, bottom).map { page to it } }
            for ((page, panel) in panels) {
                waitForPanel(page, panel)
                assertTitle(isShown = false)
                tapRight()
            }
            waitForEnd()
            assertEquals("one" to 3, sentProgress("one").last())
            tapLeft()
            for ((page, panel) in panels.reversed()) {
                waitForPanel(page, panel)
                tapLeft()
            }
            waitForPanel(1, topLeft)
        }
    }

    @Test
    fun `reads manga from right to left`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            turnOn()
            for ((page, panel) in listOf(1 to topRight, 1 to topLeft, 1 to bottom, 2 to topRight)) {
                waitForPanel(page, panel)
                tapLeft()
            }
            waitForPanel(2, topLeft)
            repeat(2) { tapRight() }
            waitForPanel(1, bottom)
        }
    }

    @Test
    fun `a tap in the center shows the whole page with the title, and any other goes back to the same panel`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapRight()
            for (goBack in listOf(::tapCenter, ::tapLeft, ::tapRight)) {
                waitForPanel(1, topRight)
                assertTitle(isShown = false)
                tapCenter()
                waitForPanel(1, wholePage)
                assertTitle(isShown = true)
                goBack()
            }
            waitForPanel(1, topRight)
        }
    }

    @Test
    fun `a swipe goes from panel to panel, and from the last one to the next page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            val panels = listOf(1 to topLeft, 1 to topRight, 1 to bottom, 2 to topLeft)
            for ((page, panel) in panels) {
                waitForPanel(page, panel)
                touch { swipeLeft() }
            }
            waitForPanel(2, topRight)
            for ((page, panel) in panels.reversed()) {
                touch { swipeRight() }
                waitForPanel(page, panel)
            }
            assertTitle(isShown = false)
        }
    }

    @Test
    fun `in manga, a swipe to the right goes to the next panel`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            turnOn()
            for ((page, panel) in listOf(1 to topRight, 1 to topLeft, 1 to bottom, 2 to topRight)) {
                waitForPanel(page, panel)
                touch { swipeRight() }
            }
            waitForPanel(2, topLeft)
            repeat(2) { touch { swipeLeft() } }
            waitForPanel(1, bottom)
        }
    }

    @Test
    fun `every quick swipe counts, also while the page is turning`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanelsOnTwoPages()
            compose.mainClock.autoAdvance = false
            repeat(5) {
                compose.onRoot().performTouchInput { swipeLeft(300f, 200f, durationMillis = 60) }
                compose.mainClock.advanceTimeBy(30)
            }
            compose.mainClock.autoAdvance = true
            waitForPanel(2, bottom)
        }
    }

    @Test
    fun `Android's back swipe, two fingers and a finger that slips don't go to another panel`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapRight()
            waitForPanel(1, topRight)
            touch {
                down(centerLeft)
                repeat(6) { moveBy(Offset(20f, 0f)) }
                cancel() // Android does this once it's sure that the user wants to go back.
            }
            touch {
                down(0, center)
                down(1, center + Offset(0f, 50f))
                repeat(6) {
                    updatePointerBy(0, Offset(20f, 0f))
                    updatePointerBy(1, Offset(20f, 0f))
                    move()
                }
                up(0)
                repeat(6) { moveBy(1, Offset(20f, 0f)) }
                up(1)
            }
            touch { swipe(center, center + Offset(20f, 0f)) }
            touch { swipe(center, center + Offset(60f, 100f)) }
            waitABit()
            assertTrue("Isn't at the panel any more", shows(1, topRight))
            assertTitle(isShown = false)
        }
    }

    @Test
    fun `swiping the whole page goes to another page, and each page stays at its panel`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapRight()
            waitForPanel(1, topRight)
            tapCenter()
            waitForPanel(1, wholePage)
            touch { swipeLeft() }
            waitForPanel(2, wholePage)
            tapCenter()
            waitForPanel(2, topLeft)
            tapCenter()
            touch { swipeRight() }
            waitForPanel(1, wholePage)
            tapCenter()
            waitForPanel(1, topRight)
        }
    }

    @Test
    fun `shows a page whole if the panels aren't sure, and the next tap goes to the next page`() {
        found = Detection.Found(listOf(topLeft, bottom.copy(score = 0.6f)), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            for (page in 1..3) {
                waitForPanel(page, wholePage)
                assertTitle(isShown = false)
                tapRight()
            }
            waitForEnd()
            tapLeft()
            waitForPanel(3, wholePage)
            tapLeft()
            waitForPanel(2, wholePage)
        }
    }

    @Test
    fun `doesn't wait for the panels, and goes to the first one once they're there`() {
        ready = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            tapRight()
            waitForPanel(2, wholePage)
            ready.complete(Unit)
            waitForPanel(2, topLeft)
        }
    }

    @Test
    fun `goes to the last panel of the page before, also if that wasn't looked at yet`() {
        komga.progress["one"] = FakeKomga.Progress(3)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor("3 of 3")
            turnOn()
            waitForPanel(3, topLeft)
            tapLeft()
            waitForPanel(2, bottom)
        }
    }

    @Test
    fun `every quick tap counts, also while the page is turning`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanelsOnTwoPages()
            compose.mainClock.autoAdvance = false
            repeat(5) { tapRightAfter(30) }
            compose.mainClock.autoAdvance = true
            waitForPanel(2, bottom)
        }
    }

    @Test
    fun `a tap counts for the page that a swipe is going to`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            zoomInAndOutBeforePanelsAreFound()
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { swipeLeft(300f, 100f, durationMillis = 100) }
            tapRightAfter(50)
            compose.mainClock.autoAdvance = true
            waitForPanel(2, topRight)
        }
    }

    @Test
    fun `a swipe counts for the page that another swipe is going to, also if that has only just started`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            zoomInAndOutBeforePanelsAreFound()
            compose.mainClock.autoAdvance = false
            for ((distance, steps) in listOf(70f to 3, 200f to 6)) {
                compose.onRoot().performTouchInput { down(Offset(300f, centerY)) }
                repeat(steps) {
                    compose.mainClock.advanceTimeByFrame()
                    compose.onRoot().performTouchInput { moveBy(Offset(-distance / steps, 0f)) }
                }
                compose.onRoot().performTouchInput { up() }
                compose.mainClock.advanceTimeBy(32)
            }
            compose.mainClock.autoAdvance = true
            waitForPanel(2, topRight)
        }
    }

    @Test
    fun `a flick right after a tap doesn't show the title, also when the app is too slow to handle them one by one`() {
        val page1 = CompletableDeferred<Unit>()
        komga.slowImages["/api/v1/books/one/pages/1"] = page1
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            assertTitle(isShown = false)
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput {
                down(Offset(right - 20f, centerY))
                up()
                down(Offset(300f, centerY))
                repeat(2) { moveBy(Offset(-30f, 0f)) }
                up()
            }
            compose.mainClock.autoAdvance = true
            waitABit()
            assertTitle(isShown = false)
            page1.complete(Unit)
        }
    }

    @Test
    fun `a finger that stops a page on its way to the next one doesn't leave it halfway`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            zoomInAndOutBeforePanelsAreFound()
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { swipeLeft(300f, 100f, durationMillis = 100) }
            compose.mainClock.advanceTimeBy(50)
            assertTrue("Isn't on its way", boundsOf(2).left in 1f..359f)
            compose.onRoot().performTouchInput { swipe(center, center + Offset(0f, 200f)) }
            compose.mainClock.autoAdvance = true
            waitForPanel(2, topLeft)
        }
    }

    @Test
    fun `a tap right after a swipe can also turn the page again`() {
        found = Detection.Found(emptyList(), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            for (millis in listOf(50L, 150L, 300L)) {
                waitForPanel(1, wholePage)
                compose.mainClock.autoAdvance = false
                compose.onRoot().performTouchInput { swipeLeft(300f, 100f, durationMillis = 100) }
                tapRightAfter(millis)
                compose.mainClock.autoAdvance = true
                waitForPanel(3, wholePage)
                repeat(2) { tapLeft() }
            }
        }
    }

    @Test
    fun `a tap right after a short flick doesn't skip a panel`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            zoomInAndOutBeforePanelsAreFound()
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { swipeLeft(300f, 230f, durationMillis = 40) }
            tapRightAfter(16)
            compose.mainClock.autoAdvance = true
            waitForPanel(2, topRight)
        }
    }

    @Test
    fun `a tap right after a swipe to the end doesn't undo it`() {
        found = Detection.Found(emptyList(), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            tapRight()
            waitForPanel(2, wholePage)
            tapRight()
            waitForPanel(3, wholePage)
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { swipeLeft(300f, 150f, durationMillis = 100) }
            tapRightAfter(16)
            compose.mainClock.autoAdvance = true
            waitForEnd()
        }
    }

    @Test
    fun `two taps count as two, also when the app is too slow to handle them one by one`() {
        found = Detection.Found(emptyList(), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput {
                repeat(2) { // Unlike `click`, this takes no time.
                    down(Offset(right - 20f, centerY))
                    up()
                }
            }
            compose.mainClock.autoAdvance = true
            waitForPanel(3, wholePage)
        }
    }

    @Test
    fun `a tap on a page that couldn't be loaded goes to the next page, not to a panel nobody can see`() {
        komga.missingOnce += "/api/v1/books/one/pages/2"
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            waitABit() // The panels of page 2 are found in the meantime.
            repeat(3) { tapRight() }
            waitFor("Couldn’t load page 2")
            tapRight()
            waitForPanel(3, topLeft)
        }
    }

    @Test
    fun `a swipe while a tap turns to a page that can't be loaded goes to the one after it`() {
        komga.missingOnce += "/api/v1/books/one/pages/2"
        found = Detection.Found(emptyList(), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            waitABit()
            compose.mainClock.autoAdvance = false
            tapRightAfter(0)
            compose.mainClock.advanceTimeBy(150)
            compose.onRoot().performTouchInput { swipeLeft(300f, 100f, durationMillis = 100) }
            compose.mainClock.autoAdvance = true
            waitForPanel(3, wholePage)
            assertTitle(isShown = false)
        }
    }

    @Test
    fun `panels that are found while the user looks around on the page wait for the next tap`() {
        ready = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            touch { doubleClick(center) }
            touch {
                down(center)
                repeat(6) { moveBy(Offset(-10f, 0f)) }
            }
            ready.complete(Unit)
            waitABit()
            touch {
                repeat(6) { moveBy(Offset(-10f, 0f)) }
                up()
            }
            waitABit()
            assertTrue("Isn't zoomed in any more", boundsOf(1).width > 800)
            assertEquals("Turned the page", emptyList<Pair<String, Int?>>(), sentProgress("one"))
            tapRight()
            waitForPanel(1, topLeft)
        }
    }

    @Test
    fun `a tap in the center counts if the panels are found right after it`() {
        ready = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { click(center) }
            ready.complete(Unit)
            repeat(10) { // It waits 300 ms for a second tap.
                Thread.sleep(20)
                compose.mainClock.advanceTimeBy(20)
            }
            compose.mainClock.autoAdvance = true
            waitFor(hasTitle)
        }
    }

    /** The page then stays whole for now. */
    private fun zoomInAndOutBeforePanelsAreFound() {
        ready = CompletableDeferred()
        openIssue1()
        turnOn()
        waitForPanel(1, wholePage)
        repeat(2) { touch { doubleClick(center) } }
        ready.complete(Unit)
        waitABit()
        assertTrue("Didn't wait", shows(1, wholePage))
    }

    @Test
    fun `a page that was zoomed before its panels were found goes to them after showing the title`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            zoomInAndOutBeforePanelsAreFound()
            tapCenter()
            waitFor(hasTitle)
            tapCenter()
            waitForPanel(1, topLeft)
        }
    }

    @Test
    fun `a page that was zoomed before its panels were found starts at the first one when the user comes back to it`() {
        komga.missingOnce += "/api/v1/books/one/pages/2"
        ActivityScenario.launch(MainActivity::class.java).use {
            zoomInAndOutBeforePanelsAreFound()
            touch { swipeLeft() }
            waitFor("Couldn’t load page 2")
            touch { swipeRight() }
            waitForPanel(1, topLeft)
        }
    }

    @Test
    fun `panels stay clear of the camera and of what Android shows`() {
        RuntimeEnvironment.setQualifiers("w740dp-h360dp-land")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.onActivity {
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 28, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 24))
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(40, 0, 0, 0))
                    .build()
                ViewCompat.dispatchApplyWindowInsets(it.window.decorView, insets)
            }
            waitUntil { areaOf(1, topLeft).run { top >= 28 && bottom <= 360 - 24 && left >= 40 } }
            assertEquals("Isn't in the middle of what's left", IntOffset(390, 182), areaOf(1, topLeft).center.round())
        }
    }

    @Test
    fun `the button of a page that couldn't be loaded isn't at the sides, also with large text`() {
        komga.missingOnce += "/api/v1/books/one/pages/2"
        RuntimeEnvironment.setFontScale(2f)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            repeat(3) { tapRight() }
            waitFor("Try again")
            val button = compose.onNodeWithText("Try again").fetchSemanticsNode().boundsInRoot
            assertTrue("$button", button.left >= 0.3f * 360 && button.right <= 0.7f * 360)
        }
    }

    @Test
    fun `a swipe while a tap turns to a page that's still loading goes to the one after it`() {
        val page2 = CompletableDeferred<Unit>()
        komga.slowImages["/api/v1/books/one/pages/2"] = page2
        found = Detection.Found(emptyList(), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            compose.mainClock.autoAdvance = false
            tapRightAfter(0)
            compose.mainClock.advanceTimeBy(150)
            compose.onRoot().performTouchInput { swipeLeft(300f, 100f, durationMillis = 100) }
            compose.mainClock.autoAdvance = true
            waitForPanel(3, wholePage)
            assertTitle(isShown = false)
            page2.complete(Unit)
        }
    }

    @Test
    fun `a swipe while a tap turns to a page without panels goes to the one after it`() {
        found = Detection.Found(emptyList(), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            compose.mainClock.autoAdvance = false
            tapRightAfter(0)
            compose.mainClock.advanceTimeBy(150)
            compose.onRoot().performTouchInput { swipeLeft(300f, 100f, durationMillis = 100) }
            compose.mainClock.autoAdvance = true
            waitForPanel(3, wholePage)
            assertTitle(isShown = false)
        }
    }

    @Test
    fun `turning the phone while the page zooms out doesn't leave the panel zoomed in`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapCenter()
            waitForPanel(1, wholePage)
            touch { doubleClick(center) }
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { click(center) }
            compose.mainClock.advanceTimeBy(400) // It waits 300 for a second tap, and zooms out for 200.
            scenario.recreate()
            compose.mainClock.autoAdvance = true
            waitForPanel(1, topLeft)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a keyboard and a screen reader can go from panel to panel`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            page(1).requestFocus()
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            waitForPanel(1, topRight)
            compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
            waitForPanel(1, topLeft)
            for (page in 1..3) for (panel in listOf(topLeft, topRight, bottom)) {
                waitForPanel(page, panel)
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            }
            waitForEnd()
            compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
            for (page in 3 downTo 1) for (panel in listOf(bottom, topRight, topLeft)) {
                waitForPanel(page, panel)
                compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
            }
            repeat(3) { page(1).performCustomAccessibilityActionWithLabel("Next panel") }
            waitForPanel(2, topLeft)
            page(2).performCustomAccessibilityActionWithLabel("Previous panel")
            waitForPanel(1, bottom)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `Tab goes from a panel to the button that turns the screen and back, and not to another page`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            page(1).requestFocus()
            repeat(3) { compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) } }
            waitForPanel(2, topLeft)
            page(1).assertIsFocused()
            for (next in listOf(page(2), compose.onNode(turnButton), page(2))) {
                compose.onRoot().performKeyInput { pressKey(Key.Tab) }
                next.assertIsFocused()
                waitForPanel(2, topLeft)
            }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `Page Down goes to the next page, but not while a step already turns it`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            page(1).requestFocus()
            compose.onRoot().performKeyInput { pressKey(Key.PageDown) }
            waitForPanel(2, topLeft)
            compose.onRoot().performKeyInput { pressKey(Key.PageUp) }
            waitForPanel(1, topLeft)
            repeat(2) { compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) } }
            waitForPanel(1, bottom)
            compose.mainClock.autoAdvance = false
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            compose.mainClock.advanceTimeBy(96)
            compose.onRoot().performKeyInput { pressKey(Key.PageDown) }
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            waitForPanel(2, topLeft)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the arrow keys still go from panel to panel after the screen turned`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.turnScreen()
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            waitForPanel(1, topRight)
            compose.onNode(turnButton).requestFocus()
            compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
            waitForPanel(1, bottom)
        }
    }

    @Test
    fun `says what a tap in the center does`() {
        fun saysOnTap(label: String) = SemanticsMatcher("says '$label'") {
            it.config.getOrNull(SemanticsActions.OnClick)?.label == label
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            page(1).assert(saysOnTap("Show the whole page and the title"))
            page(1).performSemanticsAction(SemanticsActions.OnClick)
            waitForPanel(1, wholePage)
            page(1).assert(saysOnTap("Go back to the panel"))
        }
    }

    @Test
    fun `works in a book that's read incognito`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Space / Patrol?")
            holdAndTap("Issue 1", "Read incognito")
            turnOn()
            waitForPanel(1, topLeft)
            tapRight()
            waitForPanel(1, topRight)
            tapCenter()
            waitFor(hasContentDescription("Incognito"))
        }
    }

    @Test
    fun `a page without panels can be zoomed and moved by hand`() {
        found = Detection.Found(emptyList(), emptyList())
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, wholePage)
            touch { doubleClick(center) }
            assertTrue("Didn't zoom in", !shows(1, wholePage))
            touch { doubleClick(center) }
            waitForPanel(1, wholePage)
            touch { pinchFromTheSide() }
            assertTrue("Didn't zoom in", !shows(1, wholePage))
            val before = boundsOf(1)
            touch { swipeUp() }
            assertTrue("Didn't move", boundsOf(1).top < before.top)
            assertTitle(isShown = false)
            tapRight()
            waitForPanel(2, wholePage)
        }
    }

    @Test
    fun `only the whole page can be zoomed by hand, and going back to its panel undoes that`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            val near = Offset(20f, 0f)
            val far = Offset(80f, 0f)
            touch { pinch(center - near, center - far, center + near, center + far) }
            touch { pinchFromTheSide() }
            touch { swipeUp() }
            waitABit()
            assertTrue("Isn't at the panel any more", shows(1, topLeft))
            assertTitle(isShown = false)
            tapCenter()
            touch { doubleClick(center) }
            assertTrue("Didn't zoom in", !shows(1, wholePage))
            tapCenter()
            waitForPanel(1, topLeft)
            tapCenter()
            waitForPanel(1, wholePage)
        }
    }

    @Test
    fun `stays at the panel when the phone is turned`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapRight()
            waitForPanel(1, topRight)
            RuntimeEnvironment.setQualifiers("w740dp-h360dp-land")
            scenario.recreate()
            waitForPanel(1, topRight)
        }
    }

    @Test
    fun `stays at the panel after Android closed the app in the background`() {
        lateinit var state: Bundle
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapRight()
            waitForPanel(1, topRight)
            state = scenario.savedState()
        }
        restoreApp(state) { waitForPanel(1, topRight) }
    }

    /** The arrow is only there together with the whole page. */
    private fun closeBook() {
        tapCenter()
        waitFor(hasTitle)
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun leaveIssue1AtTopRight() {
        openIssue1()
        turnOn()
        waitForPanel(1, topLeft)
        tapRight()
        waitForPanel(1, topRight)
        closeBook()
    }

    private fun waitForWholePageWithTitle(number: Int) {
        waitForPanel(number, wholePage)
        waitFor("$number of 3")
    }

    @Test
    fun `opens a book again at the panel it was left at`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            leaveIssue1AtTopRight()
            tap("Issue 1")
            waitForPanel(1, topRight)
            assertTitle(isShown = false)
            repeat(4) { tapRight() }
            waitForPanel(2, bottom)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("Issue 1")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            tap("Space / Patrol?")
            tap("Issue 1")
            waitForPanel(2, bottom)
            tapLeft()
            waitForPanel(2, topRight)
        }
    }

    @Test
    fun `opens a book at the last panel of a page the user went back to, also if they left before it was found`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            komga.progress["one"] = FakeKomga.Progress(2)
            ready = CompletableDeferred()
            openIssue1()
            turnOn()
            waitForPanel(2, wholePage)
            tapLeft()
            waitForPanel(1, wholePage)
            assertEquals("one" to 1, sentProgress("one").last())
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            ready.complete(Unit)
            tap("Issue 1")
            waitForPanel(1, bottom)
        }
    }

    @Test
    fun `another part of the book is shown whole at first, and going back leads to the panel the user was at`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            turnOn()
            waitForPanel(42, topRight)
            tapLeft()
            waitForPanel(42, topLeft)
            tapCenter()
            slideTo(100)
            waitForPanel(100, wholePage)
            assertTitle(isShown = true)
            tapCenter()
            waitForPanel(100, topRight)
            tapLeft()
            waitForPanel(100, topLeft)
            tapCenter()
            tap("Back to page 42")
            waitForPanel(42, wholePage)
            tapCenter()
            waitForPanel(42, topLeft)
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `a page the user goes to starts at its first panel, also if they've read it before`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            turnOn()
            waitForPanel(42, topRight)
            tapCenter()
            slideTo(100)
            waitForPanel(100, wholePage)
            tapCenter()
            waitForPanel(100, topRight)
            tapLeft()
            waitForPanel(100, topLeft)
            tapCenter()
            slideTo(150)
            waitForPanel(150, wholePage)
            slideTo(100)
            waitForPanel(100, wholePage)
            tapCenter()
            waitForPanel(100, topRight)
        }
    }

    @Test
    fun `the page of another device starts at its first panel, also if the user has looked at it before`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            turnOn()
            waitForPanel(42, topRight)
            tapCenter()
            slideTo(100)
            waitForPanel(100, wholePage)
            tapCenter()
            waitForPanel(100, topRight)
            tapLeft()
            waitForPanel(100, topLeft)
            tapCenter()
            tap("Back to page 42")
            waitForPanel(42, wholePage)
            tapCenter()
            waitForPanel(42, topRight)
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.progress["volume2"] = FakeKomga.Progress(100)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("Go to page 100?")
            tap("Go")
            waitForPanel(100, topRight)
        }
    }

    @Test
    fun `opens a book at the panel the user was at before they looked at another part`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            turnOn()
            waitForPanel(42, topRight)
            tapLeft()
            waitForPanel(42, topLeft)
            tapCenter()
            slideTo(100)
            waitForPanel(100, wholePage)
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Volume 2")
            waitForPanel(42, topLeft)
        }
    }

    @Test
    fun `opens a book at the panel the user read on to in another part`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            turnOn()
            waitForPanel(42, topRight)
            tapCenter()
            slideTo(100)
            tapCenter()
            for (panel in listOf(topRight, topLeft, bottom)) {
                waitForPanel(100, panel)
                tapLeft()
            }
            waitForPanel(101, topRight)
            tapLeft()
            waitForPanel(101, topLeft)
            assertEquals(listOf("volume2" to 101), sentProgress("volume2"))
            tapCenter()
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Volume 2")
            waitForPanel(101, topLeft)
        }
    }

    @Test
    fun `opens a book at the first panel if another device got further`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            komga.progress["one"] = FakeKomga.Progress(2)
            tap("Issue 1")
            waitForWholePageWithTitle(2)
            tapCenter()
            waitForPanel(2, topLeft)
        }
    }

    @Test
    fun `starts a book over at the first panel if another device finished it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            komga.progress["one"] = FakeKomga.Progress(3, completed = true)
            tap("Issue 1")
            waitForWholePageWithTitle(1)
        }
    }

    @Test
    fun `starts a book that was read over at the first panel, also if it has only one page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Zebra")
            tap("Strip")
            turnOn()
            waitForPanel(1, topLeft)
            repeat(2) { tapRight() }
            waitForPanel(1, bottom)
            closeBook()
            assertEquals("strip" to 1, sentProgress("strip").last())
            komga.progress.clear() // Also if it's marked as unread on another device.
            tap("Strip")
            waitForPanel(1, wholePage)
            waitFor("1 of 1")
            tapCenter()
            waitForPanel(1, topLeft)
        }
    }

    @Test
    fun `zooming before the panels are found again doesn't lose the saved one`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            runBlocking { GlobalContext.get().get<PageDetections>().clear() }
            ready = CompletableDeferred()
            tap("Issue 1")
            waitForPanel(1, wholePage)
            repeat(2) { touch { doubleClick(center) } }
            ready.complete(Unit)
            waitABit()
            assertTrue("Didn't wait", shows(1, wholePage))
            tapLeft()
            waitForPanel(1, topRight)
            closeBook()
            tap("Issue 1")
            waitForPanel(1, topRight)
        }
    }

    @Test
    fun `a book that was read without guided view opens with its title once that's on`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitForWholePageWithTitle(1)
            touch { swipeLeft() }
            waitForWholePageWithTitle(2)
            compose.onNodeWithContentDescription("Back").performClick()
            GlobalContext.get().get<ReadingSettings>().setGuided(true)
            tap("Issue 1")
            waitForWholePageWithTitle(2)
        }
    }

    @Test
    fun `opens a book once its panels are found again, at the last one if there are fewer`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            repeat(2) { tapRight() }
            waitForPanel(1, bottom)
            closeBook()
            runBlocking { GlobalContext.get().get<PageDetections>().clear() }
            found = Detection.Found(listOf(topRight, topLeft), emptyList())
            ready = CompletableDeferred()
            tap("Issue 1")
            waitForPanel(1, wholePage)
            assertTitle(isShown = false)
            ready.complete(Unit)
            waitForPanel(1, topRight)
            tapLeft()
            waitForPanel(1, topLeft)
        }
    }

    private fun stepBeforeThePageIsThere(step: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            images.memoryCache!!.clear()
            images.diskCache!!.clear()
            val image = CompletableDeferred<Unit>()
            komga.slowImages["/api/v1/books/one/pages/1"] = image
            komga.images.clear()
            tap("Issue 1")
            waitUntil { "/api/v1/books/one/pages/1" in komga.images }
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            step()
            image.complete(Unit)
            waitForPanel(1, topRight)
            assertEquals(emptyList<Pair<String, Int?>>(), sentProgress("one"))
            tapRight()
            waitForPanel(1, bottom)
        }
    }

    @Test
    fun `a tap before the page is there doesn't skip the rest of it`() = stepBeforeThePageIsThere { tapRight() }

    @Test
    fun `a swipe before the page is there doesn't skip the rest of it`() =
        stepBeforeThePageIsThere { touch { swipeLeft() } }

    @Test
    fun `a tap before the panels are found again doesn't skip the rest of the page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            runBlocking { GlobalContext.get().get<PageDetections>().clear() }
            ready = CompletableDeferred()
            tap("Issue 1")
            waitForPanel(1, wholePage)
            tapRight()
            ready.complete(Unit)
            waitForPanel(1, topRight)
            assertEquals(emptyList<Pair<String, Int?>>(), sentProgress("one"))
        }
    }

    @Test
    fun `a page that can't load when a book opens can be skipped`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            images.memoryCache!!.clear()
            images.diskCache!!.clear()
            komga.imageFailure = IOException()
            tap("Issue 1")
            waitFor("Couldn’t load page 1")
            repeat(2) { tapRight() }
            waitUntil { sentProgress("one") == listOf("one" to 2) }
        }
    }

    @Test
    fun `keeps the panel if the book couldn't be marked`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            komga.savesProgress = false
            holdAndTap("Issue 1", "Mark as read")
            tap("OK")
            tap("Issue 1")
            waitForPanel(1, topRight)
        }
    }

    @Test
    fun `reading incognito starts at the saved panel, but doesn't change it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            leaveIssue1AtTopRight()
            holdAndTap("Issue 1", "Read incognito")
            waitForPanel(1, topRight)
            tapRight()
            waitForPanel(1, bottom)
            closeBook()
            tap("Issue 1")
            waitForPanel(1, topRight)
        }
    }

    /** Marks the book with [mark] after it was left at the second panel. After that, no device has read it. */
    private fun assertForgetsPanel(mark: () -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use {
            komga.progress["one"] = FakeKomga.Progress(1)
            leaveIssue1AtTopRight()
            mark()
            waitFor("Issue 1")
            sentProgress("one")
            komga.progress.clear()
            tap("Issue 1")
            waitForWholePageWithTitle(1)
            tapCenter()
            waitForPanel(1, topLeft)
        }
    }

    private fun markInReader(action: String) {
        tap("Issue 1")
        waitForPanel(1, topRight)
        tapCenter()
        waitFor(hasTitle)
        compose.onNodeWithContentDescription("More options").performClick()
        tap(action)
    }

    @Test
    fun `forgets the panel when the book is marked as unread in the list`() =
        assertForgetsPanel { holdAndTap("Issue 1", "Reset progress") }

    @Test
    fun `forgets the panel when the book is marked as read in the list`() =
        assertForgetsPanel { holdAndTap("Issue 1", "Mark as read") }

    @Test
    fun `forgets the panel when the book is marked as unread while it's open`() =
        assertForgetsPanel { markInReader("Reset progress") }

    @Test
    fun `forgets the panel when the book is marked as read while it's open`() =
        assertForgetsPanel { markInReader("Mark as read") }

    @Test
    fun `without guided view, a book opens as usual and only goes to its panel once that's turned on`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapRight()
            waitForPanel(1, topRight)
            tapCenter()
            waitFor(hasTitle)
            compose.onNodeWithContentDescription("Guided view").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Issue 1")
            waitForWholePageWithTitle(1)
            turnOn()
            waitForPanel(1, topRight)
        }
    }

    @Test
    fun `stays on for other books, and shows whole pages again when it's turned off`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapCenter()
            waitFor(hasTitle)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Issue 1")
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Manga")
            tap("Volume 1")
            waitForPanel(1, wholePage)
            assertTitle(isShown = true)
            tapRight()
            waitForPanel(1, topRight)
            tapCenter()
            waitFor(hasTitle)
            compose.onNodeWithContentDescription("Guided view").performClick()
            assertTitle(isShown = true)
            tapRight()
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            assertTrue(shows(1, wholePage))
        }
    }

    @Test
    fun `a panel is sharp`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            waitUntil {
                val pixels = page(1).captureToImage().toPixelMap()
                val middle = (100..260).map { pixels[it, pixels.height / 2].luminance() }
                middle.max() - middle.min() > 0.5f
            }
        }
    }

    @Test
    fun `a panel also fills the screen if the page is smaller than that`() {
        // The first panel is green.
        drawPages(100, 200) { x, y -> if (x in 5 until 48 && y in 10 until 90) Color.GREEN else Color.WHITE }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitFor(hasContentDescription("Page 1"))
            waitUntil {
                val pixels = page(1).captureToImage().toPixelMap()
                fun isGreen(x: Int, y: Int) = pixels[x, y].run { green > 0.9f && red < 0.1f }
                val across = (0 until 360).filter { isGreen(it, 370) }
                val down = (0 until 740).filter { isGreen(180, it) }
                across.size in 340..350 && abs(across.average() - 180) < 3 && abs(down.average() - 370) < 3
            }
        }
    }

    @Test
    fun `everything around a panel is dimmed, but not on a whole page`() {
        drawPages(720, 1080) { _, _ -> Color.WHITE }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            fun brightness(y: Int) = page(1).captureToImage().toPixelMap()[180, y].luminance()
            val area = areaOf(1, topLeft)
            waitUntil { brightness(area.bottom.toInt() - 2) > 0.99f } // Images fade in.
            assertTrue(brightness(area.bottom.toInt() + 20) in 0.01f..0.1f)
            tapCenter()
            waitForPanel(1, wholePage)
            assertTrue(brightness(area.bottom.toInt() + 20) > 0.99f)
        }
    }

    @Test
    fun `no bright line stays at the edge of a dimmed page`() {
        RuntimeEnvironment.setQualifiers("w360dp-h780dp-xxhdpi")
        drawPages(1988, 3057) { _, _ -> Color.WHITE }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitFor(hasContentDescription("Page 1"))
            waitUntil { boundsOf(1).width > 2000 }
            repeat(2) { tapRight() }
            waitUntil { boundsOf(1).width < 1300 }
            val page = boundsOf(1)
            val belowPanel = (page.center.y + (bottom.bottom - 0.5f) * page.width * 3057 / 1988).toInt() + 40
            fun brightness() = page(1).captureToImage().toPixelMap().let { pixels ->
                (belowPanel until pixels.height).map { pixels[pixels.width / 2, it].luminance() }
            }
            waitUntil { brightness().first() > 0.03f } // Images fade in.
            assertTrue("${brightness().max()}", brightness().max() < 0.05f)
        }
    }

    private fun ActivityScenario<MainActivity>.areSystemBarsShown(): Boolean {
        var areShown = emptyList<Boolean>()
        onActivity {
            val insets = ViewCompat.getRootWindowInsets(it.window.decorView)!!
            areShown = listOf(
                insets.isVisible(WindowInsetsCompat.Type.statusBars()),
                insets.isVisible(WindowInsetsCompat.Type.navigationBars()),
            )
        }
        return areShown.distinct().single()
    }

    private fun ActivityScenario<MainActivity>.assertSystemBars(areShown: Boolean) =
        assertEquals(areShown, areSystemBarsShown())

    @Test
    fun `in guided view, the clock and gesture bar are only shown together with the title`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            tapCenter()
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            scenario.assertSystemBars(areShown = true)
            tapCenter()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.assertSystemBars(areShown = false)
            scenario.recreate()
            waitForPanel(1, topLeft)
            scenario.assertSystemBars(areShown = false)
            tapCenter()
            waitFor(hasTitle)
            scenario.assertSystemBars(areShown = true)
            tapCenter()
            waitForPanel(1, topLeft)
            scenario.assertSystemBars(areShown = false)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("Issue 1")
            waitUntil { compose.onAllNodes(hasContentDescription("Page 1")).fetchSemanticsNodes().isEmpty() }
            scenario.assertSystemBars(areShown = true)
        }
    }

    @Test
    fun `the clock and gesture bar hide again after the user swiped them in`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.onActivity {
                val bars = WindowCompat.getInsetsController(it.window, it.window.decorView)
                // The other behavior turns Android's back swipe off, and then it would go to another panel.
                assertEquals(WindowInsetsControllerCompat.BEHAVIOR_DEFAULT, bars.systemBarsBehavior)
                bars.show(WindowInsetsCompat.Type.systemBars())
            }
            compose.waitForIdle()
            scenario.assertSystemBars(areShown = true)
            waitUntil { !scenario.areSystemBarsShown() }
        }
    }

    private val turnButton = hasContentDescription("Turn the screen")

    private fun assertTurnButton(isShown: Boolean) =
        assertEquals(if (isShown) 1 else 0, compose.onAllNodes(turnButton).fetchSemanticsNodes().size)

    private fun ActivityScenario<MainActivity>.assertOrientation(expected: Int) = onActivity {
        assertEquals(expected, it.requestedOrientation)
    }

    private fun ActivityScenario<MainActivity>.turnScreen() {
        compose.onNode(turnButton).performClick()
        compose.waitForIdle()
        assertOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        RuntimeEnvironment.setQualifiers("w740dp-h360dp-land")
        recreate()
        waitForPanel(1, topLeft)
    }

    @Test
    fun `a button turns the screen`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            tapCenter()
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            assertTurnButton(isShown = false)
            tapCenter()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            scenario.turnScreen()
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
            compose.onNode(turnButton).performClick()
            compose.waitForIdle()
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        }
    }

    @Test
    fun `the whole page is shown the way the phone is set, and going back to the panel turns the screen again`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.turnScreen()
            tapCenter()
            waitFor(hasTitle)
            assertTurnButton(isShown = false)
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            RuntimeEnvironment.setQualifiers("w360dp-h740dp-port")
            scenario.recreate()
            waitForPanel(1, wholePage)
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            tapCenter()
            waitForPanel(1, topLeft)
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        }
    }

    @Test
    fun `after closing the book or while guided view is off, the phone decides`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.turnScreen()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("Issue 1")
            waitUntil { compose.onAllNodes(hasContentDescription("Page 1")).fetchSemanticsNodes().isEmpty() }
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            RuntimeEnvironment.setQualifiers("w360dp-h740dp-port")
            scenario.recreate()
            tap("Issue 1")
            waitForPanel(1, topLeft)
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            scenario.turnScreen()
            tapCenter()
            waitFor(hasTitle)
            compose.onNodeWithContentDescription("Guided view").performClick()
            tapCenter()
            waitUntil { compose.onAllNodes(hasTitle).fetchSemanticsNodes().isEmpty() }
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }
    }

    @Test
    fun `a tap while the book closes doesn't turn the list`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.turnScreen()
            tapCenter()
            waitFor(hasTitle)
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            compose.mainClock.autoAdvance = false
            tapCenter()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            repeat(40) { compose.mainClock.advanceTimeByFrame() }
            compose.mainClock.autoAdvance = true
            waitFor("Issue 1")
            waitUntil { compose.onAllNodes(hasContentDescription("Page 1")).fetchSemanticsNodes().isEmpty() }
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }
    }

    @Test
    fun `the clock and gesture bar are back as soon as the book closes`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            compose.mainClock.autoAdvance = false
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
            compose.onNodeWithContentDescription("Page 1").assertExists() // It's still fading out.
            scenario.assertSystemBars(areShown = true)
            compose.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `saves the page when the user closes the book from a turned panel`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.turnScreen()
            repeat(3) { tapRight() }
            waitForPanel(2, topLeft)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("Issue 1")
            assertEquals("one" to 2, sentProgress("one").last())
        }
    }

    @Test
    fun `the screen doesn't stay turned if Android stopped the app and the book can't be opened again`() {
        lateinit var state: Bundle
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.turnScreen()
            state = scenario.savedState()
        }
        restoreApp(state, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            waitForPanel(1, topLeft)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, it.requestedOrientation)
        }
        komga.failure = IOException()
        restoreApp(state, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            waitFor("Try again")
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, it.requestedOrientation)
        }
    }

    @Test
    fun `other screens aren't turned if the reader was gone before it could undo that`() {
        restoreApp(Bundle(), ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            waitFor("Connect to Komga")
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, it.requestedOrientation)
        }
        lateinit var state: Bundle
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Issue 1")
            state = scenario.savedState()
        }
        restoreApp(state, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) {
            waitFor("Issue 1")
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, it.requestedOrientation)
        }
    }

    @Test
    fun `a large screen can't be turned, also after turning a small one and unfolding the phone`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            scenario.turnScreen()
            RuntimeEnvironment.setQualifiers("sw673dp-w673dp-h841dp-port")
            scenario.recreate()
            waitFor(hasContentDescription("Page 1"))
            waitABit()
            assertTitle(isShown = false)
            assertTurnButton(isShown = false)
            scenario.assertOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        }
    }

    @Test
    fun `there's no button to turn the screen while another app is on it too`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            scenario.onActivity { shadowOf(it).setInMultiWindowMode(true) }
            turnOn()
            waitForPanel(1, topLeft)
            assertTurnButton(isShown = false)
        }
    }

    @Test
    fun `a page that can't load can be tried again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            turnOn()
            waitForPanel(1, topLeft)
            tapCenter()
            waitFor(hasTitle)
            compose.onNodeWithContentDescription("Back").performClick()
            images.memoryCache!!.clear()
            images.diskCache!!.clear()
            komga.imageFailure = IOException()
            tap("Issue 1")
            waitFor("Couldn’t load page 1")
            komga.imageFailure = null
            compose.onAllNodesWithText("Try again").onFirst().performClick() // Page 2 has one too.
            waitForPanel(1, topLeft)
        }
    }
}
