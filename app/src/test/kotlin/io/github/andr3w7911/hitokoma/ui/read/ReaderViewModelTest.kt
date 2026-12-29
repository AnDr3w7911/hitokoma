package io.github.andr3w7911.hitokoma.ui.read

import androidx.lifecycle.SavedStateHandle
import io.github.andr3w7911.hitokoma.NoPlaces
import io.github.andr3w7911.hitokoma.NoReadLists
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.ReadingPlaces
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.github.andr3w7911.hitokoma.ui.Load
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {
    private val server = KomgaServer("https://one.example.com", "key-one")

    @After fun tearDown() = Dispatchers.resetMain()

    /** Has a book without pages, in a series that's read from right to left. */
    private fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        val book = """{"id":"a","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY"},"metadata":{"title":"A"}}"""
        val series = """{"id":"s","libraryId":"lib","booksCount":1,"booksReadCount":0,"booksInProgressCount":0,"metadata":{"title":"S","readingDirection":"RIGHT_TO_LEFT"}}"""
        val path = request.url.encodedPath
        val answer = if (path.endsWith("/pages")) "[]" else if (path.endsWith("/series/s")) series else book
        return respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))
    }

    /** Finishes what's launched on it first before anything else goes on, as if each answer were there at once. */
    private class FinishesFirstLaunch : CoroutineDispatcher() {
        private val tasks = LinkedBlockingQueue<Runnable>()
        private var hasLaunched = false

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            tasks += block
            if (hasLaunched) return
            hasLaunched = true
            while (!context.job.isCompleted) (tasks.poll(10, TimeUnit.SECONDS) ?: error("It never finished")).run()
        }
    }

    @Test fun `a book opens when all of Komga's answers are there before the view model is`() = runTest {
        Dispatchers.setMain(FinishesFirstLaunch())
        val api = KomgaApi(komgaHttpClient(MockEngine { answer(it) }) { server }) { server }
        val places = ReadingPlaces(NoPlaces, NoReadLists, backgroundScope)
        val saver = ProgressSaver(api, places, { server }, backgroundScope)
        val model = ReaderViewModel("a", incognito = false, api, saver, places, SavedStateHandle())
        assertEquals(Load.Ready(OpenBook(emptyList(), emptyList(), start = 0, rightToLeft = true)), model.state.value)
    }

    @Test fun `a page can be saved late, when the book was opened again and its new file has no pages`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val slow = CompletableDeferred<Unit>()
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    if (request.method == HttpMethod.Patch) slow.await()
                    answer(request)
                }
            },
        )
        val api = KomgaApi(komgaHttpClient(engine) { server }) { server }
        val places = ReadingPlaces(NoPlaces, NoReadLists, backgroundScope)
        val saver = ProgressSaver(api, places, { server }, backgroundScope)
        saver.save("a", 3)
        val model = ReaderViewModel("a", incognito = false, api, saver, places, SavedStateHandle())
        advanceTimeBy(10.seconds)
        // Answers are decoded on another thread, which the test's clock doesn't wait for.
        repeat(1_000) {
            if (model.state.value !is Load.Loading) return@repeat
            Thread.sleep(10)
            runCurrent()
        }
        assertEquals(Load.Ready(OpenBook(emptyList(), emptyList(), start = 0, rightToLeft = true)), model.state.value)
        slow.complete(Unit)
        runCurrent()
        assertEquals(3, model.saved?.page)
    }
}
