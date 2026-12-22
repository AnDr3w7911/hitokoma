package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.komga.LocalNetworkException
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

class LocalNetworkInterceptorTest {
    private var allowed = false
    private var failure: IOException = SocketTimeoutException()
    private var connectMillis = 0
    private var ownNetworks = emptyList<NetworkPrefix>()

    /** Asks a server at [address] (none if null) that never answers properly, and returns what the app gets to see. */
    private fun failureFrom(address: String?, host: String = "komga.example.com"): IOException {
        val client = OkHttpClient.Builder()
            .addInterceptor(
                LocalNetworkInterceptor(
                    isAllowed = { allowed },
                    lookUp = { listOf(InetAddress.getByName(address ?: throw UnknownHostException(it))) },
                    ownNetworks = { ownNetworks },
                ),
            )
            .addInterceptor { chain ->
                connectMillis = chain.connectTimeoutMillis()
                throw failure
            }
            .build()
        return assertThrows(IOException::class.java) {
            client.newCall(Request.Builder().url("https://$host/").build()).execute()
        }
    }

    @Test fun `recognises addresses on the local network`() {
        for (address in listOf("192.168.1.20", "10.0.0.5", "172.16.4.1", "169.254.3.3", "100.64.0.1", "fe80::1", "fd12::1")) {
            assertEquals(address, LocalNetworkException::class.java, failureFrom(address).javaClass)
        }
        assertEquals(LocalNetworkException::class.java, failureFrom(address = null, host = "nas.local").javaClass)
    }

    @Test fun `leaves other addresses alone`() {
        for (address in listOf("93.184.215.14", "100.128.0.1", "172.32.0.1", "127.0.0.1", "2606:2800:21f::1", null)) {
            assertEquals(address, SocketTimeoutException::class.java, failureFrom(address).javaClass)
        }
    }

    @Test fun `recognises public IPv6 addresses on the phone's own network`() {
        ownNetworks = listOf(
            NetworkPrefix(InetAddress.getByName("192.168.1.7"), 24),
            NetworkPrefix(InetAddress.getByName("2001:db8:1:20::7"), 60),
        )
        for (address in listOf("2001:db8:1:20::20", "2001:db8:1:2f::1")) {
            assertEquals(address, LocalNetworkException::class.java, failureFrom(address).javaClass)
        }
        for (address in listOf("2001:db8:1:30::20", "2606:2800:21f::1", "93.184.215.14")) {
            assertEquals(address, SocketTimeoutException::class.java, failureFrom(address).javaClass)
        }
    }

    @Test fun `isn't blocked when the connection is refused`() {
        // How OkHttp passes on what Android says.
        failure = ConnectException("Failed to connect to /192.168.1.20:25600")
            .apply { initCause(ConnectException("isConnected failed: ECONNREFUSED (Connection refused)")) }
        assertEquals(ConnectException::class.java, failureFrom("192.168.1.20").javaClass)
    }

    @Test fun `isn't blocked when the server connects but doesn't answer`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val localNetwork = LocalNetworkInterceptor({ false }, lookUp = { listOf(InetAddress.getByName("192.168.1.20")) })
            val client = OkHttpClient.Builder()
                .addInterceptor(localNetwork)
                .addNetworkInterceptor(localNetwork.noteConnection)
                .readTimeout(200, TimeUnit.MILLISECONDS)
                .build()
            val request = Request.Builder().url("http://127.0.0.1:${server.localPort}/").build()
            val seen = assertThrows(IOException::class.java) { client.newCall(request).execute() }
            assertEquals(SocketTimeoutException::class.java, seen.javaClass)
        }
    }

    @Test fun `leaves everything alone once allowed`() {
        allowed = true
        assertEquals(SocketTimeoutException::class.java, failureFrom("192.168.1.20").javaClass)
        assertEquals(10_000, connectMillis)
    }

    @Test fun `doesn't wait long for a server that's probably blocked`() {
        failureFrom("192.168.1.20")
        assertEquals(3_000, connectMillis)
    }

    @Test fun `isn't blocked when something answered`() {
        failure = SSLException("Unable to parse TLS packet header")
        assertEquals(SSLException::class.java, failureFrom("192.168.1.20").javaClass)
    }
}
