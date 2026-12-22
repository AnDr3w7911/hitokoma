package io.github.andr3w7911.hitokoma

import android.graphics.Bitmap
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headers
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A Komga server with one library, and one that's unavailable. Its first series has a book with three pages, one that Komga couldn't read and a novel.
 * The second is manga, read from right to left. The third comes in a second slice of the list.
 *
 * Its user signs in with [EMAIL] and [PASSWORD], and has made themselves an [apiKey] called [OWN_KEY].
 */
class FakeKomga(apiKey: String) {
    private class Key(val name: String, val secret: String)

    private val keys = ConcurrentHashMap(mapOf("0" to Key(OWN_KEY, apiKey)))

    /** What the user sees in Komga's list of API keys. */
    val keyNames get() = keys.values.map { it.name }.toSet()

    /** False for a user of a demo server. */
    @Volatile
    var mayMakeKeys = true

    /** False for Komga 1.12 to 1.19, which makes keys but doesn't accept them from an app. */
    @Volatile
    var acceptsKeys = true

    /** Completes when the app asks for a new key. */
    val askedForKey = CompletableDeferred<Unit>()

    /** How many keys the app has made, including those it removed again. */
    @Volatile
    var keysMade = 0
        private set

    /** Komga makes no new keys until this completes. */
    @Volatile
    var readyToMakeKeys = CompletableDeferred(Unit)

    /** False if removing a key fails, although everything else works. */
    @Volatile
    var mayRemoveKeys = true

    fun addKey(name: String) {
        keys["id of $name"] = Key(name, "secret of $name")
    }

    /** As if the user removed every key in Komga's web page. */
    fun removeKeys() = keys.clear()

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

    /** The `If-Modified-Since` header of each request for a page the app had saved. */
    val pagesSavedSince = CopyOnWriteArrayList<String>()

    /** False for a user without the `PAGE_STREAMING` role, who can only browse. */
    @Volatile
    var mayReadPages = true

    /** What every request fails with, if set. */
    @Volatile
    var failure: IOException? = null

    /** What every request for an image fails with, if set. */
    @Volatile
    var imageFailure: IOException? = null

    val engine = MockEngine { request ->
        failure?.let { throw it }
        val path = request.url.encodedPath
        val isPage = path.substringBeforeLast('/').endsWith("/pages")
        val signedIn = request.headers[HttpHeaders.Authorization] == BASIC_LOGIN ||
            acceptsKeys && keys.values.any { it.secret == request.headers["X-API-Key"] }
        when {
            !signedIn -> respondError(HttpStatusCode.Unauthorized)
            path == KEYS -> makeKey(request)
            path.startsWith("$KEYS/") && request.method == HttpMethod.Delete -> when {
                !mayRemoveKeys -> respondError(HttpStatusCode.InternalServerError)
                keys.remove(path.substringAfterLast('/')) != null -> respond("", HttpStatusCode.NoContent)
                else -> respondError(HttpStatusCode.NotFound)
            }
            path.endsWith("/thumbnail") || isPage -> {
                images += path
                imageFailure?.let { throw it }
                if (isPage) request.headers[HttpHeaders.IfModifiedSince]?.let { pagesSavedSince += it }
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
                            headers = headers {
                                append(HttpHeaders.ContentType, "image/png")
                                append(HttpHeaders.ETag, etag)
                                if (isPage) append(HttpHeaders.LastModified, LAST_MODIFIED)
                            },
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

    private suspend fun MockRequestHandleScope.makeKey(request: HttpRequestData): HttpResponseData {
        askedForKey.complete(Unit)
        readyToMakeKeys.await()
        if (!mayMakeKeys) return respondError(HttpStatusCode.Forbidden)
        val name = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject.getValue("comment").jsonPrimitive.content
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        if (keyNames.any { it.equals(name, ignoreCase = true) }) {
            return respond("""{"status":400,"error":"Bad Request","message":"ERR_1034","path":"$KEYS"}""", HttpStatusCode.BadRequest, json)
        }
        val id = "made${keysMade + 1}"
        keys[id] = Key(name, "secret-$id")
        keysMade++
        return respond("""{"id":"$id","userId":"1","key":"secret-$id","comment":"$name"}""", headers = json)
    }

    private val answers = mapOf(
        "/api/v2/users/me" to """{"id":"1","email":"me@example.com","roles":["USER"]}""",
        "/api/v1/libraries" to """[{"id":"lib","name":"Comics","unavailable":false},{"id":"usb","name":"USB stick","unavailable":true}]""",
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
                {"id":"volume","seriesId":"manga","media":{"status":"READY","pagesCount":3},"metadata":{"title":"Volume 1","number":"1"}},
                {"id":"volume2","seriesId":"manga","media":{"status":"READY","pagesCount":180},"metadata":{"title":"Volume 2","number":"2"},"readProgress":{"page":42,"completed":false}},
                {"id":"volume3","seriesId":"manga","media":{"status":"READY","pagesCount":190},"metadata":{"title":"Volume 3","number":"3"},"readProgress":{"page":190,"completed":true}}
            ],"last":true}""",
        "/api/v1/books/one/pages" to THREE_PAGES,
        "/api/v1/books/volume/pages" to THREE_PAGES,
    )

    private fun png(width: Int): ByteArray = ByteArrayOutputStream().use { out ->
        Bitmap.createBitmap(width, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
    }

    companion object {
        const val EMAIL = "me@example.com"
        const val PASSWORD = " café ü" // Komga only understands such letters in UTF-8. The space is part of it too.
        const val OWN_KEY = "Made by the user"
        private const val KEYS = "/api/v2/users/me/api-keys"
        private val BASIC_LOGIN = "Basic " + Base64.getEncoder().encodeToString("$EMAIL:$PASSWORD".encodeToByteArray())
        const val LAST_MODIFIED = "Mon, 21 Dec 2026 08:00:00 GMT"
        private const val THREE_PAGES =
            """[{"number":1,"mediaType":"image/png"},{"number":2,"mediaType":"image/png"},{"number":3,"mediaType":"image/png"}]"""
    }
}
