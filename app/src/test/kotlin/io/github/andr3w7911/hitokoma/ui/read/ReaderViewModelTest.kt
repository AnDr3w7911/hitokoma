package io.github.andr3w7911.hitokoma.ui.read

import androidx.lifecycle.SavedStateHandle
import io.github.andr3w7911.hitokoma.ProgressSaver
import io.github.andr3w7911.hitokoma.ReadingPlaces
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.github.andr3w7911.hitokoma.data.local.PlaceDao
import io.github.andr3w7911.hitokoma.data.local.SavedPlace
import io.github.andr3w7911.hitokoma.ui.Load
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderViewModelTest {
    private object NoPlaces : PlaceDao {
        override suspend fun find(book: String) = null
        override suspend fun save(place: SavedPlace) = Unit
        override suspend fun forget(book: String) = Unit
        override suspend fun clear() = Unit
    }

    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a page can be saved late, when the book was opened again and its new file has no pages`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val slow = CompletableDeferred<Unit>()
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    if (request.method == HttpMethod.Patch) slow.await()
                    val book = """{"id":"a","media":{"status":"READY"},"metadata":{"title":"A"}}"""
                    val answer = if (request.url.encodedPath.endsWith("/pages")) "[]" else book
                    respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
            },
        )
        val server = KomgaServer("https://one.example.com", "key-one")
        val api = KomgaApi(komgaHttpClient(engine) { server }) { server }
        val saver = ProgressSaver(api, { server }, backgroundScope)
        saver.save("a", 3)
        val places = ReadingPlaces(NoPlaces, backgroundScope)
        val model = ReaderViewModel("a", incognito = false, api, saver, places, SavedStateHandle())
        advanceTimeBy(10.seconds)
        // Answers are decoded on another thread, which the test's clock doesn't wait for.
        repeat(1_000) {
            if (model.state.value !is Load.Loading) return@repeat
            Thread.sleep(10)
            runCurrent()
        }
        assertEquals(Load.Ready(OpenBook(emptyList(), start = 0)), model.state.value)
        slow.complete(Unit)
        runCurrent()
        assertEquals(3, model.saved?.page)
    }
}
