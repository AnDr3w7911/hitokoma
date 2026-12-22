package io.github.andr3w7911.hitokoma

import android.graphics.Bitmap
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A Komga server with one library and two series, the second read from right to left. Each has the same three books: one
 * with three pages, one that Komga couldn't read and a novel.
 */
class FakeKomga(private val apiKey: String) {
    /** Paths of the images the app asked for. */
    val images = CopyOnWriteArrayList<String>()

    /** Paths of images to answer with a damaged file, once each. */
    val damagedOnce = CopyOnWriteArrayList<String>()

    /** Paths of images to answer with "not found", once each. */
    val missingOnce = CopyOnWriteArrayList<String>()

    /** What every request fails with, if set. */
    @Volatile
    var failure: IOException? = null

    val engine = MockEngine { request ->
        failure?.let { throw it }
        val path = request.url.encodedPath
        when {
            request.headers["X-API-Key"] != apiKey -> respondError(HttpStatusCode.Unauthorized)
            path.endsWith("/thumbnail") || path.substringBeforeLast('/').endsWith("/pages") -> {
                images += path
                when {
                    // What Komga does for a PDF book.
                    request.headers[HttpHeaders.Accept] != "image/*" ->
                        respond("%PDF-1.6", headers = headersOf(HttpHeaders.ContentType, "application/pdf"))
                    missingOnce.remove(path) -> respondError(HttpStatusCode.NotFound)
                    damagedOnce.remove(path) -> respond("damaged", headers = headersOf(HttpHeaders.ContentType, "image/png"))
                    else -> respond(png(), headers = headersOf(HttpHeaders.ContentType, "image/png"))
                }
            }
            path in answers -> respond(answers.getValue(path), headers = headersOf(HttpHeaders.ContentType, "application/json"))
            else -> respondError(HttpStatusCode.NotFound)
        }
    }

    private val answers = mapOf(
        "/api/v2/users/me" to """{"id":"1","email":"me@example.com","roles":["USER"]}""",
        "/api/v1/libraries" to """[{"id":"lib","name":"Comics","unavailable":false}]""",
        "/api/v1/series/list" to
            """{"content":[
                {"id":"ser","booksCount":2,"metadata":{"title":"Space / Patrol?","readingDirection":"LEFT_TO_RIGHT"}},
                {"id":"manga","booksCount":3,"metadata":{"title":"Manga","readingDirection":"RIGHT_TO_LEFT"}}
            ],"last":true}""",
        "/api/v1/books/list" to
            """{"content":[
                {"id":"one","seriesId":"ser","media":{"status":"READY","pagesCount":3},"metadata":{"title":"Issue 1","number":"1"}},
                {"id":"two","seriesId":"ser","media":{"status":"ERROR","pagesCount":0},"metadata":{"title":"Issue 2","number":"2"}},
                {"id":"novel","seriesId":"ser","media":{"status":"READY","pagesCount":312,"mediaProfile":"EPUB","epubDivinaCompatible":false},"metadata":{"title":"Novel","number":"3"}}
            ],"last":true}""",
        "/api/v1/books/one/pages" to
            """[{"number":1,"mediaType":"image/png"},{"number":2,"mediaType":"image/png"},{"number":3,"mediaType":"image/png"}]""",
    )

    private fun png(): ByteArray = ByteArrayOutputStream().use { out ->
        Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
    }
}
