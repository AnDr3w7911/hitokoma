package io.github.andr3w7911.hitokoma

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.core.view.allViews
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

/** Checks when the app asks Android to keep the screen on. */
class ScreenOnTest : WholeAppTest() {
    private fun ActivityScenario<MainActivity>.isKeptOn(): Boolean {
        compose.waitForIdle()
        var isKeptOn = false
        onActivity { activity -> isKeptOn = activity.window.decorView.allViews.any { it.keepScreenOn } }
        return isKeptOn
    }

    private fun ActivityScenario<MainActivity>.assertKeptOn(expected: Boolean) = assertEquals(expected, isKeptOn())

    private fun ActivityScenario<MainActivity>.waitUntilKeptOn() = waitUntil { isKeptOn() }

    private fun waitMinutes(minutes: Int) = compose.mainClock.advanceTimeBy(minutes * 60_000L)

    private fun touch(gesture: TouchInjectionScope.() -> Unit) = compose.onRoot().performTouchInput(gesture)

    @Test
    fun `the screen stays on in an open book until it wasn't touched for 10 minutes, and the next touch keeps it on again`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            scenario.waitUntilKeptOn()
            waitMinutes(9)
            scenario.assertKeptOn(true)
            touch { click() }
            waitMinutes(9)
            scenario.assertKeptOn(true)
            waitMinutes(2)
            scenario.assertKeptOn(false)
            touch { swipeLeft() }
            scenario.waitUntilKeptOn()
            touch { click() } // Shows the title again.
            waitFor("2 of 3")
            waitMinutes(11)
            scenario.assertKeptOn(false)
        }
    }

    @Test
    fun `the screen stays on while a finger is on it, and that finger can still turn the page`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            scenario.waitUntilKeptOn()
            waitMinutes(11)
            scenario.assertKeptOn(false)
            touch { down(centerRight - Offset(10f, 0f)) }
            scenario.waitUntilKeptOn()
            waitMinutes(30)
            scenario.assertKeptOn(true)
            touch {
                repeat(10) { moveBy(Offset(-30f, 0f)) }
                up()
            }
            waitFor("2 of 3")
            scenario.waitUntilKeptOn()
            waitMinutes(9)
            scenario.assertKeptOn(true)
            waitMinutes(2)
            scenario.assertKeptOn(false)
        }
    }

    @Test
    fun `a key counts as a touch, also one that goes to another panel`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            scenario.waitUntilKeptOn()
            compose.onNodeWithContentDescription("Guided view").performClick()
            compose.onNodeWithContentDescription("Page 1").requestFocus()
            for (key in listOf(Key.DirectionRight, Key.ShiftLeft)) {
                waitMinutes(11)
                scenario.assertKeptOn(false)
                compose.onRoot().performKeyInput { pressKey(key) }
                scenario.waitUntilKeptOn()
            }
        }
    }

    @Test
    fun `outside a book, the screen is left to Android`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openComics()
            tap("Space / Patrol?")
            waitFor("Issue 1")
            scenario.assertKeptOn(false)
            tap("Issue 1")
            scenario.waitUntilKeptOn()
            compose.onNodeWithContentDescription("Back").performClick()
            waitUntil { compose.onAllNodes(hasContentDescription("Page 1")).fetchSemanticsNodes().isEmpty() }
            scenario.assertKeptOn(false)
        }
    }

    @Test
    fun `while a page can't be loaded, the screen is left to Android`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            komga.imageFailure = IOException()
            openIssue1()
            waitFor("Couldn’t load page 1")
            scenario.assertKeptOn(false)
            komga.imageFailure = null
            compose.onAllNodesWithText("Try again").onFirst().performClick() // Page 2 has one too.
            scenario.waitUntilKeptOn()
            touch { swipeLeft() }
            waitFor("Couldn’t load page 2")
            scenario.assertKeptOn(false)
            touch { swipeRight() }
            waitFor("1 of 3")
            scenario.waitUntilKeptOn()
        }
    }

    @Test
    fun `coming back to the book keeps the screen on, also after it had gone dark`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            scenario.waitUntilKeptOn()
            waitMinutes(11)
            scenario.assertKeptOn(false)
            scenario.moveToState(Lifecycle.State.CREATED)
            waitMinutes(30)
            scenario.moveToState(Lifecycle.State.RESUMED)
            scenario.waitUntilKeptOn()
            waitMinutes(9)
            scenario.assertKeptOn(true)
            waitMinutes(2)
            scenario.assertKeptOn(false)
        }
    }

    @Test
    fun `turning the phone keeps the screen on, and it still goes dark later`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            scenario.waitUntilKeptOn()
            scenario.recreate()
            scenario.waitUntilKeptOn()
            waitMinutes(11)
            scenario.assertKeptOn(false)
        }
    }
}
