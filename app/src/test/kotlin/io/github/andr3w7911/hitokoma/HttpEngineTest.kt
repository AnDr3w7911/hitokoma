package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaLogin
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.BufferedReader
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** What the real HTTP engine does with a request, which [FakeKomga] can't show. */
class HttpEngineTest {
    private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
    private val requests = AtomicInteger()

    // Many servers have an IPv4 and an IPv6 address. OkHttp tries the second when something goes wrong with the first.
    private val engine = OkHttp.create {
        config { dns { listOf(server.inetAddress, server.inetAddress) } }
    }
    private val api = KomgaApi(komgaHttpClient(engine) { null }) { null }

    @After
    fun tearDown() {
        engine.close()
        server.close()
    }

    /** Gives each request the next answer, if any is left, and closes the connection without a warning. */
    private fun answer(vararg answers: String) = thread {
        try {
            while (true) {
                server.accept().use { connection ->
                    if (connection.getInputStream().bufferedReader(Charsets.ISO_8859_1).readRequest()) {
                        val answer = answers.getOrNull(requests.getAndIncrement())
                        answer?.let { connection.getOutputStream().write(it.toByteArray()) }
                    }
                }
            }
        } catch (_: IOException) {
            // The test is over.
        }
    }

    private fun BufferedReader.readRequest(): Boolean {
        val head = generateSequence { readLine() }.takeWhile { it.isNotEmpty() }.toList()
        val length = head.firstNotNullOfOrNull { Regex("content-length: (\\d+)", RegexOption.IGNORE_CASE).matchEntire(it) }
        repeat(length?.groupValues?.get(1)?.toInt() ?: 0) { read() }
        return head.isNotEmpty()
    }

    private fun createKey() = runBlocking {
        api.createKey("http://komga.test:${server.localPort}", KomgaLogin("me@example.com", "password"), "My phone")
    }

    @Test fun `asks for a key only once when the connection drops`() {
        answer()
        assertThrows(KomgaException.Unreachable::class.java) { createKey() }
        assertEquals(1, requests.get())
    }

    @Test fun `can ask again although the server closed the connection meanwhile`() {
        val key = """{"id":"0A","key":"made-key"}"""
        answer(
            "HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n",
            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${key.length}\r\n\r\n$key",
        )
        assertThrows(KomgaException.LoginRejected::class.java) { createKey() }
        assertEquals("made-key", createKey().apiKey)
    }
}
