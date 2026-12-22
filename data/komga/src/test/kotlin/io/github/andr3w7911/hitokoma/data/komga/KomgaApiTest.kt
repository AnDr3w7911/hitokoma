package io.github.andr3w7911.hitokoma.data.komga

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.get
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class KomgaApiTest {
    private val requests = mutableListOf<HttpRequestData>()
    private var status = HttpStatusCode.OK
    private var body = "{}"
    private var failure: IOException? = null
    private var headers = headersOf(HttpHeaders.ContentType, "application/json")

    private val server = KomgaServer("https://example.com/komga", "secret")
    private val http = komgaHttpClient(
        MockEngine { request ->
            requests += request
            failure?.let { throw it }
            respond(body, status, headers)
        },
    ) { server }
    private val api = KomgaApi(http) { server }

    @Test fun `signs in with the candidate's address and key`() = runTest {
        body = """{"id":"1","email":"me@example.com","roles":["USER"],"somethingNew":true}"""
        val user = api.signIn(KomgaServer("https://other.example.com", "candidate"))
        assertEquals("1", user.id)
        assertEquals("https://other.example.com/api/v2/users/me", requests.single().url.toString())
        assertEquals(listOf("candidate"), requests.single().headers.getAll(API_KEY_HEADER))
    }

    @Test fun `lists series that aren't deleted, by title`() = runTest {
        body = """{"content":[{"id":"0A","booksCount":3,"booksUnreadCount":1,"metadata":{"title":"Berserk","readingDirection":"RIGHT_TO_LEFT"}}],"last":true}"""
        val slice = api.series("lib", index = 2)
        assertTrue(slice.last)
        assertTrue(slice.content.single().rightToLeft)
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/komga/api/v1/series/list", request.url.encodedPath)
        assertEquals("2", request.url.parameters["page"])
        assertEquals("50", request.url.parameters["size"])
        assertEquals("metadata.titleSort,asc", request.url.parameters["sort"])
        assertEquals(
            Json.parseToJsonElement("""{"condition":{"allOf":[{"libraryId":{"operator":"is","value":"lib"}},{"deleted":{"operator":"isFalse"}}]}}"""),
            Json.parseToJsonElement(request.body.toByteArray().decodeToString()),
        )
        assertEquals("application/json", request.body.contentType.toString())
    }

    @Test fun `reads books that are unread, unfinished or not ready`() = runTest {
        body = """{"content":[
            {"id":"a","seriesId":"s","media":{"status":"READY","pagesCount":24},"metadata":{"title":"One","number":"1"}},
            {"id":"b","seriesId":"s","media":{"status":"READY","pagesCount":312,"mediaProfile":"EPUB","epubDivinaCompatible":false},"metadata":{"title":"Novel","number":"2"},"readProgress":null},
            {"id":"c","seriesId":"s","media":{"status":"ERROR","pagesCount":9},"metadata":{"title":"Three","number":"3"},"readProgress":{"page":4,"completed":false}}
        ],"last":false}"""
        val books = api.books("s", index = 0).content
        assertEquals(listOf(true, false, false), books.map { it.hasPages })
        assertNull(books[0].readProgress)
        assertEquals(4, books[2].readProgress?.page)
    }

    @Test fun `lists books that aren't deleted, in order`() = runTest {
        body = """{"content":[],"last":true}"""
        api.books("ser", index = 1)
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/komga/api/v1/books/list", request.url.encodedPath)
        assertEquals("1", request.url.parameters["page"])
        assertEquals("50", request.url.parameters["size"])
        assertEquals("metadata.numberSort,asc", request.url.parameters["sort"])
        assertEquals(
            Json.parseToJsonElement("""{"condition":{"allOf":[{"seriesId":{"operator":"is","value":"ser"}},{"deleted":{"operator":"isFalse"}}]}}"""),
            Json.parseToJsonElement(request.body.toByteArray().decodeToString()),
        )
    }

    @Test fun `reads ebooks made of images`() = runTest {
        body = """{"content":[
            {"id":"a","seriesId":"s","media":{"status":"READY","pagesCount":24,"mediaProfile":"EPUB","epubDivinaCompatible":true},"metadata":{"title":"One"}}
        ],"last":true}"""
        assertTrue(api.books("s", index = 0).content.single().hasPages)
    }

    @Test fun `explains answers it can't make sense of`() {
        headers = headersOf(HttpHeaders.ContentType, "html")
        assertThrows(KomgaException.UnexpectedAnswer::class.java) { runBlocking { api.libraries() } }
    }

    @Test fun `passes on that the local network is blocked`() {
        failure = LocalNetworkException(IOException("timeout"))
        assertThrows(KomgaException.LocalNetworkBlocked::class.java) { runBlocking { api.libraries() } }
    }

    @Test fun `asks for images as images, and for the rest as JSON`() = runTest {
        body = "[]"
        http.get(api.pageUrl("b", KomgaPage(1, "image/jpeg")))
        api.pages("b")
        assertEquals(listOf("image/*", "application/json"), requests.map { it.headers[HttpHeaders.Accept] })
    }

    @Test fun `asks for JPEG only when Android can't show the format`() {
        val base = "https://example.com/komga/api/v1/books/b/pages"
        assertEquals("$base/1", api.pageUrl("b", KomgaPage(1, "image/webp")))
        assertEquals("$base/2?convert=jpeg", api.pageUrl("b", KomgaPage(2, "image/jxl")))
    }

    @Test fun `image requests carry the key, but only to the server`() = runTest {
        http.get(api.bookCoverUrl("b"))
        http.get("https://example.com/elsewhere")
        http.get("https://example.com.evil.test/komga/api/v1/libraries")
        http.get("https://example.com:8443/komga/api/v1/libraries")
        assertEquals(listOf("secret", null, null, null), requests.map { it.headers[API_KEY_HEADER] })
    }

    @Test fun `doesn't follow redirects`() = runTest {
        status = HttpStatusCode.Found
        headers = headersOf(HttpHeaders.Location, "https://login.example.net/")
        assertFails<KomgaException.UnexpectedAnswer>()
        assertEquals(1, requests.size)
    }

    @Test fun `tells failures apart`() {
        status = HttpStatusCode.Unauthorized
        assertFails<KomgaException.KeyRejected>()
        status = HttpStatusCode.Forbidden
        assertFails<KomgaException.NotAllowed>()
        status = HttpStatusCode.NotFound
        assertFails<KomgaException.NotFound>()
        status = HttpStatusCode.BadGateway
        assertEquals(502, assertFails<KomgaException.ServerError>().status)
        status = HttpStatusCode.OK
        body = "<html>Welcome to nginx</html>"
        assertFails<KomgaException.UnexpectedAnswer>()
        failure = IOException("no route to host")
        assertFalse("secret" in assertFails<KomgaException.Unreachable>().stackTraceToString())
    }

    private inline fun <reified E : KomgaException> assertFails(): E =
        assertThrows(E::class.java) { runBlocking { api.libraries() } }
}
