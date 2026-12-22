package io.github.andr3w7911.hitokoma

import android.graphics.Bitmap
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A Komga server with one library. Its first series has a book with three pages, one that Komga couldn't read and a novel.
 * The second is manga, read from right to left. The third comes in a second slice of the list.
 */
class FakeKomga(private val apiKey: String) {
    /** Paths of the images the app asked for. */
    val images = CopyOnWriteArrayList<String>()

    /** Paths of the images that were sent. The rest failed, or the app already had them. */
    val sentImages = CopyOnWriteArrayList<String>()

    /** Paths of images to answer with a damaged file, once each. */
    val damagedOnce = CopyOnWriteArrayList<String>()

    /** Paths of images to answer with "not found", once each. */
    val missingOnce = CopyOnWriteArrayList<String>()

    /** How often the image at a path has changed. */
    val imageVersions = ConcurrentHashMap<String, Int>()

    /** False for a user without the `PAGE_STREAMING` role, who can only browse. */
    @Volatile
    var mayReadPages = true

    /** What every request fails with, if set. */
    @Volatile
    var failure: IOException? = null

    val engine = MockEngine { request ->
        failure?.let { throw it }
        val path = request.url.encodedPath
        val isPage = path.substringBeforeLast('/').endsWith("/pages")
        when {
            request.headers["X-API-Key"] != apiKey -> respondError(HttpStatusCode.Unauthorized)
            path.endsWith("/thumbnail") || isPage -> {
                images += path
                val etag = "\"${imageVersions[path] ?: 0}\""
                when {
                    isPage && !mayReadPages -> respondError(HttpStatusCode.Forbidden)
                    // What Komga does for a PDF book.
                    request.headers[HttpHeaders.Accept] != "image/*" ->
                        respond("%PDF-1.6", headers = headersOf(HttpHeaders.ContentType, "application/pdf"))
                    missingOnce.remove(path) -> respondError(HttpStatusCode.NotFound)
                    damagedOnce.remove(path) -> respond("damaged", headers = headersOf(HttpHeaders.ContentType, "image/png"))
                    request.headers[HttpHeaders.IfNoneMatch] == etag -> respond("", HttpStatusCode.NotModified)
                    else -> {
                        sentImages += path
                        respond(
                            png(width = 20 + (imageVersions[path] ?: 0)),
                            headers = headersOf(HttpHeaders.ContentType to listOf("image/png"), HttpHeaders.ETag to listOf(etag)),
                        )
                    }
                }
            }
            else -> {
                // Searches say what they're looking for in the body.
                val id = Regex(""""(?:libraryId|seriesId)":\{"operator":"is","value":"(\w+)"""")
                    .find(request.body.toByteArray().decodeToString())
                val question = listOfNotNull(path, id?.value?.substringBefore(':')?.trim('"'), id?.groupValues?.get(1), request.url.parameters["page"])
                val answer = answers[question.joinToString(" ")]
                when {
                    answer != null -> respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))
                    path.endsWith("/list") ->
                        respond("""{"content":[],"last":true}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))
                    else -> respondError(HttpStatusCode.NotFound)
                }
            }
        }
    }

    private val answers = mapOf(
        "/api/v2/users/me" to """{"id":"1","email":"me@example.com","roles":["USER"]}""",
        "/api/v1/libraries" to """[{"id":"lib","name":"Comics","unavailable":false}]""",
        "/api/v1/series/list libraryId lib 0" to
            """{"content":[
                {"id":"ser","booksCount":2,"metadata":{"title":"Space / Patrol?","readingDirection":"LEFT_TO_RIGHT"}},
                {"id":"manga","booksCount":3,"metadata":{"title":"Manga","readingDirection":"RIGHT_TO_LEFT"}}
            ],"last":false}""",
        "/api/v1/series/list libraryId lib 1" to
            """{"content":[{"id":"zebra","booksCount":1,"metadata":{"title":"Zebra","readingDirection":""}}],"last":true}""",
        "/api/v1/books/list seriesId ser 0" to
            """{"content":[
                {"id":"one","seriesId":"ser","media":{"status":"READY","pagesCount":3},"metadata":{"title":"Issue 1","number":"1"}},
                {"id":"two","seriesId":"ser","media":{"status":"ERROR","pagesCount":0},"metadata":{"title":"Issue 2","number":"2"}},
                {"id":"novel","seriesId":"ser","media":{"status":"READY","pagesCount":312,"mediaProfile":"EPUB","epubDivinaCompatible":false},"metadata":{"title":"Novel","number":"3"}}
            ],"last":true}""",
        "/api/v1/books/list seriesId manga 0" to
            """{"content":[
                {"id":"volume","seriesId":"manga","media":{"status":"READY","pagesCount":3},"metadata":{"title":"Volume 1","number":"1"}}
            ],"last":true}""",
        "/api/v1/books/one/pages" to THREE_PAGES,
        "/api/v1/books/volume/pages" to THREE_PAGES,
    )

    private fun png(width: Int): ByteArray = ByteArrayOutputStream().use { out ->
        Bitmap.createBitmap(width, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
    }

    private companion object {
        const val THREE_PAGES =
            """[{"number":1,"mediaType":"image/png"},{"number":2,"mediaType":"image/png"},{"number":3,"mediaType":"image/png"}]"""
    }
}
