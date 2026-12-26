package io.github.andr3w7911.hitokoma

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/** Uses Volume 2, which has 180 pages and opens at page 42. */
class LookAheadTest : WholeAppTest() {
    /** The width of each page the detector was given. Every page is as wide as its number, and 20 pixels more. */
    private val widths = CopyOnWriteArrayList<Int>()
    private val lookedAt get() = widths.map { it - 20 }

    /** The detector finishes a page only once this completes. */
    @Volatile
    private var ready = CompletableDeferred(Unit)

    /** Pages the detector fails on. */
    private val failing = CopyOnWriteArrayList<Int>()

    @Volatile
    private var areModelsBroken = false

    private val models get() = GlobalContext.get().get<ModelFiles>().run { listOf(panels, balloons) }

    @Before
    fun replaceModels() {
        val detector = object : PanelDetector {
            override suspend fun detect(page: PagePixels): Detection {
                widths += page.width
                ready.await()
                if (areModelsBroken) return Detection.ModelsBroken(IllegalStateException())
                if (page.width - 20 in failing) return Detection.Failed(IllegalStateException())
                return Detection.Found(emptyList(), emptyList())
            }
        }
        loadKoinModules(module { single<PanelDetector> { detector } })
        models.forEach {
            it.parentFile!!.mkdirs()
            it.createNewFile()
        }
        for (page in 1..180) komga.imageVersions[path(page)] = page
    }

    private fun path(page: Int) = "/api/v1/books/volume2/pages/$page"

    private fun pagesIn(images: List<String>) =
        images.filter { "/pages/" in it }.map { it.substringAfterLast('/').toInt() }

