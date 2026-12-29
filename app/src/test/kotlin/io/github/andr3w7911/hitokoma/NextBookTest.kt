package io.github.andr3w7911.hitokoma

import android.app.Application
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.view.KeyEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.withKeyDown
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.andr3w7911.hitokoma.data.komga.LocalNetworkException
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.PageBox
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.GlobalContext
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.abs

/** Goes on to the next book at the end of one. The volumes of the manga get fewer pages, and none was started. */
class NextBookTest : WholeAppTest() {
    @Before
    fun shortenManga() {
        komga.progress.clear()
        komga.replaceFile("volume2", pages = 2)
        komga.replaceFile("volume3", pages = 1)
    }

    private fun touch(gesture: TouchInjectionScope.() -> Unit) {
        compose.waitForIdle()
        compose.onRoot().performTouchInput(gesture)
        compose.waitForIdle()
    }

    /** Goes on in manga, which is read from right to left. */
    private fun goOn() = touch { swipeRight(startX = 40f, endX = right - 40f) }
    private fun turnBack() = touch { swipeLeft(startX = right - 40f, endX = 40f) }

    /** The page's number is in the title bar. */
    private fun waitForPage(page: Int, of: Int) {
        waitFor("$page of $of")
        waitFor(hasContentDescription("Page $page"))
        waitUntil { abs(boundsOf(page).center.x - 180f) < 1f }
    }

    private fun isShown(text: String): Boolean =
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().any { it.boundsInRoot.run { left >= 0f && right <= 360f && width > 0f } }

    private fun waitForEnd(of: String) = waitUntil { isShown("You’ve finished $of") }

    private fun readMangaToTheEnd() {
        openManga("Volume 1")
        for (page in 1..3) {
            waitForPage(page, of = 3)
            goOn()
        }
        waitForEnd(of = "Volume 1")
    }

