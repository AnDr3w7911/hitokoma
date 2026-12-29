package io.github.andr3w7911.hitokoma.ui.read

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.NoPlaces
import io.github.andr3w7911.hitokoma.NoReadLists
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.ReadingPlaces
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Instant
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds

private const val PAGES = 40

/**
 * Reads a book on the phone in random steps, while another device reads it too. Written by hand, tests of that missed too
 * many combinations. To repeat a run that failed, only run its seed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TwoDevicesTest {
    @After fun tearDown() {
        Dispatchers.resetMain()
        stopKoin() // Robolectric starts the app.
    }

    @Test fun `the phone saves what was read, and never replaces a page further on without asking`() {
        Dispatchers.setMain(StandardTestDispatcher())
        for (seed in 1..500) runTest { RandomReading(this, seed).run() }
    }

    @Test fun `going back to the first page from a finished book doesn't mean that everything before the end was read`() {
        Dispatchers.setMain(StandardTestDispatcher())
        runTest { RandomReading(this, seed = 1).finishOutOfOrder() }
    }
}

/** All pages start at 1 here. */
@OptIn(ExperimentalCoroutinesApi::class)
private class RandomReading(private val test: TestScope, private val seed: Int) {
    private val random = Random(seed)
    private val steps = mutableListOf<String>()

    /** The page Komga has. On the last one, the book is read. */
    private var inKomga: Int? = listOf(null, 20, PAGES).random(random)
    private var saves = 0L
    private var isReachable = true

    /** The page of the other device, until the phone replaced it or the user was asked about it. */
    private var others: Int? = null

    /** True once the phone could tell that [others] isn't further on. What the user reads after that counts again. */
    private var isBehind = false

    /** How far the user had got when the other device saved that. It moves on when they go on reading from there. */
    private var past = 0

    /** The page on screen, and the one Komga should have once the phone could send it. */
    private var shown = 1
    private var expected = inKomga

    /** True from the last page on, until the user reads on in another part. Turning back then saves nothing. */
    private var isFinished = false

    /** Where the user went to another part of the book, and what they'd go back to. */
    private data class Old(val page: Int, val expected: Int?, val isFinished: Boolean)

    private var old: Old? = null
    private var isLooking = false

    /** False once something happened after which Komga may have another page than [expected]. */
    private var isExact = true

    /** The app may take these for its own if it finds them in Komga, although the other device saved them. */
    private val pagesOfPhone = mutableSetOf(PAGES)

