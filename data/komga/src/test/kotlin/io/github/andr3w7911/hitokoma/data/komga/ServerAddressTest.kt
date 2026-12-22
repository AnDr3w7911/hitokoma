package io.github.andr3w7911.hitokoma.data.komga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ServerAddressTest {
    /** As in a debug build. */
    private fun parse(input: String) = parseServerAddress(input, allowsHttp = { true })

    private fun assertUrl(expected: String, input: String) =
        assertEquals(ServerAddress.Valid(expected), parse(input))

    @Test fun `assumes https`() = assertUrl("https://komga.example.com", "komga.example.com")

    @Test fun `trims spaces and trailing slashes`() = assertUrl("https://komga.example.com", "  https://komga.example.com// ")

    @Test fun `keeps a port and a base path`() = assertUrl("https://example.com:8443/komga", "https://Example.com:8443/komga/")

    @Test fun `drops a query and fragment`() = assertUrl("https://example.com/komga", "https://example.com/komga?a=b#c")

    @Test fun `allows plain http only on this device`() {
        assertUrl("http://localhost:25600", "http://localhost:25600")
        assertEquals(ServerAddress.NotHttps, parse("http://192.168.1.20:25600"))
        assertEquals(ServerAddress.NotHttps, parse("http://localhost.example.com"))
        // As in a release build.
        assertEquals(ServerAddress.NotHttps, parseServerAddress("http://localhost:25600", allowsHttp = { false }))
    }

    @Test fun `ignores spaces and invisible characters`() {
        for (input in listOf("https:// komga.example.com", "komga. example.com", "\u200Bkomga.example.com\u200B", "komga.example.com\u00A0")) {
            assertUrl("https://komga.example.com", input)
        }
    }

    @Test fun `understands a mistyped https`() {
        for (start in listOf("Https://", "https:", "https:/", "https//", "https;//", "https:\\\\", "https://https://")) {
            assertUrl("https://komga.example.com:25600", "${start}komga.example.com:25600")
        }
        assertEquals(ServerAddress.NotHttps, parse("http:/192.168.1.20:25600"))
        assertEquals(ServerAddress.NotHttps, parse("https://http://192.168.1.20:25600"))
    }

    @Test fun `accepts home network names`() {
        assertUrl("https://nas:25600", "nas:25600")
        assertUrl("https://my_server:25600", "My_Server:25600")
        assertUrl("https://my_server.lan/komga", "my_server.lan/komga/")
        assertUrl("https://192.168.1.20:25600", "192.168.1.20:25600")
        assertUrl("https://https.example.com", "https.example.com")
    }

    @Test fun `accepts names with other letters`() {
        assertUrl("https://xn--mnchen-3ya.de/komga", "https://München.de/komga")
        assertUrl("https://xn--bcher-kva.example.com:8443", "bücher.example.com:8443")
        assertUrl("https://xn--mnchen-3ya.de", "mu\u0308nchen.de") // The same letter, typed as two characters.
    }

    @Test fun `never turns a name into another site's`() {
        for (input in listOf("straße.de", "faß.example.com", "βόλος.com", "evil.c\u2100.example.com")) {
            assertEquals(input, ServerAddress.Invalid, parse(input))
        }
        assertUrl("https://xn--strae-oqa.de", "xn--strae-oqa.de")
    }

    @Test(timeout = 5_000) fun `gives up on very long text`() {
        for (input in listOf("a".repeat(100_000) + "!", "https://".repeat(10_000), "a.".repeat(50_000))) {
            assertEquals(ServerAddress.Invalid, parse(input))
        }
    }

    @Test fun `says when nothing was typed`() {
        for (input in listOf("", "   ", "\u200B")) assertEquals(ServerAddress.Missing, parse(input))
    }

    @Test fun `rejects what isn't an address`() {
        val inputs = listOf(
            "what!", "ftp://example.com", "https://", "https://user:pass@example.com", "user@my_server",
            "192.168.1.20.25600", "192.168.1.20;25600", "example.com:99999", "my_server:99999",
            "a".repeat(64), "a.".repeat(127) + "com", "https://[fe80::1%25wlan0]:25600", "//nas/?a=://",
            "ü".repeat(64) + ".de", "münchen.de:99999",
        )
        for (input in inputs) {
            assertEquals(input, ServerAddress.Invalid, parse(input))
        }
    }

    @Test fun `the key never shows in text`() = assertFalse("secret" in KomgaServer("https://example.com", "secret").toString())
}
