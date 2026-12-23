package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

    /** What arrived, such as "key-one one.example.com a 5" for page 5 of book "a", or "true" and "" for read and unread. */
    private val arrived = mutableListOf<String>()
    private var failure: IOException? = null
    private var ready = CompletableDeferred(Unit)

    private fun TestScope.saver(): ProgressSaver {
        val engine = MockEngine(
            MockEngineConfig().apply {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    val page = request.body.toByteArray().decodeToString().substringAfter(':').removeSuffix("}")
                    val book = request.url.encodedPath.substringBeforeLast('/').substringAfterLast('/')
                    arrived += "${request.headers["X-API-Key"]} ${request.url.host} $book $page"
                    ready.await()
                    failure?.let { throw it }
                    respond("", HttpStatusCode.NoContent)
                }
            },
        )
        return ProgressSaver(KomgaApi(komgaHttpClient(engine) { server }) { server }, { server }, backgroundScope)
    }

    private fun TestScope.letItSend() = advanceTimeBy(10.seconds)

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