    private val server = KomgaServer("https://one.example.com", "key-one")
    private val engine = MockEngine(
        MockEngineConfig().apply {
            dispatcher = StandardTestDispatcher(test.testScheduler)
            addHandler { request ->
                if (!isReachable) throw IOException("no route to host")
                if (request.method == HttpMethod.Patch) {
                    onSaved(request.body.toByteArray().decodeToString().substringAfter(':').removeSuffix("}").toInt())
                    return@addHandler respond("", HttpStatusCode.NoContent)
                }
                val progress = inKomga?.let {
                    """{"page":$it,"completed":${it == PAGES},"lastModified":"${Instant.ofEpochSecond(saves)}"}"""
                }
                val path = request.url.encodedPath
                val answer = when {
                    path.endsWith("/pages") -> (1..PAGES).joinToString(",", "[", "]") { """{"number":$it,"mediaType":"image/png"}""" }
                    path.endsWith("/series/s") -> """{"id":"s","libraryId":"lib","booksCount":1,"booksReadCount":0,"booksInProgressCount":0,"metadata":{"title":"S"}}"""
                    else -> {
                        others?.let { if (it <= past) isBehind = true }
                        """{"id":"a","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY"},
                        "metadata":{"title":"A"},"readProgress":$progress}"""
                    }
                }
                respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
        },
    )
    private val api = KomgaApi(komgaHttpClient(engine) { server }) { server }
    private val places = ReadingPlaces(NoPlaces, NoReadLists, test.backgroundScope)
    private var saver = newSaver()
    private var savedState = SavedStateHandle()
    private var model = newModel()
    private var problem: String? = null

    /** Without one, all the model does is listen for saved pages. */
    private val waitsForAnswer get() = model.viewModelScope.coroutineContext.job.children.count() > 1

    private fun newSaver() = ProgressSaver(api, places, { server }, test.backgroundScope)

    private fun newModel() = ReaderViewModel("a", incognito = false, api, saver, places, savedState)

    fun run() {
        open()
        repeat(25) {
            if (model.newer != null) answer() else step()
            if (random.nextBoolean()) letItWork()
            check(problem == null) { "Seed $seed: $problem after $steps" }
        }
        letItWork()
    }

    /** This happens too rarely in random steps. */
    fun finishOutOfOrder() {
        inKomga = null
        open()
        leave()
        readElsewhere(26)
        isReachable = false
        note("return without a connection") { model.onReturn() }
        letItWork()
        goTo(PAGES)
        turn(1)
        goTo(32)
        goTo(1)
        isReachable = true
        leave()
        check(problem == null && inKomga == 26) { "$problem after $steps" }
    }

    private fun step() = when (random.nextInt(20)) {
        in 0..4 -> turn(1)
        5 -> turn(-1)
        in 6..8 -> goTo(random.nextInt(1, PAGES + 1))
        9 -> goTo(PAGES)
        in 10..12 -> old?.let { goTo(it.page) }
        13 -> note("connection") { isReachable = !isReachable }
        in 14..18 -> leaveAndReturn()
        else -> closeAndOpen()
    }

    private fun note(step: String, action: () -> Unit) {
        steps += step
        action()
    }

    private fun turn(by: Int) {
        val before = shown
        val page = before + by
        if (page > PAGES) return goPastLastPage()
        if (page < 1) return
        note("turn to $page") { model.onPageShown(page - 1) }
        shown = page
        val isBack = page == old?.page
        if (isBack) old = null
        if (isLooking) {
            if (isBack) isLooking = false
            if (isBack || by < 0) return
            isLooking = false
            isFinished = false
        }
        if (page == PAGES || !isFinished) expected = page
        if (page == PAGES) isFinished = true
        if (before == past) past = maxOf(past, page)
        pagesOfPhone += page
    }

    /** The last page is read then, also if the user only went there to look. */
    private fun goPastLastPage() {
        note("go past the last page") { model.onEndShown() }
        if (isFinished) return
        isLooking = false
        isFinished = true
        expected = PAGES
    }

    private fun goTo(page: Int) {
        if (page == shown) return
        note("go to $page") { model.onJump(shown - 1, page - 1, panel = null) }
        val before = old
        if (!isLooking) old = Old(shown, expected, isFinished)
        if (page == before?.page) {
            if (!isLooking) {
                expected = if (before.expected == PAGES) PAGES else page
                isFinished = before.isFinished
            }
            old = null
        }
        isLooking = old != null
        shown = page
    }

    private fun leave() {
        note("leave") {
            model.onLeave(shown - 1)
            model.onStop()
        }
        letItWork()
        if (isExact && isReachable && inKomga != expected) problem = "Komga has $inKomga instead of $expected"
    }

    private fun leaveAndReturn() {
        leave()
        if (random.nextBoolean()) readElsewhere()
        if (random.nextInt(3) == 0) {
            note("Android closes the app") {
                isReachable = true
                isExact = false // A page that couldn't be sent is lost then.
                savedState = SavedStateHandle.createHandle(savedState.savedStateProvider().saveState(), null)
                saver = newSaver()
                model = newModel()
            }
            letItWork()
            model.onPageShown(shown - 1)
        }
        isReachable = random.nextBoolean()
        note(if (isReachable) "return" else "return without a connection") { model.onReturn() }
    }

    private fun closeAndOpen() {
        leave()
        if (random.nextBoolean()) readElsewhere()
        isReachable = true
        savedState = SavedStateHandle()
        model = newModel()
        open()
    }

    private fun open() {
        letItWork()
        shown = inKomga?.takeIf { it != PAGES } ?: 1
        note("open at $shown") { model.onPageShown(shown - 1) }
        expected = inKomga
        isExact = true
        isFinished = false
        old = null
        isLooking = false
        others = null // They see it now.
        pagesOfPhone += shown
    }

    private fun readElsewhere(page: Int? = ((1..PAGES) - pagesOfPhone).randomOrNull(random)) {
        if (page == null) return
        note("another device reads $page") { inKomga = page }
        saves++
        if (others == null || isBehind) past = if (isFinished) PAGES else old?.page?.takeIf { isLooking } ?: shown
        others = page
        isBehind = false
        isExact = false
    }

    private fun answer() {
        if (others == null) problem = "the app asked about page ${model.newer!! + 1}, which is its own"
        val newer = model.newer!!
        when (random.nextInt(3)) {
            0 -> leaveAndReturn()
            1 -> {
                note("stay") { model.onStay() }
                isFinished = false
                others = null
            }
            else -> {
                note("go to the newer page") { model.onWentToNewer(newer) }
                shown = newer + 1
                isFinished = shown == PAGES
                old = null
                isLooking = false
                others = null
                pagesOfPhone += shown
            }
        }
    }

    private fun onSaved(page: Int) {
        others?.let {
            if (it > past && it !in pagesOfPhone) problem = "page $page replaced page $it of the other device, but the user was at $past"
        }
        others = null
        inKomga = page
        saves++
        steps += "saved $page"
    }

    /** Answers are decoded on another thread, which the test's clock doesn't wait for. */
    private fun letItWork() {
        repeat(10_000) {
            test.advanceTimeBy(500.milliseconds)
            if (saver.unsentBooks.isEmpty() && !waitsForAnswer) return
            Thread.sleep(1)
        }
        error("Seed $seed: still waiting after $steps")
    }
}
