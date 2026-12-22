package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaLogin
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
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
    private val requests = AtomicInteger()

    /** Rejects the first request and drops the connection on every later one, without an answer. */
    private fun ServerSocket.rejectThenHangUp() = thread {
        try {
            while (true) {
                accept().use { connection ->
                    val input = connection.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    while (input.readRequest() && requests.incrementAndGet() == 1) {
                        connection.getOutputStream().write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n".toByteArray())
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

    @Test fun `asks for a key only once when the connection drops`() {
        val engine = OkHttp.create()
        val api = KomgaApi(komgaHttpClient(engine) { null }) { null }
        ServerSocket(0, 10, InetAddress.getLoopbackAddress()).use { server ->
            server.rejectThenHangUp()
            fun createKey() = runBlocking {
                api.createKey("http://127.0.0.1:${server.localPort}", KomgaLogin("me@example.com", "password"), "My phone")
            }
            assertThrows(KomgaException.LoginRejected::class.java) { createKey() }
            // OkHttp uses the same connection again, and may take its end for a connection that had been idle too long.
            assertThrows(KomgaException.Unreachable::class.java) { createKey() }
        }
        engine.close()
        assertEquals(2, requests.get())
    }
}