    private fun goBack() {
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun ActivityScenario<MainActivity>.goBack() = onActivity { it.onBackPressedDispatcher.onBackPressed() }

    private fun waitForListOfManga() {
        waitFor("Manga")
        waitFor("Volume 1")
        compose.onNodeWithText("Volume 3").assertIsDisplayed()
        compose.onNodeWithContentDescription("Guided view").assertDoesNotExist()
    }

    private fun read(page: Int) = FakeKomga.Progress(page, completed = true)

    @Test
    fun `reads all of a series, and going back leads to where the first book was opened`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            readMangaToTheEnd()
            waitFor("Next in Manga")
            assertEquals("volume" to 3, sentProgress("volume").last())
            tap("Read")
            waitForPage(1, of = 2)
            goOn()
            waitForPage(2, of = 2)
            goOn()
            waitForEnd(of = "Volume 2")
            goOn()
            waitForPage(1, of = 1)
            goOn()
            waitForEnd(of = "Volume 3")
            waitFor("That was the last book in Manga")
            goOn()
            assertTrue(isShown("You’ve finished Volume 3"))
            assertEquals("volume3" to 1, sentProgress("volume3").last())
            assertEquals(mapOf("volume" to read(3), "volume2" to read(2), "volume3" to read(1)), komga.progress.toMap())
            tap("Close book")
            waitForListOfManga()
        }
    }

    @Test
    fun `the end isn't a page, and turning back leads to the last one`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            readMangaToTheEnd()
            compose.onNodeWithText("3 of 3").assertIsDisplayed()
            compose.onNodeWithContentDescription("All pages").performClick()
            waitFor(hasContentDescription("Page 3") and hasText("3"))
            compose.onNodeWithContentDescription("Page 4").assertDoesNotExist()
            compose.onNodeWithContentDescription("Page 3").performClick()
            waitForPage(3, of = 3)
            goOn()
            waitForEnd(of = "Volume 1")
            turnBack()
            waitForPage(3, of = 3)
            assertEquals("volume" to 3, sentProgress("volume").last())
        }
    }

    @Test
    fun `a book read from left to right goes on the other way, and a tap on the end hides the title`() {
        komga.replaceFile("two", pages = 0)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            for (page in 1..3) {
                waitForPage(page, of = 3)
                turnBack() // To the left.
            }
            waitForEnd(of = "Issue 1")
            waitFor("That was the last book in Space / Patrol?") // The app can't open the other two.
            touch { click(Offset(20f, centerY)) }
            compose.onNodeWithContentDescription("Back").assertDoesNotExist()
            touch { click(Offset(20f, centerY)) }
            compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        }
    }

    @Test
    fun `the next book isn't started until the user turns a page in it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            readMangaToTheEnd()
            goOn()
            waitForPage(1, of = 2)
            waitABit()
            goBack()
            waitForListOfManga()
            sentProgress("volume")
            assertEquals(emptyList<Any>(), sentProgress("volume2").filter { it.first == "volume2" })
            assertEquals(mapOf("volume" to read(3)), komga.progress.toMap())
        }
    }

    @Test
    fun `a swipe that isn't across the screen doesn't go on, nor one that Android takes over`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            readMangaToTheEnd()
            waitFor("Next in Manga")
            touch { swipeUp(startY = 640f, endY = 400f) }
            touch {
                down(centerLeft)
                repeat(5) { moveBy(Offset(20f, 0f)) }
                cancel()
            }
            touch {
                down(centerLeft)
                moveBy(Offset(15f, 40f))
                up()
            }
            waitABit()
            assertTrue(isShown("You’ve finished Volume 1"))
            compose.onNodeWithText("3 of 3").assertIsDisplayed()
        }
    }

    @Test
    fun `reading incognito goes on incognito, and saves nothing`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 1", "Read incognito")
            for (page in 1..3) {
                waitForPage(page, of = 3)
                goOn()
            }
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            goOn()
            waitForPage(1, of = 2)
            compose.onNodeWithContentDescription("Incognito").assertIsDisplayed()
            goOn()
            waitForPage(2, of = 2)
            goOn()
            waitForEnd(of = "Volume 2")
            goBack()
            waitForListOfManga()
            sentProgress("volume")
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `skips a deleted book, but not one with the same number`() {
        komga.deleted += "volume2"
        komga.numbers["volume3"] = 1f
        ActivityScenario.launch(MainActivity::class.java).use {
            readMangaToTheEnd()
            waitFor("Volume 3")
            goOn()
            waitForPage(1, of = 1)
        }
    }

    @Test
    fun `a book that's gone by the time it's opened says so, and going back still leads to the list`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            readMangaToTheEnd()
            waitFor("Next in Manga")
            komga.broken += "/api/v1/books/volume2"
            goOn()
            waitFor("Komga had a problem (error 500).")
            goBack()
            waitForListOfManga()
        }
    }

    @Test
    fun `says why the next book can't be found, and going on tries again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            goOn()
            waitForPage(2, of = 3)
            assertEquals("volume" to 2, sentProgress("volume").last())
            komga.failure = IOException("offline")
            goOn()
            goOn()
            waitForEnd(of = "Volume 1")
            waitFor("Can’t reach the server. Check the address and your connection.")
            compose.onNodeWithText("Close book").assertIsDisplayed()
            compose.onNodeWithText("Try again").performClick()
            waitFor("Can’t reach the server. Check the address and your connection.")
            sentProgress("volume")
            assertEquals(FakeKomga.Progress(2), komga.progress["volume"])
            komga.failure = null
            goOn()
            waitFor("Next in Manga")
            goOn()
            waitForPage(1, of = 2)
            sentProgress("volume")
            assertEquals("The last page is sent again", read(3), komga.progress["volume"])
        }
    }

    @Test
    fun `looks again at the end if the next book couldn't be found on the last page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            goOn()
            waitForPage(2, of = 3)
            komga.broken += "/api/v1/books/list"
            goOn()
            waitForPage(3, of = 3)
            waitFor("Try again")
            komga.broken.clear()
            goOn()
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
        }
    }

    @Test
    fun `offers to allow access if Android blocks the network at home`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            goOn()
            waitForPage(2, of = 3)
            komga.failure = LocalNetworkException(IOException("blocked"))
            repeat(2) { goOn() }
            waitForEnd(of = "Volume 1")
            waitFor("Allow access")
            compose.onNodeWithText("Try again").assertDoesNotExist()
            compose.onNodeWithText("Close book").assertIsDisplayed()
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(LOCAL_NETWORK_PERMISSION)
            komga.failure = null
            tap("Allow access")
            waitFor("Next in Manga")
        }
    }

    @Test
    fun `finds a next book that Komga only got after the user finished this one`() {
        komga.deleted += listOf("volume2", "volume3")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            readMangaToTheEnd()
            waitFor("That was the last book in Manga")
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.deleted.clear()
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("Next in Manga")
            goOn()
            waitForPage(1, of = 2)
        }
    }

    @Test
    fun `going on waits until the next book is found`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            komga.readyToListBooks = CompletableDeferred()
            repeat(3) { goOn() }
            waitForEnd(of = "Volume 1")
            goOn()
            assertTrue(isShown("You’ve finished Volume 1"))
            komga.readyToListBooks.complete(Unit)
            waitFor("Next in Manga")
        }
    }

    private fun openReadList(name: String) {
        signIn()
        openTab("Read lists")
        tap("Comics")
        tap(name)
    }

    /** In a read list, a cover has the title of the series first, and that of the book in the text below it. */
    private fun tapInList(book: String) {
        waitFor(hasText(book, substring = true))
        compose.onNodeWithText(book, substring = true).performClick()
    }

    @Test
    fun `a book opened from a read list goes on in that list`() {
        komga.readLists["Crossover"] = listOf("volume3", "two", "novel", "strip", "volume")
        ActivityScenario.launch(MainActivity::class.java).use {
            openReadList("Crossover")
            tapInList("Volume 3")
            waitForPage(1, of = 1)
            goOn()
            waitForEnd(of = "Volume 3")
            waitFor("Next in Crossover")
            waitFor("Zebra")
            goOn()
            waitForPage(1, of = 1)
            turnBack() // This book isn't manga.
            waitForEnd(of = "Strip")
            turnBack()
            for (page in 1..3) {
                waitForPage(page, of = 3)
                goOn()
            }
            waitForEnd(of = "Volume 1")
            waitFor("That was the last book in Crossover")
            assertEquals("volume" to 3, sentProgress("volume").last())
            assertEquals(mapOf("volume" to read(3), "strip" to read(1), "volume3" to read(1)), komga.progress.toMap())
            tap("Close book")
            waitFor("Crossover")
            waitFor(hasText("Strip", substring = true))
        }
    }

    @Test
    fun `goes on in the series if the book isn't in the read list any more, or the list is gone`() {
        komga.readLists["Crossover"] = listOf("volume", "strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            openReadList("Crossover")
            tapInList("Volume 1")
            waitForPage(1, of = 3)
            komga.readLists["Crossover"] = listOf("strip")
            repeat(3) { goOn() }
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            goBack()
            tapInList("Volume 1")
            waitForPage(1, of = 3)
            komga.readLists.clear()
            repeat(3) { goOn() }
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
        }
    }

    private val places get() = GlobalContext.get().get<ReadingPlaces>()

    /** The read list that's remembered for each book of the manga. */
    private fun rememberedLists() = runBlocking { listOf("volume", "volume2", "volume3").map { places.findReadList(it) } }

    /** In this row, a cover has the title of the series first too. */
    private fun findOnHome(book: String, row: String = "Continue reading"): SemanticsNodeInteraction {
        val cover = hasClickAction() and hasText(book) and hasAnyAncestor(hasAnyChild(isHeading() and hasText(row)))
        waitFor(cover)
        // Only the closest list scrolls, so this takes one step for the row and one for the cover in it.
        compose.onNode(hasScrollAction() and hasAnySibling(isHeading() and hasText(row))).performScrollTo()
        return compose.onNode(cover).performScrollTo()
    }

    private fun turnPages(from: Int, of: Int) {
        for (page in from..of) {
            waitForPage(page, of)
            goOn()
        }
    }

    @Test
    fun `a book opened from Home goes on in the read list it was opened from before`() {
        komga.replaceFile("volume2", pages = 3)
        komga.readLists["Crossover"] = listOf("volume", "volume2", "strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            openReadList("Crossover")
            tapInList("Volume 1")
            waitForPage(1, of = 3)
            goOn()
            waitForPage(2, of = 3)
            repeat(2) { goBack() }
            openTab("Home")
            findOnHome("Volume 1").performClick()
            turnPages(from = 2, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Crossover")
            assertEquals(listOf("Crossover", null, null), rememberedLists())
            goOn()
            waitForPage(1, of = 3)
            assertEquals("For the finished book too", listOf("Crossover", "Crossover", null), rememberedLists())
            goOn()
            waitForPage(2, of = 3)
            goBack()
            findOnHome("Volume 2").performClick()
            turnPages(from = 2, of = 3)
            waitForEnd(of = "Volume 2")
            waitFor("Next in Crossover")
            waitFor("Zebra")
        }
    }

    @Test
    fun `a book opened from its series goes on there from then on, and so does the next one`() {
        komga.readLists["Crossover"] = listOf("volume", "volume2", "strip")
        for (book in listOf("volume", "volume2", "volume3")) places.saveReadList(book, "Crossover")
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            assertEquals(listOf(null, "Crossover", "Crossover"), rememberedLists())
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            goOn()
            turnPages(from = 1, of = 2)
            waitForEnd(of = "Volume 2")
            waitFor("Next in Manga")
            assertEquals(listOf(null, null, "Crossover"), rememberedLists())
        }
    }

    @Test
    fun `reading incognito from a read list isn't remembered`() {
        komga.readLists["Crossover"] = listOf("volume", "volume2", "strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            openReadList("Crossover")
            waitFor(hasText("Volume 1", substring = true))
            compose.onNodeWithText("Volume 1", substring = true).performTouchInput { longClick() }
            tap("Read incognito")
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Crossover")
            goOn()
            waitForPage(1, of = 2)
            assertEquals(listOf(null, null, null), rememberedLists())
        }
    }

    @Test
    fun `reading incognito goes on in the read list that's remembered, and doesn't change that`() {
        komga.readLists["Crossover"] = listOf("volume", "volume2", "strip")
        komga.progress["volume"] = FakeKomga.Progress(2)
        places.saveReadList("volume", "Crossover")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            findOnHome("Volume 1").performTouchInput { longClick() }
            tap("Read incognito")
            turnPages(from = 2, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Crossover")
            goOn()
            waitForPage(1, of = 2)
            assertEquals(listOf("Crossover", null, null), rememberedLists())
            goBack()
            openComics()
            tap("Manga")
            holdAndTap("Volume 1", "Read incognito")
            turnPages(from = 2, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            assertEquals(listOf("Crossover", null, null), rememberedLists())
        }
    }

    @Test
    fun `forgets a read list that the book isn't in any more, but not one that can't be loaded`() {
        komga.readLists["Crossover"] = listOf("strip")
        komga.progress["volume"] = FakeKomga.Progress(2)
        places.saveReadList("volume", "Crossover")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            findOnHome("Volume 1").performClick()
            waitForPage(2, of = 3)
            waitFor(hasContentDescription("Page 3"))
            komga.failure = IOException()
            turnPages(from = 2, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Try again")
            assertEquals(listOf("Crossover", null, null), rememberedLists())
            komga.failure = null
            tap("Try again")
            waitFor("Next in Manga")
            assertEquals(listOf(null, null, null), rememberedLists())
        }
    }

    @Test
    fun `keeps the read list if the server can't find anything for a while`() {
        komga.readLists["Crossover"] = listOf("volume", "strip")
        komga.progress["volume"] = FakeKomga.Progress(2)
        places.saveReadList("volume", "Crossover")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            findOnHome("Volume 1").performClick()
            waitForPage(2, of = 3)
            waitFor(hasContentDescription("Page 3"))
            komga.isKomga = false
            turnPages(from = 2, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Try again")
            assertEquals(listOf("Crossover", null, null), rememberedLists())
            komga.isKomga = true
            tap("Try again")
            waitFor("Next in Crossover")
        }
    }

    @Test
    fun `keeps the read list if the server is only ready after the first request`() {
        komga.readLists["Crossover"] = listOf("volume", "strip")
        komga.progress["volume"] = FakeKomga.Progress(1)
        places.saveReadList("volume", "Crossover")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            findOnHome("Volume 1").performClick()
            waitForPage(1, of = 3)
            waitFor(hasContentDescription("Page 2"))
            komga.lookupsUntilReady.set(1)
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Crossover")
            assertEquals("It was needed", 0, komga.lookupsUntilReady.get())
            assertEquals(listOf("Crossover", null, null), rememberedLists())
        }
    }

    @Test
    fun `keeps a read list that seems to be gone until the next book in the series is found`() {
        komga.progress["volume"] = FakeKomga.Progress(1)
        places.saveReadList("volume", "Crossover")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            findOnHome("Volume 1").performClick()
            waitForPage(1, of = 3)
            waitFor(hasContentDescription("Page 2"))
            komga.broken += "/api/v1/books/list" // As when the server stops right after it was asked for the read list.
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Try again")
            assertEquals(listOf("Crossover", null, null), rememberedLists())
            komga.broken.clear()
            komga.readLists["Crossover"] = listOf("volume", "strip")
            tap("Try again")
            waitFor("Next in Crossover")
        }
    }

    @Test
    fun `reading incognito doesn't forget a read list that's gone`() {
        komga.progress["volume"] = FakeKomga.Progress(2)
        places.saveReadList("volume", "Crossover")
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            findOnHome("Volume 1").performTouchInput { longClick() }
            tap("Read incognito")
            turnPages(from = 2, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            assertEquals(listOf("Crossover", null, null), rememberedLists())
        }
    }

    @Test
    fun `a book that's closed at its end still goes on in the read list later`() {
        komga.readLists["Crossover"] = listOf("volume", "strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            openReadList("Crossover")
            tapInList("Volume 1")
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            assertEquals("volume" to 3, sentProgress("volume").last())
            repeat(2) { goBack() }
            openTab("Home")
            findOnHome("Volume 1", row = "Recently finished").performClick()
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Crossover")
        }
    }

    @Test
    fun `a finished book still goes on in the read list after the next one was closed without reading it`() {
        komga.readLists["Crossover"] = listOf("volume", "strip")
        komga.replaceFile("strip", pages = 2)
        ActivityScenario.launch(MainActivity::class.java).use {
            openReadList("Crossover")
            tapInList("Volume 1")
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Crossover")
            goOn()
            waitForPage(1, of = 2)
            repeat(2) { goBack() }
            openTab("Home")
            findOnHome("Volume 1", row = "Recently finished").performClick()
            turnPages(from = 1, of = 3)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Crossover")
        }
    }

    @Test
    fun `Android can restore the app at the end and in the next book`() {
        val atTheEnd = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            readMangaToTheEnd()
            scenario.savedState()
        }
        var inNextBook = atTheEnd
        restoreApp(atTheEnd) { activity ->
            waitForEnd(of = "Volume 1")
            turnBack()
            waitForPage(3, of = 3)
            assertEquals("volume" to 3, sentProgress("volume").last())
            goOn()
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            goOn()
            waitForPage(1, of = 2)
            goOn()
            waitForPage(2, of = 2)
            inNextBook = savedState(activity)
        }
        restoreApp(inNextBook) {
            waitForPage(2, of = 2)
            goBack()
            waitForListOfManga()
        }
    }

    @Test
    fun `a book that got one page shorter before Android restored the app isn't at its end`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 1")
            waitForPage(1, of = 3)
            goOn()
            waitForPage(2, of = 3)
            goOn()
            waitForPage(3, of = 3)
            sentProgress("volume")
            scenario.savedState()
        }
        komga.progress["volume"] = FakeKomga.Progress(1)
        komga.replaceFile("volume", pages = 2)
        restoreApp(state) {
            waitForPage(2, of = 2)
            waitABit()
            sentProgress("volume")
            assertEquals(FakeKomga.Progress(1).page, komga.progress["volume"]?.page)
        }
    }

    @Test
    fun `going on from a last page the user only went to look at finishes the book, until they go back`() {
        komga.replaceFile("volume", pages = 20)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 20)
            goOn()
            waitForPage(2, of = 20)
            slideTo(20)
            waitForPage(20, of = 20)
            assertEquals(listOf("volume" to 2), sentProgress("volume"))
            goOn()
            waitForEnd(of = "Volume 1")
            assertEquals("volume" to 20, sentProgress("volume").last())
            tap("Back to page 2")
            waitForPage(2, of = 20)
            assertEquals("volume" to 2, sentProgress("volume").last())
            slideTo(10)
            waitForPage(10, of = 20)
        }
    }

    @Test
    fun `leaving while the end moves into place finishes the book too, after only looking at the last page`() {
        komga.replaceFile("volume", pages = 20)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 1")
            waitForPage(1, of = 20)
            slideTo(20)
            waitForPage(20, of = 20)
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { swipeRight(startX = 40f, endX = right - 40f, durationMillis = 100) }
            compose.mainClock.advanceTimeBy(32)
            scenario.goBack()
            compose.mainClock.autoAdvance = true
            waitForListOfManga()
            assertEquals("volume" to 20, sentProgress("volume").lastOrNull())
        }
    }

    @Test
    fun `the title and the slider don't cover the end on a phone that's held sideways`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            readMangaToTheEnd()
            RuntimeEnvironment.setQualifiers("w740dp-h360dp-land")
            scenario.recreate()
            waitFor("Next in Manga")
            fun boundsOf(what: SemanticsMatcher) = compose.onNode(what, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            waitUntil { boundsOf(hasText("You’ve finished Volume 1")).height > 0f }
            assertTrue(boundsOf(hasText("You’ve finished Volume 1")).top >= boundsOf(hasContentDescription("Back")).bottom)
            repeat(2) { touch { swipe(Offset(60f, 260f), Offset(60f, 80f)) } } // Beside the cover works too.
            val button = boundsOf(hasText("Read"))
            assertTrue(button.height > 0f && button.bottom <= compose.onNode(slider).fetchSemanticsNode().boundsInRoot.top)
            touch { click(button.center) }
            waitFor("1 of 2")
        }
    }

    private val top = PageBox(0.05f, 0.05f, 0.95f, 0.45f, score = 1f)
    private val bottom = PageBox(0.05f, 0.5f, 0.95f, 0.95f, score = 1f)

    /** Every page has two panels, one above the other. */
    private fun findPanels() {
        val page = Bitmap.createBitmap(720, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        komga.pageImage = ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        replaceDetector { Detection.Found(listOf(top, bottom), emptyList()) }
    }

    /** In guided view. The panel is in the middle, and much larger than on a page that's shown whole. */
    private fun waitForPanel(page: Int, panel: PageBox) {
        waitFor(hasContentDescription("Page $page"))
        waitUntil {
            val box = boundsOf(page)
            val height = box.width / 720 * 1080
            val middle = box.center.y + ((panel.top + panel.bottom) / 2 - 0.5f) * height
            box.width > 380f && box.center.x in 170f..190f && middle in 340f..400f
        }
    }

    private fun tapLeft() = touch { click(Offset(20f, centerY)) }
    private fun tapRight() = touch { click(Offset(right - 20f, centerY)) }

    private fun assertNoTitle() = compose.onNodeWithContentDescription("Back").assertDoesNotExist()

    @Test
    fun `guided view goes on from the last panel to the first one of the next book`() {
        findPanels()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 1")
            waitFor(hasContentDescription("Guided view"))
            compose.onNodeWithContentDescription("Guided view").performClick()
            for (page in 1..3) for (panel in listOf(top, bottom)) {
                waitForPanel(page, panel)
                tapLeft()
            }
            waitForEnd(of = "Volume 1")
            tapRight()
            waitForPanel(3, bottom)
            compose.onNodeWithContentDescription("Turn the screen").performClick()
            goOn()
            waitForEnd(of = "Volume 1")
            assertNoTitle()
            waitFor("Next in Manga")
            tapLeft()
            waitForPanel(1, top)
            assertNoTitle()
            scenario.onActivity {
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, it.requestedOrientation)
            }
            assertEquals("volume" to 3, sentProgress("volume").last())
            tapLeft()
            waitForPanel(1, bottom)
            tapLeft()
            waitForPanel(2, top)
            assertEquals("volume2" to 2, sentProgress("volume2").last())
        }
    }

    /** Reads the only page of the first volume, up to its last panel. */
    private fun readOnePageInGuidedView() {
        findPanels()
        komga.replaceFile("volume", pages = 1)
        openManga("Volume 1")
        waitFor(hasContentDescription("Guided view"))
        compose.onNodeWithContentDescription("Guided view").performClick()
        waitForPanel(1, top)
        tapLeft()
        waitForPanel(1, bottom)
        waitFor("Next in Manga")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a screen reader gets to the end and back, and with the title there the next book opens with it too`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            readOnePageInGuidedView()
            compose.onNodeWithContentDescription("Page 1").performCustomAccessibilityActionWithLabel("Next panel")
            waitForEnd(of = "Volume 1")
            compose.onNodeWithText("You’ve finished Volume 1").performCustomAccessibilityActionWithLabel("Previous panel")
            waitForPanel(1, bottom)
            tapLeft()
            waitForEnd(of = "Volume 1")
            touch { click(Offset(centerX, 100f)) }
            waitFor("1 of 1")
            waitFor(SemanticsMatcher("hides the title") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Hide the title and progress" })
            goOn()
            waitForPage(1, of = 2)
            assertTrue("It's shown whole", boundsOf(1).width < 361f)
        }
    }

    @Test
    fun `swiping on from the end forgets the panel the book was left at`() {
        findPanels()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 1")
            waitFor(hasContentDescription("Guided view"))
            compose.onNodeWithContentDescription("Guided view").performClick()
            waitForPanel(1, top)
            tapLeft()
            waitForPanel(1, bottom)
            scenario.goBack()
            waitForListOfManga()
            tap("Volume 1")
            waitForPanel(1, bottom)
            tapLeft()
            for (page in 2..3) for (panel in listOf(top, bottom)) {
                waitForPanel(page, panel)
                tapLeft()
            }
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            goOn()
            waitForPanel(1, top)
            assertEquals("volume" to 3, sentProgress("volume").last())
            scenario.goBack()
            waitForListOfManga()
            komga.progress.remove("volume") // As if it was marked as unread on another device.
            tap("Volume 1")
            waitForPage(1, of = 3)
        }
    }

    @Test
    fun `the clock is still light on black after going on in guided view`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            readOnePageInGuidedView()
            tapLeft()
            waitForEnd(of = "Volume 1")
            compose.mainClock.autoAdvance = false
            compose.onRoot().performTouchInput { click(Offset(20f, centerY)) }
            repeat(12) { // The next book is there before the last one has faded out.
                Thread.sleep(20)
                compose.waitForIdle()
                compose.mainClock.advanceTimeByFrame()
            }
            compose.mainClock.autoAdvance = true
            waitForPanel(1, top)
            waitABit()
            scenario.onActivity {
                assertFalse(WindowCompat.getInsetsController(it.window, it.window.decorView).isAppearanceLightStatusBars)
            }
        }
    }

    @Test
    fun `a flick right after a tap that goes back isn't a tap on the end or the next book`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            readOnePageInGuidedView()
            for (y in listOf(100f, 350f)) { // Above everything, and on the cover.
                tapLeft()
                waitForEnd(of = "Volume 1")
                compose.mainClock.autoAdvance = false
                compose.onRoot().performTouchInput {
                    down(Offset(right - 20f, centerY))
                    up()
                    down(Offset(200f, y))
                    repeat(2) { moveBy(Offset(-20f, 0f)) }
                    up()
                }
                compose.mainClock.autoAdvance = true
                waitForPanel(1, bottom)
                waitABit()
                assertNoTitle()
                waitForPanel(1, bottom)
            }
        }
    }

    @Test
    fun `a tap while the end moves into place doesn't open the next book`() {
        findPanels()
        komga.replaceFile("volume", pages = 1)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitFor(hasContentDescription("Guided view"))
            compose.onNodeWithContentDescription("Guided view").performClick()
            waitForPanel(1, top)
            tapLeft()
            waitForPanel(1, bottom)
            waitFor("Next in Manga")
            compose.mainClock.autoAdvance = false
            repeat(3) {
                compose.onRoot().performTouchInput { click(Offset(20f, centerY)) }
                compose.mainClock.advanceTimeBy(64)
            }
            compose.mainClock.autoAdvance = true
            waitForEnd(of = "Volume 1")
            waitABit()
            assertTrue(isShown("You’ve finished Volume 1"))
        }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun press(key: Key) {
        compose.waitForIdle()
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `a keyboard goes to the end and on to the next book, but not while the key is held down`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            compose.onNodeWithContentDescription("Page 1").requestFocus()
            press(Key.DirectionLeft)
            waitForPage(2, of = 3)
            press(Key.DirectionLeft)
            waitForPage(3, of = 3)
            press(Key.DirectionLeft)
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            press(Key.DirectionRight)
            waitForPage(3, of = 3)
            compose.onRoot().performKeyInput {
                keyDown(Key.DirectionLeft)
                advanceEventTime(3_000)
                keyUp(Key.DirectionLeft)
            }
            waitForEnd(of = "Volume 1")
            waitABit()
            assertTrue(isShown("You’ve finished Volume 1"))
            press(Key.DirectionLeft)
            waitForPage(1, of = 2)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `Page Down goes on to the next book too`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        komga.readLists["Crossover"] = listOf("one", "strip")
        ActivityScenario.launch(MainActivity::class.java).use {
            openReadList("Crossover")
            tapInList("Issue 1")
            waitForPage(1, of = 3)
            compose.onNodeWithContentDescription("Page 1").requestFocus()
            press(Key.PageDown)
            waitForPage(2, of = 3)
            press(Key.PageDown)
            waitForPage(3, of = 3)
            press(Key.PageDown)
            waitForEnd(of = "Issue 1")
            waitFor("Next in Crossover")
            press(Key.PageDown)
            waitForPage(1, of = 1)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `in manga, Page Down goes on too, and Page Up goes back from the end or one of its buttons`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            compose.onNodeWithContentDescription("Page 1").requestFocus()
            press(Key.PageDown)
            waitForPage(2, of = 3)
            compose.onRoot().performKeyInput {
                keyDown(Key.PageDown)
                advanceEventTime(3_000)
                keyUp(Key.PageDown)
            }
            waitForEnd(of = "Volume 1")
            waitFor("Next in Manga")
            waitABit()
            assertTrue("A key that's held down stops here", isShown("You’ve finished Volume 1"))
            assertEquals("volume" to 3, sentProgress("volume").last())
            press(Key.PageUp)
            waitForPage(3, of = 3)
            press(Key.DirectionLeft)
            waitForEnd(of = "Volume 1")
            press(Key.DirectionRight)
            waitForPage(3, of = 3)
            press(Key.PageDown)
            waitForEnd(of = "Volume 1")
            compose.onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.PageDown) } }
            waitABit()
            assertTrue("With Ctrl it's for something else", isShown("You’ve finished Volume 1"))
            compose.onNodeWithText("Read").requestFocus()
            press(Key.PageUp)
            waitForPage(3, of = 3)
            press(Key.DirectionRight)
            waitForPage(2, of = 3)
            repeat(2) { press(Key.PageDown) }
            waitForEnd(of = "Volume 1")
            press(Key.PageDown)
            waitForPage(1, of = 2)
        }
    }

    @Test
    fun `quick presses of Page Down stop at the end`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            compose.onNodeWithContentDescription("Page 1").requestFocus()
            press(Key.PageDown)
            press(Key.PageDown)
            waitForPage(3, of = 3)
            waitFor("Next in Manga")
            val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
            compose.runOnUiThread { // Faster than the screen is drawn, as when the app is busy for a moment.
                repeat(3) {
                    view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_PAGE_DOWN))
                    view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_PAGE_DOWN))
                }
            }
            waitForEnd(of = "Volume 1")
            waitABit()
            assertTrue(isShown("You’ve finished Volume 1"))
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `the arrow key still goes on after a swipe back from the end`() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 1")
            waitForPage(1, of = 3)
            compose.onNodeWithContentDescription("Page 1").requestFocus()
            repeat(3) { press(Key.DirectionLeft) }
            waitForEnd(of = "Volume 1")
            turnBack()
            waitForPage(3, of = 3)
            press(Key.DirectionLeft)
            waitForEnd(of = "Volume 1")
        }
    }

    @Test
    fun `the cover of the next book is only asked for near the end`() {
        val cover = "/api/v1/books/volume2/thumbnail"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            waitFor("Volume 2")
            tap("Volume 1")
            waitForPage(1, of = 3)
            val before = komga.toldAbout.size
            waitABit()
            assertEquals("Only this book was asked about", before, komga.toldAbout.size)
            repeat(3) { goOn() }
            waitForEnd(of = "Volume 1")
            waitUntil { cover in komga.images }
            assertFalse("volume2" in komga.toldAbout)
        }
    }
}
