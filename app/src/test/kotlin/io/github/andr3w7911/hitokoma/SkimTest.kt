package io.github.andr3w7911.hitokoma

import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.get
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Goes to other parts of a manga with the slider. It has 180 pages, and the user left it at page 42. */
class SkimTest : WholeAppTest() {
    private fun turnPage(from: Int) {
        waitFor(hasContentDescription("Page $from"))
        compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeRight() }
        waitFor(hasText("${from + 1} of ", substring = true))
    }

    private fun turnBack(from: Int) {
        waitFor(hasContentDescription("Page $from"))
        compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeLeft() }
        waitFor(hasText("${from - 1} of ", substring = true))
    }

    private fun goBack() = compose.onNodeWithContentDescription("Back").performClick()

    private val nothing = emptyList<Pair<String, Int?>>()

    @Test
    fun `another part of the book isn't saved until the user turns to a later page there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            turnBack(from = 100)
            turnBack(from = 99)
            assertEquals("They may be looking for the start of a scene", nothing, sentProgress("volume2"))
            turnPage(from = 98)
            assertEquals(listOf("volume2" to 99), sentProgress("volume2"))
            turnBack(from = 99)
            assertEquals(listOf("volume2" to 99, "volume2" to 98), sentProgress("volume2"))
        }
    }

    @Test
    fun `a book opens at the old page if the user only looked at another part`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            slideTo(150)
            waitFor("150 of 180")
            goBack()
            tap("Volume 2")
            waitFor("42 of 180")
            compose.onNodeWithText("Back to page 42").assertDoesNotExist()
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `looking at another part stays that when the phone is turned, the app is left, and Android closes it`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            scenario.recreate()
            waitFor("100 of 180")
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            turnBack(from = 100)
            scenario.savedState()
        }
        restoreApp(state) {
            turnBack(from = 99)
            assertEquals(nothing, sentProgress("volume2"))
            tap("Back to page 42")
            waitFor("42 of 180")
            compose.onNodeWithText("Back to page 42").assertDoesNotExist()
            compose.onNodeWithText("Stay here").assertDoesNotExist()
            assertEquals(nothing, sentProgress("volume2"))
            turnPage(from = 42)
            assertEquals(listOf("volume2" to 43), sentProgress("volume2"))
        }
    }

    @Test
    fun `reading on after Android closed the app is saved, and the way back is still there`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            scenario.savedState()
        }
        restoreApp(state) {
            turnPage(from = 100)
            assertEquals(listOf("volume2" to 101), sentProgress("volume2"))
            tap("Back to page 42")
            waitFor("42 of 180")
            assertEquals(listOf("volume2" to 101, "volume2" to 42), sentProgress("volume2"))
        }
    }

    @Test
    fun `going back saves the old page again, although the user read on to the end`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            slideTo(179)
            waitFor("179 of 180")
            turnPage(from = 179)
            assertEquals(listOf("volume2" to 180), sentProgress("volume2"))
            assertEquals(true, komga.progress["volume2"]?.completed)
            tap("Back to page 42")
            waitFor("42 of 180")
            assertEquals(listOf("volume2" to 180, "volume2" to 42), sentProgress("volume2"))
            assertEquals(false, komga.progress["volume2"]?.completed)
            turnPage(from = 42)
            assertEquals("volume2" to 43, sentProgress("volume2").last())
        }
    }

    @Test
    fun `the way back is to where the user last read, and goes away once they're there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            slideTo(100)
            waitFor("Back to page 42")
            slideTo(150)
            waitFor("150 of 180")
            compose.onNodeWithText("Back to page 42").assertExists()
            turnPage(from = 150)
            compose.onNodeWithText("Back to page 42").assertExists()
            slideTo(60)
            waitFor("Back to page 151")
            slideTo(151)
            waitFor("151 of 180")
            compose.onNodeWithText("Back to page", substring = true).assertDoesNotExist()
            slideTo(152)
            waitFor("Back to page 151")
            turnBack(from = 152)
            compose.onNodeWithText("Back to page", substring = true).assertDoesNotExist()
            assertEquals(listOf("volume2" to 151), sentProgress("volume2"))
        }
    }

    @Test
    fun `looking at the last page doesn't mark a book as read, but turning to it does`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            slideTo(3)
            waitFor("3 of 3")
            turnBack(from = 3)
            assertEquals(nothing, sentProgress("volume"))
            turnPage(from = 2)
            assertEquals(listOf("volume" to 3), sentProgress("volume"))
        }
    }

    @Test
    fun `a finished book stays read when the user looks at a part of it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 3")
            slideTo(100)
            waitFor("100 of 190")
            goBack()
            waitFor(hasStateDescription("Read"))
            assertEquals(nothing, sentProgress("volume3"))
            assertEquals(true, komga.progress["volume3"]?.completed)
        }
    }

    @Test
    fun `a book that was finished just now stays read until the user reads on in another part, and is read again after it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            slideTo(179)
            waitFor("179 of 180")
            turnPage(from = 179)
            turnBack(from = 180)
            slideTo(100)
            waitFor("100 of 180")
            turnBack(from = 100)
            assertEquals(listOf("volume2" to 180), sentProgress("volume2"))
            turnPage(from = 99)
            assertEquals(listOf("volume2" to 180, "volume2" to 100), sentProgress("volume2"))
            tap("Back to page 179")
            waitFor("179 of 180")
            turnBack(from = 179)
            assertEquals(listOf("volume2" to 180, "volume2" to 100, "volume2" to 180), sentProgress("volume2"))
            assertEquals(true, komga.progress["volume2"]?.completed)
        }
    }

    @Test
    fun `reading on is saved after a look at the end of the book`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            slideTo(179)
            waitFor("179 of 180")
            turnPage(from = 179)
            assertEquals(listOf("volume2" to 180), sentProgress("volume2"))
            slideTo(40)
            waitFor("40 of 180")
            turnPage(from = 40)
            turnPage(from = 41)
            goBack()
            tap("Volume 2")
            waitFor("42 of 180")
            assertEquals(FakeKomga.Progress(42), komga.progress["volume2"])
        }
    }

    @Test
    fun `going back in a book that was read before makes it read again, also while Komga can't be reached`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 3")
            slideTo(100)
            waitFor("100 of 190")
            turnPage(from = 100)
            assertEquals(listOf("volume3" to 101), sentProgress("volume3"))
            tap("Back to page 1")
            waitFor("1 of 190")
            assertEquals(listOf("volume3" to 101, "volume3" to 190), sentProgress("volume3"))
            assertEquals(true, komga.progress["volume3"]?.completed)
            turnPage(from = 1)
            assertEquals("Reading it from the start is saved", "volume3" to 2, sentProgress("volume3").last())
        }
        komga.progress["volume3"] = FakeKomga.Progress(190, completed = true)
        komga.sentProgress.clear()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForLibraries()
            tap("Manga")
            tap("Volume 3")
            komga.savesProgress = false
            repeat(2) {
                slideTo(100)
                waitFor("100 of 190")
                turnPage(from = 100)
                tap("Back to page 1")
                waitFor("1 of 190")
            }
            sentProgress("volume3")
            komga.savesProgress = true
            goBack()
            waitFor(hasStateDescription("Read"))
            assertEquals(listOf("volume3" to 190), sentProgress("volume3"))
        }
    }

    @Test
    fun `a page that couldn't be saved is tried again when the user leaves from another part`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            komga.savesProgress = false
            turnPage(from = 42)
            sentProgress("volume2")
            slideTo(100)
            waitFor("100 of 180")
            komga.savesProgress = true
            goBack()
            waitFor("Page 43 of 180")
            assertEquals(listOf("volume2" to 43), sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the page of another device that's after the old one, although the user looks further on`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.progress["volume2"] = FakeKomga.Progress(60)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("Go to page 60?")
            tap("Go")
            waitFor("60 of 180")
            compose.onNodeWithText("Back to page 42").assertDoesNotExist()
            assertEquals(nothing, sentProgress("volume2"))
            turnPage(from = 60)
            assertEquals(listOf("volume2" to 61), sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the page of another device, although the user read on in another part before Komga could tell`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.progress["volume2"] = FakeKomga.Progress(60)
            komga.knowsProgress = false
            scenario.moveToState(Lifecycle.State.RESUMED)
            turnPage(from = 100)
            waitABit()
            assertEquals(nothing, sentProgress("volume2"))
            komga.knowsProgress = true
            turnPage(from = 101)
            waitFor("Go to page 60?")
            assertEquals(nothing, sentProgress("volume2"))
            tap("Stay here")
            waitUntil { sentProgress("volume2") == listOf("volume2" to 102) }
        }
    }

    /** Komga can't tell about the other device when the user comes back, until [FakeKomga.knowsProgress] is true again. */
    private fun ActivityScenario<MainActivity>.leaveWhileAnotherDeviceReads(book: String, page: Int) {
        moveToState(Lifecycle.State.CREATED)
        sentProgress(book)
        komga.sentProgress.clear()
        komga.progress[book] = FakeKomga.Progress(page)
        komga.knowsProgress = false
        val asked = komga.toldAbout.size
        moveToState(Lifecycle.State.RESUMED)
        waitUntil { komga.toldAbout.size > asked }
        waitABit()
    }

    @Test
    fun `leaving the question about another device keeps its page, although the user read on further ahead`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 60)
            turnPage(from = 100)
            waitABit()
            komga.knowsProgress = true
            turnPage(from = 101)
            waitFor("Go to page 60?")
            scenario.moveToState(Lifecycle.State.CREATED)
            assertEquals(nothing, sentProgress("volume2"))
            scenario.moveToState(Lifecycle.State.RESUMED)
            tap("Go")
            waitFor("60 of 180")
            goBack()
            waitFor("Page 60 of 180")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `leaving before Komga tells about another device keeps its page, in a book that was read before too`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 3")
            slideTo(100)
            waitFor("100 of 190")
            turnPage(from = 100)
            scenario.leaveWhileAnotherDeviceReads("volume3", page = 120)
            tap("Back to page 1")
            waitFor("1 of 190")
            waitABit()
            komga.knowsProgress = true
            goBack()
            waitFor("Page 120 of 190")
            assertEquals(nothing, sentProgress("volume3"))
        }
    }

    @Test
    fun `offers the page of another device that's after the old one, although Android closed the app after the user read on`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 60)
            turnPage(from = 100)
            scenario.moveToState(Lifecycle.State.CREATED)
            assertEquals(nothing, sentProgress("volume2"))
            scenario.savedState()
        }
        komga.knowsProgress = true
        restoreApp(state) {
            waitFor("Go to page 60?")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the page of another device that's after the old one, although Android closed the app where the user read on`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 60)
            slideTo(100)
            waitFor("100 of 180")
            turnPage(from = 100)
            slideTo(150)
            waitFor("150 of 180")
            tap("Back to page 101")
            waitFor("101 of 180")
            scenario.moveToState(Lifecycle.State.CREATED)
            assertEquals(nothing, sentProgress("volume2"))
            scenario.savedState()
        }
        komga.knowsProgress = true
        restoreApp(state) {
            waitFor("Go to page 60?")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the page of another device that got further in the part the user read on in`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(10)
            waitFor("10 of 180")
            turnPage(from = 10)
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 20)
            turnPage(from = 11)
            waitABit()
            komga.knowsProgress = true
            turnPage(from = 12)
            waitFor("Go to page 20?")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the page of another device that's after the old one, although the user read on in two other parts`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 60)
            turnPage(from = 100)
            slideTo(150)
            waitFor("150 of 180")
            waitABit()
            komga.knowsProgress = true
            turnPage(from = 150)
            waitFor("Go to page 60?")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the page of another device that got further than the old one after the user went back there`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            turnPage(from = 100)
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 50)
            tap("Back to page 42")
            waitFor("42 of 180")
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 60)
            komga.knowsProgress = true
            turnPage(from = 42)
            waitFor("Go to page 60?")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the page of another device that got further than an earlier part the user read on in`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 5)
            slideTo(10)
            waitFor("10 of 180")
            turnPage(from = 10)
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 20)
            komga.knowsProgress = true
            turnPage(from = 11)
            waitFor("Go to page 20?")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `doesn't offer a page of another device that the user has turned past in another part`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("100 of 180")
            turnPage(from = 100)
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 102)
            turnPage(from = 101)
            turnPage(from = 102)
            waitABit()
            komga.knowsProgress = true
            turnPage(from = 103)
            waitUntil { sentProgress("volume2") == listOf("volume2" to 104) }
            compose.onNodeWithText("Go to page 102?").assertDoesNotExist()
        }
    }

    @Test
    fun `offers the page of another device before a book that was read is read again`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 3")
            slideTo(100)
            waitFor("100 of 190")
            turnPage(from = 100)
            scenario.leaveWhileAnotherDeviceReads("volume3", page = 120)
            komga.knowsProgress = true
            tap("Back to page 1")
            waitFor("Go to page 120?")
            assertEquals(nothing, sentProgress("volume3"))
            tap("Stay here")
            waitUntil { sentProgress("volume3") == listOf("volume3" to 190) }
            waitFor("1 of 190")
        }
    }

    @Test
    fun `offers the page of another device before a book that was read is read again, also if it was only looked at`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 3")
            slideTo(100)
            waitFor("100 of 190")
            scenario.leaveWhileAnotherDeviceReads("volume3", page = 60)
            turnPage(from = 100)
            waitABit()
            komga.knowsProgress = true
            tap("Back to page 1")
            waitFor("Go to page 60?")
            assertEquals(nothing, sentProgress("volume3"))
        }
    }

    @Test
    fun `offers the page of another device before a book that was finished just now is read again`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(179)
            waitFor("179 of 180")
            turnPage(from = 179)
            slideTo(100)
            waitFor("100 of 180")
            turnPage(from = 100)
            scenario.leaveWhileAnotherDeviceReads("volume2", page = 120)
            komga.knowsProgress = true
            tap("Back to page 180")
            waitFor("Go to page 120?")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `going back is saved after the user stayed in a book that was finished before`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(179)
            waitFor("179 of 180")
            turnPage(from = 179)
            slideTo(50)
            waitFor("50 of 180")
            turnPage(from = 50)
            assertEquals("volume2" to 51, sentProgress("volume2").last())
            slideTo(100)
            waitFor("100 of 180")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.progress["volume2"] = FakeKomga.Progress(80)
            scenario.moveToState(Lifecycle.State.RESUMED)
            tap("Stay here")
            turnPage(from = 100)
            assertEquals("volume2" to 101, sentProgress("volume2").last())
            tap("Back to page 51")
            waitFor("51 of 180")
            assertEquals("volume2" to 51, sentProgress("volume2").last())
        }
    }

    @Test
    fun `there's no way back to a page that's gone when Android restores the app`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            slideTo(100)
            waitFor("Back to page 42")
            scenario.savedState()
        }
        komga.replaceFile("volume2", pages = 20)
        restoreApp(state) {
            waitFor("20 of 20")
            compose.onNodeWithText("Back to page", substring = true).assertDoesNotExist()
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `a page that's still moving into place when the user goes elsewhere is the one they come back to`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(hasContentDescription("Page 42"))
            waitFor("42 of 180")
            compose.mainClock.autoAdvance = false
            // Fast, but too short to get to the next page before the finger lifts.
            compose.onNodeWithContentDescription("Page 42").performTouchInput {
                swipe(center, center + Offset(width / 5f, 0f), durationMillis = 60)
            }
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("42 of 180").assertExists()
            compose.onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) { it(99f) }
            compose.mainClock.autoAdvance = true
            waitFor("100 of 180")
            waitFor("Back to page 43")
            assertEquals(listOf("volume2" to 43), sentProgress("volume2"))
        }
    }

    @Test
    fun `reading incognito saves nothing in another part either, and has the way back`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 2", "Read incognito")
            waitFor("42 of 180")
            slideTo(100)
            waitFor("100 of 180")
            turnPage(from = 100)
            tap("Back to page 42")
            waitFor("42 of 180")
            goBack()
            waitFor("Page 42 of 180")
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    private fun thumbnail(page: Int) = "/api/v1/books/volume2/pages/$page/thumbnail"

    /** The pages the app asked for a small picture of. */
    private fun askedFor() = komga.images.filter { it.startsWith("/api/v1/books/volume2/pages/") && it.endsWith("/thumbnail") }
        .map { it.removeSuffix("/thumbnail").substringAfterLast('/').toInt() }

    private fun drag(gesture: TouchInjectionScope.() -> Unit) = compose.onNode(slider).performTouchInput(gesture)

    /** The page the slider is at, while a finger is on it too. */
    private fun sliderPage(): Int {
        compose.waitForIdle()
        val position = compose.onNode(slider).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        return position!!.substringBefore(" of 180").toInt()
    }

    /** Starts to drag the slider toward the end of the book, which is on the left. */
    private fun startDragging(): Int {
        waitFor("42 of 180")
        drag {
            down(Offset(width * 0.7f, centerY))
            moveBy(Offset(-40f, 0f))
        }
        return sliderPage()
    }

    private fun dragOn(): Int {
        drag { moveBy(Offset(-20f, 0f)) }
        return sliderPage()
    }

    /** The server's small pictures are blue, and nothing else on the screen is. */
    private fun showsPicture(): Boolean {
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        return screen[screen.width / 2, screen.height * 2 / 3] == Color.BLUE
    }

    @Test
    fun `dragging shows the page it would go to, and only letting go goes there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(hasContentDescription("Page 42"))
            assertFalse(showsPicture())
            val page = startDragging()
            assertTrue("$page", page in 60..90)
            waitFor("$page of 180")
            waitUntil { showsPicture() }
            compose.onNodeWithText("42 of 180").assertExists()
            val further = dragOn()
            assertTrue("$further after $page", further > page)
            waitFor("$further of 180")
            assertFalse("/api/v1/books/volume2/pages/$further" in komga.images)
            drag { up() }
            waitFor(hasContentDescription("Page $further"))
            compose.onNodeWithText("42 of 180").assertDoesNotExist()
            waitUntil { !showsPicture() }
            assertEquals(nothing, sentProgress("volume2"))
        }
    }

    @Test
    fun `a drag that Android cancels goes nowhere, and the next one works again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(hasContentDescription("Page 42"))
            assertTrue(startDragging() > 42)
            drag { cancel() }
            waitABit()
            assertEquals(42, sliderPage())
            compose.onNodeWithContentDescription("Page 42").assertExists()
            compose.onNodeWithText("Back to page 42").assertDoesNotExist()
            slideTo(100)
            waitFor("Back to page 42")
            drag { down(center) }
            drag { moveBy(Offset(-40f, 0f)) }
            val page = sliderPage()
            drag { up() }
            waitFor(hasContentDescription("Page $page"))
        }
    }

    @Test
    fun `a tap anywhere on the slider goes to that page, and doesn't hide it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(hasContentDescription("Page 42"))
            compose.onNode(slider).assertHeightIsAtLeast(48.dp)
            drag { click(Offset(centerX, 1f)) }
            waitFor("Back to page 42")
            assertTrue("${sliderPage()}", sliderPage() in 89..92)
            drag { click(Offset(centerX / 2, bottom - 1)) }
            waitUntil { sliderPage() in 130..140 }
            compose.onNodeWithText("Back to page 42").assertExists()
        }
    }

    @Test
    fun `the last small picture stays until the next one is there, and the pages in between are never asked for`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            val first = startDragging()
            waitUntil { showsPicture() }
            for (page in 1..180) if (page != first) komga.slowImages[thumbnail(page)] = CompletableDeferred()
            val second = dragOn()
            waitUntil { second in askedFor() }
            dragOn()
            val last = dragOn()
            waitFor("$last of 180")
            assertTrue(showsPicture())
            assertEquals(listOf(first, second), askedFor())
            komga.slowImages.getValue(thumbnail(second)).complete(Unit)
            waitUntil { last in askedFor() }
            assertTrue(showsPicture())
            komga.slowImages.getValue(thumbnail(last)).complete(Unit)
            waitABit()
            assertTrue(showsPicture())
            assertEquals(listOf(first, second, last), askedFor())
        }
    }

    @Test
    fun `a small picture that can't be loaded doesn't leave the one of another page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            val first = startDragging()
            waitUntil { showsPicture() }
            for (page in 1..180) if (page != first) komga.broken += thumbnail(page)
            val second = dragOn()
            waitUntil { !showsPicture() }
            waitFor("$second of 180")
            drag { up() }
            waitFor(hasContentDescription("Page $second"))
        }
    }

    @Test
    fun `without room to save small pictures, the slider only shows the number`() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        app.cacheDir.resolve("page_thumbnails").writeText("Not a folder")
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(hasContentDescription("Page 42"))
            val page = startDragging()
            waitABit()
            assertFalse(showsPicture())
            waitFor("$page of 180")
            drag { up() }
            waitFor(hasContentDescription("Page $page"))
        }
    }

    @Test
    fun `asks again for a small picture that arrived damaged`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            for (page in 1..180) komga.damagedOnce += thumbnail(page)
            val page = startDragging()
            waitUntil { askedFor() == listOf(page) }
            waitABit()
            assertFalse(showsPicture())
            drag { cancel() }
            waitFor("42 of 180")
            assertEquals(page, startDragging())
            waitUntil { showsPicture() }
            assertEquals(listOf(page, page), askedFor())
        }
    }

    @Test
    fun `small pictures are kept apart from the pages, for as long as the book has the same file`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            val page = startDragging()
            waitUntil { thumbnails.diskCache!!.size > 0 && showsPicture() }
            assertTrue(images.memoryCache!!.keys.none { "thumbnail" in it.key && "/pages/" in it.key })
            drag { cancel() }
            goBack()
            thumbnails.memoryCache!!.clear() // As after an app restart.
            tap("Volume 2")
            assertEquals(page, startDragging())
            waitUntil { showsPicture() }
            assertEquals(listOf(page), askedFor())
            drag { cancel() }
            goBack()
            komga.replaceFile("volume2", pages = 180)
            komga.progress["volume2"] = FakeKomga.Progress(42)
            tap("Volume 2")
            assertEquals(page, startDragging())
            waitUntil { showsPicture() }
            assertEquals(listOf(page, page), askedFor())
        }
    }

    @Test
    fun `signing out removes the small pictures`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            startDragging()
            waitUntil { thumbnails.diskCache!!.size > 0 && thumbnails.memoryCache!!.size > 0 }
            drag { cancel() }
            goBack()
            waitFor("Volume 2")
            goBack()
            compose.onNodeWithContentDescription("More options").performClick()
            tap("Sign out")
            waitFor("Connect to Komga")
            waitUntil { thumbnails.diskCache!!.size == 0L && thumbnails.memoryCache!!.size == 0L }
        }
    }

    @Test
    fun `the arrow keys move the slider in the direction the book is read, by one page in a short one`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitFor("1 of 3")
            compose.onNode(slider).requestFocus()
            compose.onNode(slider).performKeyInput { pressKey(Key.DirectionLeft) }
            waitFor("2 of 3")
            compose.onNode(slider).performKeyInput { pressKey(Key.DirectionLeft) }
            waitFor("3 of 3")
            compose.onNode(slider).performKeyInput { pressKey(Key.DirectionRight) }
            waitFor("2 of 3")
            assertEquals(nothing, sentProgress("volume"))
        }
    }

    @Test
    fun `the slider lets go of its page when it loses the focus while a key is down`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(hasContentDescription("Page 42"))
            compose.onNode(slider).requestFocus()
            compose.onNode(slider).performKeyInput { keyDown(Key.DirectionLeft) }
            assertTrue(sliderPage() > 42)
            compose.onNodeWithContentDescription("Back").requestFocus()
            assertEquals(42, sliderPage())
        }
    }

    @Test
    fun `a book with one or two pages has no slider`() {
        komga.replaceFile("volume", pages = 2)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Zebra")
            tap("Strip")
            waitFor("1 of 1")
            compose.onNode(slider).assertDoesNotExist()
            goBack()
            goBack()
            tap("Manga")
            tap("Volume 1")
            waitFor("1 of 2")
            compose.onNode(slider).assertDoesNotExist()
        }
    }
}
