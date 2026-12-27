package io.github.andr3w7911.hitokoma

import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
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
            waitFor("Read")
            assertEquals(nothing, sentProgress("volume3"))
            assertEquals(true, komga.progress["volume3"]?.completed)
        }
    }

    @Test
    fun `a book that was finished just now stays read when the user reads a part of it again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            slideTo(179)
            waitFor("179 of 180")
            turnPage(from = 179)
            turnBack(from = 180)
            slideTo(100)
            waitFor("100 of 180")
            turnPage(from = 100)
            tap("Back to page 179")
            waitFor("179 of 180")
            assertEquals(listOf("volume2" to 180), sentProgress("volume2"))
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
    fun `a book with one page has no slider`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Zebra")
            tap("Strip")
            waitFor("1 of 1")
            compose.onNode(slider).assertDoesNotExist()
        }
    }
}