    private fun turnPage(from: Int) {
        waitFor(hasContentDescription("Page $from"))
        compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeRight() }
        waitFor(hasText("${from + 1} of ", substring = true))
    }

    private fun turnBack(from: Int) {
        compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeLeft() }
        waitFor(hasText("${from - 1} of ", substring = true))
    }

    @Test
    fun `looks at the page on screen and then the next ten, and loads each only once`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitUntil { lookedAt.size == 11 }
            waitABit()
            assertEquals((42..52).toList(), lookedAt)
            assertEquals((41..52).toList(), pagesIn(komga.images).sorted())
            turnPage(from = 42)
            waitUntil { 53 in lookedAt } // Turning the page while it's still loading would start that again.
            turnPage(from = 43)
            waitUntil { lookedAt.size == 13 }
            waitABit()
            assertEquals((42..54).toList(), lookedAt)
            assertEquals((41..54).toList(), pagesIn(komga.sentImages).sorted())
        }
    }

    @Test
    fun `goes on from another page when the user skips to it`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ready = CompletableDeferred()
            openManga("Volume 2")
            waitUntil { lookedAt == listOf(42) }
            scenario.moveToState(Lifecycle.State.CREATED)
            komga.progress["volume2"] = FakeKomga.Progress(100)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("Go")
            ready.complete(Unit)
            waitUntil { 44 in lookedAt }
            ready = CompletableDeferred()
            tap("Go")
            waitFor("100 of 180")
            waitUntil { 100 in lookedAt }
            ready.complete(Unit)
            waitUntil { 110 in lookedAt }
            waitABit()
            assertEquals((100..110).toList(), lookedAt.dropWhile { it < 100 })
        }
    }

    @Test
    fun `loads and looks at nothing while the user waits for a page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitUntil { lookedAt.size == 11 }
            komga.slowImages[path(44)] = CompletableDeferred()
            turnPage(from = 42)
            waitUntil { 53 in lookedAt }
            turnPage(from = 43)
            waitABit()
            assertEquals(53, lookedAt.last())
            assertFalse(54 in pagesIn(komga.images))
            komga.slowImages.getValue(path(44)).complete(Unit)
            waitUntil { 54 in lookedAt }
        }
    }

    @Test
    fun `starts no model while the user turns the page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            ready = CompletableDeferred()
            openManga("Volume 2")
            waitUntil { lookedAt == listOf(42) }
            val page = compose.onNodeWithContentDescription("Page 42")
            page.performTouchInput {
                down(center)
                moveBy(Offset(width / 4f, 0f))
            }
            compose.waitForIdle()
            ready.complete(Unit)
            waitABit()
            assertEquals(listOf(42), lookedAt)
            page.performTouchInput { up() }
            waitUntil { 52 in lookedAt }
        }
    }

    @Test
    fun `waits for a page the reader is loading, instead of loading it as well`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            komga.slowImages[path(43)] = CompletableDeferred()
            openManga("Volume 2")
            waitUntil { lookedAt == listOf(42) }
            waitABit()
            assertEquals(listOf(41, 42, 43), pagesIn(komga.images).sorted())
            komga.slowImages.getValue(path(43)).complete(Unit)
            waitUntil { lookedAt.size == 11 }
            assertEquals((41..52).toList(), pagesIn(komga.images).sorted())
        }
    }

    @Test
    fun `looks only once at a page the detector fails on, and shows it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            failing += 43
            openManga("Volume 2")
            waitUntil { lookedAt.size == 11 }
            turnPage(from = 42)
            waitFor(hasContentDescription("Page 43"))
            waitUntil { 53 in lookedAt }
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Volume 2")
            turnPage(from = 43)
            waitUntil { 54 in lookedAt }
            assertEquals((42..54).toList(), lookedAt)
        }
    }

    @Test
    fun `gives up when the models can't be loaded, until the book is opened again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            areModelsBroken = true
            openManga("Volume 2")
            waitUntil { lookedAt == listOf(42) }
            turnPage(from = 42)
            waitFor(hasContentDescription("Page 43"))
            waitABit()
            assertEquals(listOf(42), lookedAt)
            assertEquals((41..44).toList(), pagesIn(komga.images).sorted())
            areModelsBroken = false
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Volume 2")
            waitUntil { lookedAt.size == 12 }
            assertEquals((43..53).toList(), lookedAt.drop(1))
        }
    }

    @Test
    fun `leaves out a page that can't be loaded, and tries it again after the user turned the page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            komga.missingOnce += path(45)
            openManga("Volume 2")
            waitUntil { lookedAt.size == 10 }
            waitABit()
            assertEquals((42..52) - 45, lookedAt)
            turnPage(from = 42)
            waitUntil { lookedAt.size == 12 }
            assertEquals(listOf(45, 53), lookedAt.takeLast(2))
        }
    }

    @Test
    fun `stops when the user leaves the book or the app`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ready = CompletableDeferred()
            openManga("Volume 2")
            waitUntil { lookedAt == listOf(42) }
            scenario.moveToState(Lifecycle.State.CREATED)
            ready.complete(Unit)
            Thread.sleep(200)
            assertEquals(listOf(42), lookedAt)
            ready = CompletableDeferred()
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitUntil { lookedAt == listOf(42, 42) }
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Volume 1")
            ready.complete(Unit)
            waitABit()
            assertEquals(listOf(42, 42), lookedAt)
        }
    }

    @Test
    fun `loads no pages without the models, and starts once they're there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            models.first().delete()
            openManga("Volume 2")
            waitUntil { pagesIn(komga.images).size == 3 }
            waitABit()
            assertEquals(listOf(41, 42, 43), pagesIn(komga.images).sorted())
            models.first().createNewFile()
            turnPage(from = 42)
            waitUntil { lookedAt.size == 11 }
            assertEquals((43..53).toList(), lookedAt)
        }
    }

    @Test
    fun `looks at nothing while the page on screen is missing, although it was shown before`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            fun tries() = pagesIn(komga.images).count { it == 52 }
            repeat(20) { komga.missingOnce += path(52) } // So there's always a page left to look at.
            openManga("Volume 2")
            for (page in 42..44) turnPage(from = page) // Far enough for the pager to let go of page 42.
            waitUntil { lookedAt.last() == 55 }
            images.memoryCache!!.clear()
            komga.missingOnce += path(42)
            val before = tries()
            turnBack(from = 45)
            waitUntil { tries() == before + 1 }
            turnBack(from = 44)
            waitUntil { tries() == before + 2 }
            turnBack(from = 43)
            waitABit()
            assertEquals(before + 2, tries())
            tap("Try again")
            waitUntil { tries() == before + 3 }
        }
    }

    @Test
    fun `looks at the new image of a page that changed in Komga`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitUntil { lookedAt.size == 11 }
            compose.onNodeWithContentDescription("Back").performClick()
            komga.imageVersions[path(45)] = 1045
            tap("Volume 2")
            for (page in 42..44) turnPage(from = page)
            waitUntil { 1045 in lookedAt }
        }
    }

    private fun jpeg(width: Int, height: Int) = ByteArrayOutputStream().use {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 100, it)
        it.toByteArray()
    }

    private fun widthLookedAt(image: ByteArray): Int {
        komga.pageImage = image
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitUntil { widths.isNotEmpty() }
            return widths.first()
        }
    }

    @Test
    fun `looks at a page the way it's shown when its image is on its side`() {
        val jpeg = jpeg(60, 30)
        // Says that the image has to be turned to the right.
        val turned = "ffe10022457869660000" + "4d4d002a00000008" + "0001" + "011200030000000100060000" + "00000000"
        assertEquals(30, widthLookedAt(jpeg.copyOf(2) + turned.hexToByteArray() + jpeg.drop(2)))
    }

    @Test
    fun `also looks at a page whose image is cut off`() {
        assertEquals(60, widthLookedAt(jpeg(60, 30).dropLast(2).toByteArray()))
    }

    @Test
    fun `makes a very large page smaller`() {
        assertEquals(4096, widthLookedAt(jpeg(8192, 100)))
    }
}
