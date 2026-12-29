package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaBook
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressSaverTest {
    private var server: KomgaServer? = KomgaServer("https://one.example.com", "key-one")

    /**
     * What arrived, such as "key-one one.example.com a 5" for page 5 of book "a", or "true" and "" for read and unread.
     * It's "asked" when the app only asks how far the book was read, and then it's told [pageInKomga].
     */
    private val arrived = mutableListOf<String>()
    private var failure: IOException? = null
    private var ready = CompletableDeferred(Unit)
    private var pageInKomga = 0

    private fun TestScope.saver(): ProgressSaver {
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    val asks = request.method == HttpMethod.Get
                    val sent = request.body.toByteArray().decodeToString().substringAfter(':').removeSuffix("}")
                    val page = if (asks) "asked" else sent
                    val book = request.url.encodedPath.removePrefix("/api/v1/books/").substringBefore('/')
                    arrived += "${request.headers["X-API-Key"]} ${request.url.host} $book $page"
                    ready.await()
                    failure?.let { throw it }
                    if (!asks) return@addHandler respond("", HttpStatusCode.NoContent)
                    val json = """{"id":"$book","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY"},"metadata":{"title":""},
                        "readProgress":{"page":$pageInKomga,"completed":false}}"""
                    respond(json, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                }
            },
        )
        val api = KomgaApi(komgaHttpClient(engine) { server }) { server }
        return ProgressSaver(api, ReadingPlaces(NoPlaces, NoReadLists, backgroundScope), { server }, backgroundScope)
    }

    private fun TestScope.letItSend() = advanceTimeBy(10.seconds)

    private fun leftAt(page: Int) = LeftAt(KomgaBook.ReadProgress(page, completed = false))

    private val pagesOfA get() = arrived.map { it.substringAfter("a ") }

    @Test fun `sends only the last page when several are turned quickly`() = runTest {
        val saver = saver()
        for (page in 2..9) {
            saver.save("a", page)
            advanceTimeBy(100.milliseconds)
        }
        assertEquals(emptyList<String>(), arrived)
        letItSend()
        assertEquals(listOf("key-one one.example.com a 9"), arrived)
    }

    @Test fun `waits for an answer before sending the next page, which is then the newest`() = runTest {
        val saver = saver()
        ready = CompletableDeferred()
        saver.save("a", 2)
        letItSend()
        for (page in listOf(3, 4, 3)) saver.save("a", page)
        letItSend()
        assertEquals(listOf("2"), pagesOfA)
        ready.complete(Unit)
        letItSend()
        assertEquals(listOf("2", "3"), pagesOfA)
    }

    @Test fun `goes on after a page couldn't be sent`() = runTest {
        val saver = saver()
        failure = IOException("no route to host")
        saver.save("a", 2)
        letItSend()
        failure = null
        saver.save("a", 3)
        letItSend()
        assertEquals(listOf("2", "3"), pagesOfA)
    }

    @Test fun `tries a page again if it was asked for again while the first try failed, but not if that worked`() = runTest {
        val saver = saver()
        for (works in listOf(false, true)) {
            arrived.clear()
            ready = CompletableDeferred()
            failure = if (works) null else IOException("no route to host")
            saver.save("a", 2)
            letItSend()
            saver.save("a", 2)
            ready.complete(Unit)
            letItSend()
            assertEquals(if (works) listOf("2") else listOf("2", "2"), pagesOfA)
            saver.awaitSent("a") // It isn't tried for ever.
        }
    }

    @Test fun `marking a book replaces a page that wasn't sent yet, and comes after one that's being sent`() = runTest {
        val saver = saver()
        saver.save("a", 2)
        saver.markUnread("a")
        letItSend()
        assertEquals(listOf(""), pagesOfA)
        ready = CompletableDeferred()
        saver.save("a", 3)
        letItSend()
        saver.markUnread("a")
        val waiting = launch { saver.awaitSent("a") }
        letItSend()
        assertFalse(waiting.isCompleted)
        ready.complete(Unit)
        letItSend()
        assertTrue(waiting.isCompleted)
        saver.save("a", 4)
        saver.markRead("a")
        letItSend()
        assertEquals(listOf("", "3", "", "true"), pagesOfA)
    }

    @Test fun `marks a book without waiting, because nothing newer follows`() = runTest {
        val saver = saver()
        saver.markUnread("a")
        runCurrent()
        saver.markRead("a")
        runCurrent()
        assertEquals(listOf("", "true"), pagesOfA)
        saver.save("a", 2)
        advanceTimeBy(100.milliseconds)
        saver.markUnread("a")
        runCurrent()
        assertEquals("Also when a page is waiting for a newer one", listOf("", "true", ""), pagesOfA)
    }

    @Test fun `says when a book couldn't be marked, but not when a page couldn't be saved`() = runTest {
        val saver = saver()
        failure = IOException("no route to host")
        saver.save("a", 2)
        letItSend()
        assertNull(saver.markFailure.value)
        for (mark in listOf(saver::markRead, saver::markUnread)) {
            mark("a")
            letItSend()
            assertTrue(saver.markFailure.value is KomgaException.Unreachable)
            saver.onMarkFailureSeen()
            assertNull(saver.markFailure.value)
        }
        saver.markUnread("a")
        server = null // It fails because the user signed out, and is nothing to the next one who signs in.
        letItSend()
        assertNull(saver.markFailure.value)
    }

    @Test fun `knows which page was sent without an answer, but not one that's only waiting`() = runTest {
        val saver = saver()
        ready = CompletableDeferred()
        saver.save("a", 2)
        assertNull(saver.unconfirmed("a"))
        letItSend()
        saver.save("a", 3)
        assertEquals(2, saver.unconfirmed("a"))
        assertNull(saver.unconfirmed("b"))
        failure = IOException("timeout")
        ready.complete(Unit)
        letItSend()
        assertEquals("It may have arrived", 3, saver.unconfirmed("a"))
        failure = null
        saver.save("a", 4)
        letItSend()
        assertNull(saver.unconfirmed("a"))
    }

    @Test fun `waits no longer than the limit for a server that doesn't answer`() = runTest {
        val saver = saver()
        ready = CompletableDeferred()
        saver.save("a", 2)
        saver.awaitSent("a", limit = 5.seconds)
        assertEquals(5_000, currentTime)
        assertEquals("It's still on its way", listOf("2"), pagesOfA)
    }

    @Test fun `a page never goes to a server the user signed in to later`() = runTest {
        val saver = saver()
        saver.save("a", 5)
        server = null
        saver.save("a", 6) // Nowhere to send it to.
        server = KomgaServer("https://two.example.com", "key-two")
        saver.save("a", 2)
        letItSend()
        assertEquals(listOf("key-one one.example.com a 5", "key-two two.example.com a 2"), arrived)
    }

    // Komga's answer is read on a real thread. The test's clock doesn't wait for that, but `savedPages` does.

    @Test fun `saves a page of a book that was left open only if no other device got further`() = runTest {
        val saver = saver()
        pageInKomga = 9
        saver.save("a", 6, leftAt(5))
        saver.save("b", 2)
        assertEquals("b" to 2, saver.savedPages.first())
        assertEquals(listOf("key-one one.example.com a asked", "key-one one.example.com b 2"), arrived)

        arrived.clear()
        saver.save("a", 6, leftAt(9)) // The user looked back.
        server = KomgaServer("https://two.example.com", "key-two")
        assertEquals("a" to 6, saver.savedPages.first())
        assertEquals(listOf("key-one one.example.com a asked", "key-one one.example.com a 6"), arrived)
    }

    @Test fun `saves a page although another device got further, if the user stays there meanwhile`() = runTest {
        val saver = saver()
        pageInKomga = 9
        ready = CompletableDeferred()
        saver.save("a", 6, leftAt(5))
        letItSend()
        assertEquals(listOf("asked"), pagesOfA)
        saver.save("a", 6)
        saver.save("b", 2)
        ready.complete(Unit)
        assertEquals("a" to 6, saver.savedPages.first())
    }

    @Test fun `sends the last page of every book, and says when it's done with one`() = runTest {
        val saver = saver()
        saver.awaitSent("a")
        ready = CompletableDeferred()
        saver.save("a", 5)
        saver.save("b", 2)
        val waiting = launch { saver.awaitSent("a") }
        saver.awaitSent("c") // Doesn't have to wait for other books.
        letItSend()
        assertFalse(waiting.isCompleted)
        ready.complete(Unit)
        letItSend()
        assertTrue(waiting.isCompleted)
        assertEquals(listOf("key-one one.example.com a 5", "key-one one.example.com b 2"), arrived)
    }
}
