package io.github.andr3w7911.hitokoma

import android.graphics.Bitmap
import android.graphics.Color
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
import io.ktor.http.decodeURLPart
import io.ktor.http.headers
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentSkipListMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * A Komga server with one library, and one that's unavailable. Its first series has a book with three pages, one that Komga couldn't read and a novel.
 * The second is manga, read from right to left. The third comes in a second slice of the list, and its book has one page.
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

    /** Paths of images that Komga only sends once this completes. */
    val slowImages = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    /** How often the image at a path has changed. */
    val imageVersions = ConcurrentHashMap<String, Int>()

    /** What every page looks like, for tests where that matters. Otherwise pages are tiny and blank. */
    @Volatile
    var pageImage: ByteArray? = null

    /** The `If-Modified-Since` header of each request for a page the app had saved. */
    val pagesSavedSince = CopyOnWriteArrayList<String>()

    /** False for a user without the `PAGE_STREAMING` role, who can only browse. */
    @Volatile
    var mayReadPages = true

    private class Book(
        val id: String,
        val seriesId: String,
        @Volatile var title: String,
        @Volatile var pages: Int,
        val status: String = "READY",
        val profile: String = "DIVINA",
    ) {
        /** An ebook made of text has none, although Komga estimates a number. */
        val pagesToShow get() = if (profile == "EPUB") 0 else pages

        /** How often it got another file. */
        @Volatile
        var replaced = 0
    }

    private class Series(
        val id: String,
        val title: String,
        val direction: String = "",
        @Volatile var libraryId: String = "lib",
    )

    /** The libraries the user can see, by ID. Komga doesn't say so if one is gone, but has nothing in it. */
    val libraries = ConcurrentSkipListMap(mapOf("lib" to "Comics", "usb" to "USB stick"))

    /** Komga looks up the recent series right away, but answers only once this completes. */
    @Volatile
    var readyToListRecent = CompletableDeferred(Unit)

    /** How often the app asked for the recent series. */
    @Volatile
    var recentAsked = 0
        private set

    /** Komga lists the libraries only once this completes. */
    @Volatile
    var readyToList = CompletableDeferred(Unit)

    /** Puts a series in another library. At first they're all in the one called Comics. */
    fun moveSeries(id: String, libraryId: String) {
        series.first { it.id == id }.libraryId = libraryId
    }

    private val series = CopyOnWriteArrayList(listOf(
        Series("ser", "Space / Patrol?", direction = "LEFT_TO_RIGHT"),
        Series("manga", "Manga", direction = "RIGHT_TO_LEFT"),
        Series("zebra", "Zebra"),
    ))

    /** Adds many series to a library, called "Series 1" and so on, with a book in each that's called "Book 1" and so on. */
    fun fillLibrary(id: String, count: Int, ofText: Boolean = false) {
        series += (1..count).map { Series("$id$it", "Series $it", libraryId = id) }
        books += (1..count).map { Book("$id$it-book", "$id$it", "Book $it", pages = 1, profile = if (ofText) "EPUB" else "DIVINA") }
    }

    /** When books came out, by their ID. Komga doesn't know that of the others. */
    val releaseDates = ConcurrentHashMap<String, LocalDate>()

    /** The IDs of series whose files changed after every series was added, the latest last. */
    val updatedSeries = CopyOnWriteArrayList<String>()

    /** The IDs of the books in each read list, by its name, which is also its ID. */
    val readLists = ConcurrentSkipListMap<String, List<String>>()

    /** How often the app asked for random series. */
    @Volatile
    var randomPicks = 0
        private set

    private val books = CopyOnWriteArrayList(listOf(
        Book("one", "ser", "Issue 1", pages = 3),
        Book("two", "ser", "Issue 2", pages = 0, status = "ERROR"),
        Book("novel", "ser", "Novel", pages = 312, profile = "EPUB"),
        Book("volume", "manga", "Volume 1", pages = 3),
        Book("volume2", "manga", "Volume 2", pages = 180),
        Book("volume3", "manga", "Volume 3", pages = 190),
        Book("strip", "zebra", "Strip", pages = 1),
    ))

    /** Where books are in their series, by their ID, if that isn't simply the order above. */
    val numbers = ConcurrentHashMap<String, Float>()

    private val Book.number get() = numbers[id] ?: (books.filter { it.seriesId == seriesId }.indexOf(this) + 1f)

    /** Books and series whose files are gone. Komga keeps them until its trash is emptied. */
    val deleted = CopyOnWriteArrayList<String>()

    fun rename(bookId: String, title: String) {
        books.first { it.id == bookId }.title = title
    }

    /** Puts a file with another number of [pages] in a book's place. Komga then moves the saved page. */
    fun replaceFile(bookId: String, pages: Int) {
        books.first { it.id == bookId }.let {
            it.pages = pages
            it.replaced++
        }
        progress.computeIfPresent(bookId) { _, saved -> saved.copy(page = if (saved.completed) pages else 1) }
    }

    data class Progress(val page: Int, val completed: Boolean = false) {
        /** Every save changes it, also of the same page. */
        val lastModified: Instant = Instant.ofEpochSecond(saves.incrementAndGet())
    }

    /** How far the user has read each book, by its ID. Tests can change it, as another device would. */
    val progress = ConcurrentHashMap(mapOf("volume2" to Progress(42), "volume3" to Progress(190, completed = true)))

    /** The book and page of every change to [progress] that the app sent, in order. No page means unread, the last one read. */
    val sentProgress = CopyOnWriteArrayList<Pair<String, Int?>>()

    /** False if changing how far a book was read fails, although everything else works. */
    @Volatile
    var savesProgress = true

    /** The book of every change to [progress] that arrived, whether it was made or not. */
    val toldToSave = CopyOnWriteArrayList<String>()

    /** Komga changes how far a book was read only once this completes. */
    @Volatile
    var readyToSave = CompletableDeferred(Unit)

    /** False if asking for a single book fails, although everything else works. */
    @Volatile
    var knowsProgress = true

    /** The books the app asked for one at a time, by their ID. */
    val toldAbout = CopyOnWriteArrayList<String>()

    /** Komga looks a single book up right away, but answers only once this completes. */
    @Volatile
    var readyToTell = CompletableDeferred(Unit)

    /** Komga looks a single series up right away, but answers only once this completes. */
    @Volatile
    var readyToTellSeries = CompletableDeferred(Unit)

    /** The series the app asked for one at a time, by their ID. */
    val toldAboutSeries = CopyOnWriteArrayList<String>()

    /** Komga looks up a list of books right away, but answers only once this completes. */
    @Volatile
    var readyToListBooks = CompletableDeferred(Unit)

    /** Every search for a text that the app asked for, as it was sent. There's one for each kind of result. */
    val searches = CopyOnWriteArrayList<String>()

    /** Searches that Komga looks up right away, but answers only once this completes. */
    val slowSearches = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    /** What every request fails with, if set. */
    @Volatile
    var failure: IOException? = null

    /** False for another kind of server, which has nothing at Komga's addresses. */
    @Volatile
    var isKomga = true

    /** The server is starting: it can't find a book or a read list until it was asked for one this many times. */
    val lookupsUntilReady = AtomicInteger()
    private val lookup = Regex("/api/v1/(books|readlists)/[^/]+")

    /** The paths Komga has a problem with. */
    val broken = CopyOnWriteArrayList<String>()

    /** What every request for an image fails with, if set. */
    @Volatile
    var imageFailure: IOException? = null

    val engine = MockEngine { request ->
        // For an image that may only come from the phone. OkHttp gives this answer itself, without asking the server.
        if ("only-if-cached" in request.headers[HttpHeaders.CacheControl].orEmpty()) {
            return@MockEngine respondError(HttpStatusCode.GatewayTimeout)
        }
        failure?.let { throw it }
        val path = request.url.encodedPath
        val isPage = path.substringBeforeLast('/').endsWith("/pages")
        val signedIn = request.headers[HttpHeaders.Authorization] == BASIC_LOGIN ||
            acceptsKeys && keys.values.any { it.secret == request.headers["X-API-Key"] }
        when {
            !isKomga -> respondError(HttpStatusCode.NotFound)
            request.method == HttpMethod.Get && lookup.matches(path) && lookupsUntilReady.getAndUpdate { maxOf(it - 1, 0) } > 0 ->
                respondError(HttpStatusCode.NotFound)
            // The rest is Komga's web page, whatever the address, and it doesn't need the key.
            !path.startsWith("/api/") && request.method == HttpMethod.Get ->
                respond("<!doctype html><title>Komga</title>", headers = headersOf(HttpHeaders.ContentType, "text/html;charset=UTF-8"))
            !path.startsWith("/api/") -> respondError(HttpStatusCode.MethodNotAllowed)
            !signedIn -> respondError(HttpStatusCode.Unauthorized)
            path in broken -> respondError(HttpStatusCode.InternalServerError)
            path == KEYS -> makeKey(request)
            path.startsWith("$KEYS/") && request.method == HttpMethod.Delete -> when {
                !mayRemoveKeys -> respondError(HttpStatusCode.InternalServerError)
                keys.remove(path.substringAfterLast('/')) != null -> respond("", HttpStatusCode.NoContent)
                else -> respondError(HttpStatusCode.NotFound)
            }
            path.endsWith("/thumbnail") || isPage -> {
                images += path
                slowImages[path]?.await()
                // Komga never gets done with the cover of a read list without books.
                if (readLists.any { (name, ids) -> ids.isEmpty() && path == "$READ_LISTS/$name/thumbnail" }) awaitCancellation()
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
                            pageImage?.takeIf { isPage } ?: png(20 + (imageVersions[path] ?: 0), if (isPage) Color.TRANSPARENT else Color.BLUE),
                            headers = headers {
                                append(HttpHeaders.ContentType, "image/png")
                                append(HttpHeaders.ETag, etag)
                                if (isPage) append(HttpHeaders.LastModified, LAST_MODIFIED)
                            },
                        )
                    }
                }
            }
            path == "/api/v1/libraries" -> {
                readyToList.await()
                respondJson(
                    libraries.map { (id, name) -> """{"id":"$id","name":"$name","unavailable":${id == "usb"}}""" }.joinToString(",", "[", "]"),
                )
            }
            path == READ_LISTS -> {
                val isTooLong = request.url.encodedPathAndQuery.length > 8000
                if (isTooLong) respondError(HttpStatusCode.BadRequest) else respondJson(findReadLists(request))
            }
            path.startsWith("$READ_LISTS/") -> {
                val parts = path.removePrefix("$READ_LISTS/").split('/').map { it.decodeURLPart() }
                val name = parts.first()
                val ids = readLists[name]
                val answer = when {
                    ids == null -> null
                    parts.size == 1 -> readListJson(name, ids)
                    parts.last() == "next" -> nextInReadList(ids, bookId = parts[2])?.toJson()
                    else -> findBooksInReadList(request, ids)
                }
                if (answer != null) respondJson(answer) else respondError(HttpStatusCode.NotFound)
            }
            path == "$SERIES/list" -> {
                val answer = findSeries(request)
                if (request.url.parameters["sort"] == "lastModified,desc") {
                    val ready = readyToListRecent
                    recentAsked++
                    ready.await()
                }
                respondJson(answer)
            }
            path == "$BOOKS/list" -> {
                val answer = findBooks(request)
                readyToListBooks.await()
                respondJson(answer)
            }
            path == "$BOOKS/ondeck" -> respondJson(slice(request, booksOnDeck(request).map { it.toJson() }))
            path.startsWith("$BOOKS/") -> answerAboutBook(request)
            path.startsWith("$SERIES/") -> {
                val one = series.find { path == "$SERIES/${it.id}" } ?: return@MockEngine respondError(HttpStatusCode.NotFound)
                val answer = one.toJson()
                val ready = readyToTellSeries
                toldAboutSeries += one.id
                ready.await()
                respondJson(answer)
            }
            else -> {
                val answer = answers[path]
                if (answer != null) respondJson(answer) else respondError(HttpStatusCode.NotFound)
            }
        }
    }

    private fun MockRequestHandleScope.respondJson(answer: String) =
        respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))

    /** The part of these [items] that the app asked for, or one of another [size]. */
    private fun slice(request: HttpRequestData, items: List<String>, size: Int? = null): String {
        val slices = items.chunked(size ?: request.url.parameters["size"]!!.toInt())
        val index = request.url.parameters["page"]?.toInt() ?: 0
        val content = slices.getOrNull(index).orEmpty().joinToString(",", "[", "]")
        return """{"content":$content,"last":${index >= slices.lastIndex},"totalElements":${items.size}}"""
    }

    /** The values a search asks for, by field, or "not" and one it doesn't want. All of them leave out what's deleted. */
    private suspend fun HttpRequestData.where(): Map<String, String> {
        val condition = Json.parseToJsonElement(body.toByteArray().decodeToString()).jsonObject.getValue("condition")
        val fields = condition.jsonObject.getValue("allOf").jsonArray.flatMap { it.jsonObject.entries }
        check(fields.any { it.key == "deleted" })
        return fields.filter { it.key !in listOf("deleted", "anyOf") }.associate { (field, how) ->
            val value = how.jsonObject.getValue("value").jsonPrimitive.content
            field to if (how.jsonObject.getValue("operator").jsonPrimitive.content == "isNot") "not $value" else value
        }
    }

    /** The number in their series from which a search looks for books, or null for all of them. */
    private suspend fun HttpRequestData.fromNumber(): Float? {
        val condition = Json.parseToJsonElement(body.toByteArray().decodeToString()).jsonObject.getValue("condition")
        val either = condition.jsonObject.getValue("allOf").jsonArray.firstNotNullOfOrNull { it.jsonObject["anyOf"] } ?: return null
        val numbers = either.jsonArray.map { it.jsonObject.getValue("numberSort").jsonObject }
        check(numbers.map { it.getValue("operator").jsonPrimitive.content } == listOf("is", "greaterThan"))
        return numbers.map { it.getValue("value").jsonPrimitive.float }.distinct().single()
    }

    /** Whether something with this [status] has the one a search asks for, if any. */
    private fun hasStatus(status: String, wanted: String?) = when (wanted) {
        null -> true
        "not READ" -> status != "READ"
        "UNREAD", "IN_PROGRESS", "READ" -> status == wanted
        else -> error("Can't look for $wanted")
    }

    private fun readStatus(book: Book) = when (progress[book.id]?.completed) {
        null -> "UNREAD"
        true -> "READ"
        false -> "IN_PROGRESS"
    }

    /** In between, a series is in progress, even if none of its books is. One without books is unread. */
    private fun readStatus(series: Series): String {
        val ofBooks = books.filter { it.seriesId == series.id }.map(::readStatus).distinct()
        return ofBooks.singleOrNull() ?: if (ofBooks.isEmpty()) "UNREAD" else "IN_PROGRESS"
    }

    /** The text a search is for, if any, or else null. */
    private suspend fun HttpRequestData.text(): String? =
        Json.parseToJsonElement(body.toByteArray().decodeToString()).jsonObject["fullTextSearch"]?.jsonPrimitive?.content

    /** Gives this [answer] to a search for a [text] as soon as Komga is ready for that. */
    private suspend fun answerSearch(text: String?, answer: String): String {
        if (text == null) return answer
        searches += text
        slowSearches[text]?.await()
        return answer
    }

    private suspend fun findSeries(request: HttpRequestData): String {
        val where = request.where()
        val text = request.text()
        val search = text?.let { FakeSearch(it, field = "title") }
        // They were added in the order of their titles.
        val found = series.filter {
            it.id !in deleted && it.libraryId in libraries && where["libraryId"] in listOf(null, it.libraryId) && search?.finds(it.title) != false &&
                hasStatus(readStatus(it), where["readStatus"])
        }
        val sort = request.url.parameters["sort"] // The first one. The others only matter for the same date.
        val sorted = when (sort) {
            "metadata.titleSort,asc" -> found
            "createdDate,desc" -> found.reversed()
            "lastModified,desc" -> found.reversed().sortedByDescending { updatedSeries.lastIndexOf(it.id) }
            // The date of its earliest book. Without one, it comes last.
            "booksMetadata.releaseDate,desc" -> found.sortedByDescending { series ->
                books.filter { it.seriesId == series.id }.mapNotNull { releaseDates[it.id] }.minOrNull()
            }
            "readDate,desc" -> found.sortedByDescending { series ->
                books.filter { it.seriesId == series.id }.mapNotNull { progress[it.id]?.lastModified }.maxOrNull() ?: Instant.MIN
            }
            "random,asc" -> found.also { randomPicks++ }
            null if search != null -> found
            else -> error("Can't sort by $sort")
        }
        // The list by title comes in two slices.
        return answerSearch(text, slice(request, sorted.map { it.toJson() }, size = if (sort == "metadata.titleSort,asc") 2 else null))
    }

    private fun Series.toJson(): String {
        val saved = books.filter { it.seriesId == id }.map { progress[it.id] }
        val read = saved.count { it?.completed == true }
        val started = saved.count { it?.completed == false }
        val counts = """"booksCount":${saved.size},"booksReadCount":$read,"booksInProgressCount":$started,"booksUnreadCount":${saved.size - read - started}"""
        return """{"id":"$id","libraryId":"$libraryId",$counts,"metadata":{"title":"$title","readingDirection":"$direction"}}"""
    }

    private suspend fun findBooks(request: HttpRequestData): String {
        val where = request.where()
        val text = request.text()
        val search = text?.let { FakeSearch(it, field = "title") }
        val fromNumber = request.fromNumber()
        val found = books.filter { book ->
            book.id !in deleted && search?.finds(book.title) != false &&
                book.libraryId in libraries && where["libraryId"] in listOf(null, book.libraryId) &&
                where["seriesId"] in listOf(null, book.seriesId) &&
                where["mediaStatus"] in listOf(null, book.status) &&
                hasStatus(readStatus(book), where["readStatus"]) && (fromNumber == null || book.number >= fromNumber)
        }
        val sorted = when (val sort = request.url.parameters["sort"]) {
            "metadata.numberSort,asc" -> found.sortedBy { it.number }
            "series,metadata.numberSort,asc" -> found
            "createdDate,desc" -> found.reversed()
            "metadata.releaseDate,desc" -> found.sortedByDescending { releaseDates[it.id] } // Without a date, it comes last.
            "readProgress.readDate,desc" -> found.sortedByDescending { progress.getValue(it.id).lastModified }
            null if search != null -> found
            else -> error("Can't sort by $sort")
        }
        return answerSearch(text, slice(request, sorted.map { it.toJson() }))
    }

    private val Book.libraryId get() = series.first { it.id == seriesId }.libraryId

    /** With a library, only those that have a book in it. They still have the IDs of all their books. */
    private suspend fun findReadLists(request: HttpRequestData): String {
        val text = request.url.parameters["search"]
        val search = text?.let { FakeSearch(it, field = "name") }
        check(request.url.parameters["sort"] == if (search == null) "name,asc" else null)
        val library = request.url.parameters["library_id"]
        val found = readLists.filter { (name, ids) ->
            search?.finds(name) != false && (library == null || books.any { it.id in ids && it.libraryId == library })
        }
        return answerSearch(text, slice(request, found.map { (name, ids) -> readListJson(name, ids) }))
    }

    private fun readListJson(name: String, ids: List<String>) =
        """{"id":"$name","name":"$name","bookIds":${ids.joinToString(",", "[", "]") { "\"$it\"" }}}"""

    /** Also finds a deleted book. At the end of the list, and for a book that isn't in it, the answer is "not found". */
    private fun nextInReadList(ids: List<String>, bookId: String): Book? =
        ids.getOrNull(ids.indexOf(bookId).takeIf { it >= 0 }?.plus(1) ?: return null)?.let { id -> books.first { it.id == id } }

    /** In the order of the read list, whatever the app asks for. */
    private fun findBooksInReadList(request: HttpRequestData, ids: List<String>): String {
        check(request.url.parameters["deleted"] == "false")
        return slice(request, (ids - deleted.toSet()).map { id -> books.first { it.id == id }.toJson() })
    }

    /**
     * The first unread book of each series with a finished book and none in progress, in one library or in all. That can be
     * a deleted one.
     */
    private fun booksOnDeck(request: HttpRequestData) = books
        .filter { it.libraryId in libraries && request.url.parameters["library_id"] in listOf(null, it.libraryId) }
        .groupBy { it.seriesId }.values
        .filter { series -> series.any { progress[it.id]?.completed == true } && series.none { progress[it.id]?.completed == false } }
        .mapNotNull { series -> series.find { progress[it.id] == null } }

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

    private suspend fun MockRequestHandleScope.answerAboutBook(request: HttpRequestData): HttpResponseData {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val (id, what) = request.url.encodedPath.removePrefix("$BOOKS/").split('/') + ""
        val book = books.find { it.id == id } ?: return respondError(HttpStatusCode.NotFound)
        if (what == "read-progress") {
            toldToSave += id
            readyToSave.await()
        }
        return when (what) {
            "" -> {
                val answer = book.toJson()
                val ready = readyToTell
                toldAbout += id
                ready.await()
                if (knowsProgress) respond(answer, headers = json) else respondError(HttpStatusCode.InternalServerError)
            }
            "pages" -> respond((1..book.pagesToShow).joinToString(",", "[", "]") { """{"number":$it,"mediaType":"image/png"}""" }, headers = json)
            "read-progress" if !savesProgress -> respondError(HttpStatusCode.InternalServerError)
            "read-progress" if request.method == HttpMethod.Delete -> {
                progress.remove(id)
                sentProgress += id to null
                respond("", HttpStatusCode.NoContent)
            }
            "read-progress" if request.method == HttpMethod.Patch -> {
                val change = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
                val read = change["completed"]?.jsonPrimitive?.boolean == true
                val page = if (read) book.pages else change.getValue("page").jsonPrimitive.int
                if (page !in 1..book.pagesToShow) return respondError(HttpStatusCode.BadRequest)
                progress[id] = Progress(page, completed = page == book.pages)
                sentProgress += id to page
                respond("", HttpStatusCode.NoContent)
            }
            else -> respondError(HttpStatusCode.NotFound)
        }
    }

    private fun Book.toJson(): String {
        val media = """{"status":"$status","pagesCount":$pages,"mediaProfile":"$profile","epubDivinaCompatible":false}"""
        val saved = progress[id]?.let {
            """{"page":${it.page},"completed":${it.completed},"lastModified":"${it.lastModified}"}"""
        }
        val series = """"libraryId":"$libraryId","seriesId":"$seriesId","seriesTitle":"${series.first { it.id == seriesId }.title}""""
        return """{"id":"$id",$series,"media":$media,"metadata":{"title":"$title","numberSort":$number},"readProgress":$saved,"deleted":${id in deleted},"fileLastModified":"${Instant.ofEpochSecond(replaced.toLong())}"}"""
    }

    private val answers = mapOf(
        "/api/v2/users/me" to """{"id":"1","email":"me@example.com","roles":["USER"]}""",
    )

    private fun png(width: Int, color: Int): ByteArray = ByteArrayOutputStream().use { out ->
        val image = Bitmap.createBitmap(width, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        image.compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
    }

    companion object {
        const val EMAIL = "me@example.com"
        const val PASSWORD = " café ü" // Komga only understands such letters in UTF-8. The space is part of it too.
        const val OWN_KEY = "Made by the user"
        private const val KEYS = "/api/v2/users/me/api-keys"
        private const val BOOKS = "/api/v1/books"
        private const val SERIES = "/api/v1/series"
        private const val READ_LISTS = "/api/v1/readlists"
        private val BASIC_LOGIN = "Basic " + Base64.getEncoder().encodeToString("$EMAIL:$PASSWORD".encodeToByteArray())
        private val saves = AtomicLong()
        const val LAST_MODIFIED = "Mon, 21 Dec 2026 08:00:00 GMT"
    }
}
