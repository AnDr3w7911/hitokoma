package io.github.andr3w7911.hitokoma

import android.os.Looper
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.net.SocketTimeoutException

/** The tab the app opens at, in the real app. */
class HomeTest : WholeAppTest() {
    private fun below(title: String) = hasAnyAncestor(hasAnyChild(isHeading() and hasText(title)))

    private fun inRow(title: String): SemanticsMatcher = hasClickAction() and below(title)

    /** Both lines below each cover on screen in this row, from the start. */
    private fun row(title: String): List<String> = compose.onAllNodes(inRow(title)).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.Text].joinToString(": ") }

    private fun waitForRow(title: String, vararg covers: String) {
        try {
            waitUntil { row(title) == covers.toList() }
        } catch (_: Throwable) {
            assertEquals(title, covers.toList(), row(title))
        }
    }

    private fun tapInRow(title: String, cover: String) {
        waitFor(inRow(title) and hasText(cover))
        // Only the closest list scrolls, so this takes one step for the row and one for the cover in it.
        compose.onNode(hasScrollAction() and hasAnySibling(isHeading() and hasText(title))).performScrollTo()
        compose.onNode(inRow(title) and hasText(cover)).performScrollTo().performClick()
    }

    private fun goBack() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    @Test
    fun `shows every row that has something in it, and leaves out books the app can't open`() {
        komga.progress["novel"] = FakeKomga.Progress(42)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            waitForRow("Recently added", "Zebra: Strip", "Manga: Volume 3", "Manga: Volume 2")
            waitForRow("Recent series", "Zebra: 1 book", "Manga: 1 of 3 read", "Space / Patrol?: 0 of 3 read")
            waitForRow("Discover", "Zebra: 1 book")
            waitForRow("Recently finished", "Manga: Volume 3")
            compose.onNodeWithText("Continue series").assertDoesNotExist()
            compose.onNode(hasReadBar(42 / 180f) and below("Continue reading")).assertIsDisplayed()
        }
    }

    @Test
    fun `shows the title once for a book that's called the same as its series`() {
        komga.rename("strip", "Zebra")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Recently added", "Zebra: ", "Manga: Volume 3", "Manga: Volume 2")
        }
    }

    @Test
    fun `carries on with manga where the user left it, from right to left`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tapInRow("Continue reading", "Volume 2")
            waitFor("42 of 180")
            waitFor(hasContentDescription("Page 42"))
            compose.onNodeWithContentDescription("Page 42").performTouchInput { swipeRight() }
            waitFor("43 of 180")
            assertEquals(listOf("volume2" to 43), sentProgress("volume2"))
        }
    }

    @Test
    fun `a book the user has just started comes first`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Space / Patrol?")
            tap("Issue 1")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            waitFor("2 of 3")
            repeat(2) { goBack() }
            openTab("Home")
            waitForRow("Continue reading", "Space / Patrol?: Issue 1", "Manga: Volume 2")
            tapInRow("Continue reading", "Volume 2")
            waitFor(hasContentDescription("Page 42"))
            compose.onNodeWithContentDescription("Page 42").performTouchInput { swipeRight() }
            waitFor("43 of 180")
            goBack()
            waitForRow("Continue reading", "Manga: Volume 2", "Space / Patrol?: Issue 1")
            compose.onNode(inRow("Continue reading") and hasText("Volume 2")).assertIsDisplayed()
        }
    }

    @Test
    fun `a book that comes first is on screen in a row that's longer than the screen`() {
        for (id in listOf("volume", "strip", "volume2")) komga.progress[id] = FakeKomga.Progress(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2", "Zebra: Strip", "Manga: Volume 1")
            komga.progress["one"] = FakeKomga.Progress(1)
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitForRow("Continue reading", "Space / Patrol?: Issue 1", "Manga: Volume 2", "Zebra: Strip")
        }
    }

    @Test
    fun `offers the next book of a series once the last one is read`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNode(inRow("Continue reading")).performTouchInput { longClick() }
            tap("Mark as read")
            waitForRow("Continue series", "Manga: Volume 1")
            waitForRow("Recently finished", "Manga: Volume 2", "Manga: Volume 3")
            compose.onNodeWithText("Continue reading").assertDoesNotExist()
            tapInRow("Recently finished", "Volume 3")
            waitFor("1 of 190")
        }
    }

    @Test
    fun `forgets how far a book was read`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNode(inRow("Continue reading")).performTouchInput { longClick() }
            tap("Reset progress")
            waitUntil { row("Continue reading").isEmpty() }
            waitForRow("Continue series", "Manga: Volume 1")
            assertEquals(null, komga.progress["volume2"])
        }
    }

    @Test
    fun `offers the next book that's still there when a file is gone`() {
        komga.progress.remove("volume2")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Continue series", "Manga: Volume 1")
            komga.deleted += "volume"
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitForRow("Continue series", "Manga: Volume 2")
            komga.deleted += "volume2"
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitUntil { row("Continue series").isEmpty() }
        }
    }

    @Test
    fun `shows a book that took long to save, also when the app was just opened`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            komga.readyToSave = CompletableDeferred()
            compose.onNode(inRow("Continue reading")).performTouchInput { longClick() }
            tap("Mark as read")
            compose.waitForIdle()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForRow("Continue reading", "Manga: Volume 2") // It doesn't wait forever.
            komga.readyToSave.complete(Unit)
            waitForRow("Recently finished", "Manga: Volume 2", "Manga: Volume 3")
            assertEquals(emptyList<String>(), row("Continue reading"))
        }
    }

    @Test
    fun `opens the book that was pressed, also when the row changes during the tap`() {
        for (id in listOf("strip", "volume2", "one")) komga.progress[id] = FakeKomga.Progress(1)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Space / Patrol?: Issue 1", "Manga: Volume 2", "Zebra: Strip")
            komga.readyToSave = CompletableDeferred()
            compose.onNode(inRow("Continue reading") and hasText("Issue 1")).performTouchInput { longClick() }
            tap("Mark as read")
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            val book = compose.onNode(inRow("Continue reading") and hasText("Volume 2"))
            val finger = book.fetchSemanticsNode().boundsInRoot.center
            compose.onRoot().performTouchInput { down(finger) }
            komga.readyToSave.complete(Unit)
            for (frame in 1..20) { // Shorter than a long press.
                Thread.sleep(50)
                shadowOf(Looper.getMainLooper()).idle()
                compose.mainClock.advanceTimeByFrame()
                if (row("Continue reading").size == 2) break
            }
            assertEquals(listOf("Manga: Volume 2", "Zebra: Strip"), row("Continue reading"))
            compose.onRoot().performTouchInput { up() }
            compose.mainClock.autoAdvance = true
            waitFor("1 of 180")
        }
    }

    @Test
    fun `reads incognito from Home`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNode(inRow("Continue reading")).performTouchInput { longClick() }
            tap("Read incognito")
            waitFor("42 of 180")
            compose.onNodeWithContentDescription("Incognito").assertIsDisplayed()
        }
    }

    @Test
    fun `opens a series from Home`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tapInRow("Recent series", "Manga")
            tap("Volume 1")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeRight() }
            waitFor("2 of 3")
        }
    }

    @Test
    fun `shows what was read on another device when the user comes back, but keeps what Discover picked`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Discover", "Space / Patrol?: 3 books", "Zebra: 1 book")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.progress["strip"] = FakeKomga.Progress(1, completed = true)
            komga.progress["novel"] = FakeKomga.Progress(312, completed = true) // The app can't open that one.
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitForRow("Recently finished", "Zebra: Strip", "Manga: Volume 3")
            waitForRow("Discover", "Space / Patrol?: 1 of 3 read", "Zebra: 1 book")
            for (row in listOf("Discover", "Recent series")) {
                waitFor(inRow(row) and hasText("Zebra") and hasStateDescription("Read"))
                waitFor(inRow(row) and hasText("Space / Patrol?") and hasStateDescription("Started, 33%"))
            }
            assertEquals(1, komga.randomPicks)
        }
    }

    @Test
    fun `asks about the covers again when the user comes back`() {
        // Each is in one row only, so nothing else asks for it.
        val missing = "/api/v1/books/strip/thumbnail"
        val changed = "/api/v1/series/manga/thumbnail"
        val same = "/api/v1/series/ser/thumbnail"
        komga.progress["novel"] = FakeKomga.Progress(42) // So Discover leaves out that series.
        komga.missingOnce += missing // As when Komga hasn't made it yet.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitUntil { missing in komga.images && changed in komga.sentImages }
            waitUntil { images.memoryCache!!.keys.any { same in it.key } }
            komga.imageVersions += changed to 1
            komga.sentImages.clear()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitUntil { missing in komga.sentImages && changed in komga.sentImages }
            waitUntil { komga.images.count { it == same } == 2 }
            waitABit()
            assertFalse("Only what's new is sent", same in komga.sentImages)
        }
    }

    @Test
    fun `a cover stays on screen while the server is asked about it`() {
        val path = "/api/v1/books/volume2/thumbnail"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun color(): Color {
                val pixels = compose.onNode(inRow("Continue reading")).captureToImage().toPixelMap()
                return pixels[pixels.width / 2, pixels.height / 4]
            }

            komga.slowImages[path] = CompletableDeferred()
            signIn()
            waitUntil { path in komga.images }
            val blank = color()
            komga.slowImages.remove(path)!!.complete(Unit)
            waitUntil { color() != blank }
            waitABit() // It fades in.
            val cover = color()
            komga.images.clear()
            komga.slowImages[path] = CompletableDeferred()
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitUntil { path in komga.images }
            waitABit()
            assertEquals(cover, color())
        }
    }

    @Test
    fun `keeps the rows when Komga can't be reached, and only says so when there are none`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            komga.failure = SocketTimeoutException()
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitABit()
            assertEquals(listOf("Manga: Volume 2"), row("Continue reading"))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor(hasText("Can’t reach the server.", substring = true))
            komga.failure = null
            tap("Try again")
            waitForRow("Continue reading", "Manga: Volume 2")
            waitFor("All libraries") // It has asked for those again too.
        }
    }

    @Test
    fun `one row that can't be loaded doesn't hold up the others`() {
        komga.progress.remove("volume2")
        komga.broken += "/api/v1/books/ondeck"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun comeBack() = scenario.moveToState(Lifecycle.State.STARTED).moveToState(Lifecycle.State.RESUMED)
            signIn()
            waitForRow("Recently finished", "Manga: Volume 3")
            assertEquals(emptyList<String>(), row("Continue series"))
            komga.broken.clear()
            comeBack()
            waitForRow("Continue series", "Manga: Volume 1")
            komga.broken += "/api/v1/books/ondeck"
            komga.progress["one"] = FakeKomga.Progress(1)
            comeBack()
            waitForRow("Continue reading", "Space / Patrol?: Issue 1")
            assertEquals(listOf("Manga: Volume 1"), row("Continue series"))
        }
    }

    @Test
    fun `doesn't say there's nothing to read if a row couldn't be loaded`() {
        komga.deleted += listOf("one", "two", "novel", "volume", "volume2", "volume3", "strip", "ser", "manga", "zebra")
        komga.broken += "/api/v1/books/ondeck"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitFor(hasText("Komga had a problem", substring = true))
        }
    }

    @Test
    fun `rows are as high with a short title as with a long one, also with large text`() {
        for (scale in listOf(1f, 1.15f, 1.3f, 1.5f, 2f)) {
            RuntimeEnvironment.setFontScale(scale)
            ActivityScenario.launch(MainActivity::class.java).use {
                if (scale == 1f) signIn()
                waitForRow("Recently finished", "Manga: Volume 3")
                waitUntil { row("Discover").isNotEmpty() }
                val heights = listOf("Recently finished", "Discover").map { title ->
                    val list = compose.onNode(hasScrollAction() and hasAnySibling(isHeading() and hasText(title)))
                    list.fetchSemanticsNode().size.height
                }
                assertEquals("With text at $scale", heights.first(), heights.last())
            }
        }
    }

    @Test
    fun `says so when there's nothing to read, and looks again`() {
        val everything = listOf("one", "two", "novel", "volume", "volume2", "volume3", "strip", "ser", "manga", "zebra")
        komga.deleted += everything
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitFor("There’s nothing to read here yet.")
            komga.failure = SocketTimeoutException()
            tap("Try again")
            waitFor(hasText("Can’t reach the server.", substring = true))
            komga.failure = null
            tap("Try again")
            waitFor("There’s nothing to read here yet.")
            komga.deleted -= everything.toSet()
            tap("Try again")
            waitForRow("Continue reading", "Manga: Volume 2")
            waitForRow("Discover", "Space / Patrol?: 3 books", "Zebra: 1 book")
        }
    }

    @Test
    fun `every row has only what's in the picked library, whichever tab it was picked on`() {
        komga.moveSeries("manga", libraryId = "usb")
        komga.fillLibrary("usb", count = 1)
        komga.progress.remove("volume2")
        komga.progress["strip"] = FakeKomga.Progress(0)
        fun assertOnlyFromUsb() {
            waitForRow("Recently added", "Series 1: Book 1", "Manga: Volume 3", "Manga: Volume 2")
            waitForRow("Continue reading")
            waitForRow("Continue series", "Manga: Volume 1")
            waitForRow("Recent series", "Series 1: 1 book", "Manga: 1 of 3 read")
            waitForRow("Discover", "Series 1: 1 book")
            waitForRow("Recently finished", "Manga: Volume 3")
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Zebra: Strip")
            waitForRow("Continue series", "Manga: Volume 1")
            waitForRow("Discover", "Space / Patrol?: 3 books", "Series 1: 1 book")
            tap("All libraries")
            tap("USB stick")
            assertOnlyFromUsb()
            openTab("Series")
            waitFor("Series 1")
            compose.onNodeWithText("Zebra").assertDoesNotExist()
            tap("USB stick")
            tap("Comics")
            waitFor("Zebra")
            openTab("Home")
            waitForRow("Recently added", "Zebra: Strip", "Space / Patrol?: Issue 1")
            waitForRow("Continue reading", "Zebra: Strip")
            waitForRow("Continue series")
            waitForRow("Recent series", "Zebra: 0 of 1 read", "Space / Patrol?: 3 books")
            waitForRow("Discover", "Space / Patrol?: 3 books")
            waitForRow("Recently finished")
            tap("Comics")
            tap("USB stick")
            assertOnlyFromUsb()
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            assertOnlyFromUsb()
            waitFor("USB stick")
        }
    }

    @Test
    fun `Discover has new picks once the user picks a library, also the same one`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Discover", "Space / Patrol?: 3 books", "Zebra: 1 book")
            assertEquals(1, komga.randomPicks)
            tap("All libraries")
            tap("Comics")
            waitForRow("Discover", "Space / Patrol?: 3 books", "Zebra: 1 book")
            assertEquals(2, komga.randomPicks)
            tap("Comics")
            tap("Comics")
            waitForRow("Discover", "Space / Patrol?: 3 books", "Zebra: 1 book")
            assertEquals(3, komga.randomPicks)
        }
    }

    @Test
    fun `never shows rows of the library before, also when they arrive late`() {
        komga.moveSeries("zebra", libraryId = "usb")
        val late = CompletableDeferred<Unit>()
        komga.readyToListRecent = late
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitUntil { komga.recentAsked == 1 }
            var next = CompletableDeferred<Unit>()
            komga.readyToListRecent = next
            tap("All libraries")
            tap("USB stick")
            waitUntil { komga.recentAsked == 2 }
            late.complete(Unit)
            waitABit()
            assertEquals(emptyList<String>(), row("Recent series"))
            next.complete(Unit)
            waitForRow("Recent series", "Zebra: 1 book")

            next = CompletableDeferred()
            komga.readyToListRecent = next
            tap("USB stick")
            tap("Comics")
            waitUntil { komga.recentAsked == 3 }
            assertEquals(emptyList<String>(), row("Recent series"))
            next.complete(Unit)
            waitForRow("Recent series", "Manga: 1 of 3 read", "Space / Patrol?: 3 books")
        }
    }

    @Test
    fun `shows the rows of the picked library without waiting for its name`() {
        komga.moveSeries("zebra", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("All libraries")
            tap("USB stick")
            waitForRow("Recent series", "Zebra: 1 book")
        }
        komga.readyToList = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForRow("Recent series", "Zebra: 1 book")
            compose.onNodeWithText("USB stick").assertDoesNotExist()
            komga.readyToList.complete(Unit)
            waitFor("USB stick")
        }
    }

    @Test
    fun `shows the rows if the libraries can't be loaded, and asks for those again when the user comes back`() {
        komga.broken += "/api/v1/libraries"
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNodeWithText("All libraries").assertDoesNotExist()
            komga.broken.clear()
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("All libraries")
            assertEquals(listOf("Manga: Volume 2"), row("Continue reading"))
        }
    }

    @Test
    fun `shows the rows if the app was closed on the list of libraries, and keeps them once that's there`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            tap("All libraries")
            waitFor("USB stick")
            scenario.savedState()
        }
        komga.readyToList = CompletableDeferred()
        restoreApp(state) {
            waitForRow("Continue reading", "Manga: Volume 2")
            komga.readyToList.complete(Unit)
            waitFor("All libraries")
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNodeWithText("USB stick").assertDoesNotExist()
        }
    }

    @Test
    fun `asks for the libraries again if that failed while the user was away`() {
        val asked = CompletableDeferred<Unit>()
        komga.readyToList = asked
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.readyToList = CompletableDeferred(Unit)
            asked.completeExceptionally(SocketTimeoutException())
            waitABit()
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("All libraries")
        }
    }

    @Test
    fun `asks for the libraries again if the first request still hangs when the user comes back`() {
        val asked = CompletableDeferred<Unit>()
        komga.readyToList = asked
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.readyToList = CompletableDeferred(Unit)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitABit()
            asked.completeExceptionally(SocketTimeoutException())
            waitFor("All libraries")
        }
    }

    @Test
    fun `tapping a cover and the title at once doesn't open the list of libraries behind the book`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            waitFor("All libraries")
            compose.mainClock.autoAdvance = false
            compose.onNode(inRow("Continue reading")).performClick()
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithText("All libraries").performClick()
            compose.mainClock.autoAdvance = true
            waitFor("42 of 180")
            goBack()
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNodeWithText("USB stick").assertDoesNotExist()
        }
    }

    @Test
    fun `shows all libraries when the picked one goes while the app is open`() {
        komga.moveSeries("zebra", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            tap("All libraries")
            tap("Comics")
            waitForRow("Recent series", "Manga: 1 of 3 read", "Space / Patrol?: 3 books")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.libraries.remove("lib")
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("All libraries")
            waitForRow("Recent series", "Zebra: 1 book")
        }
    }

    @Test
    fun `starts at the top after a library was picked on another tab`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("All libraries")
            tap("Comics")
            waitForRow("Recently finished", "Manga: Volume 3")
            compose.onNode(isHeading() and hasText("Recently finished")).performScrollTo()
            compose.onNode(isHeading() and hasText("Continue reading")).assertIsNotDisplayed()
            openTab("Series")
            tap("Comics")
            tap("Comics")
            openTab("Home")
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNode(isHeading() and hasText("Continue reading")).assertIsDisplayed()
        }
    }

    @Test
    fun `shows all libraries when the picked one is gone, while the other tabs ask for another`() {
        komga.moveSeries("zebra", libraryId = "usb")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("All libraries")
            tap("Comics")
            waitForRow("Recent series", "Manga: 1 of 3 read", "Space / Patrol?: 3 books")
        }
        komga.libraries.remove("lib")
        komga.readyToList = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("There’s nothing to read here yet.")
            komga.readyToList.complete(Unit)
            waitForRow("Recent series", "Zebra: 1 book")
            waitFor("All libraries")
            openTab("Series")
            waitFor("Libraries")
        }
    }

    @Test
    fun `says so if the user can't see any library, until they can`() {
        komga.libraries.clear()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitFor("This user can’t see any libraries.")
            compose.onNodeWithText("All libraries").assert(hasClickAction().not())
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.libraries["lib"] = "Comics"
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitForRow("Continue reading", "Manga: Volume 2")
        }
    }

    @Test
    fun `tries again for the libraries also while an older request hangs`() {
        komga.libraries.clear()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitFor("This user can’t see any libraries.")
            waitABit()
            komga.readyToList = CompletableDeferred()
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitABit()
            komga.readyToList = CompletableDeferred(Unit)
            komga.libraries["lib"] = "Comics"
            tap("Try again")
            waitForRow("Continue reading", "Manga: Volume 2")
        }
    }

    @Test
    fun `going back closes the list of libraries on Home`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            waitForRow("Continue reading", "Manga: Volume 2")
            tap("All libraries")
            waitFor("USB stick")
            compose.onNodeWithText("All libraries").assertIsSelected()
            compose.waitForIdle()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitForRow("Continue reading", "Manga: Volume 2")
            compose.onNodeWithText("USB stick").assertDoesNotExist()
        }
    }

    @Test
    fun `going back from the libraries leads to Home first`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openTab("Series")
            waitFor("USB stick")
            scenario.recreate()
            waitFor("USB stick")
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitForRow("Continue reading", "Manga: Volume 2")
            waitFor(hasText("Home") and isSelectable())
        }
    }
}
