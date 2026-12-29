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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Base64

class KomgaApiTest {
    private val requests = mutableListOf<HttpRequestData>()
    private var status = HttpStatusCode.OK
    private var body = "{}"
    private val earlierBodies = ArrayDeque<String>()
    private var failure: IOException? = null
    private var headers = headersOf(HttpHeaders.ContentType, "application/json")

    private val server = KomgaServer("https://example.com/komga", "secret")
    private val http = komgaHttpClient(
        MockEngine { request ->
            requests += request
            failure?.let { throw it }
            respond(earlierBodies.removeFirstOrNull() ?: body, status, headers)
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

    private val login = KomgaLogin("me@example.com", "café ü:€")

    @Test fun `makes a key with the email and password`() = runTest {
        body = """{"id":"0A","userId":"1","key":"made-key","comment":"My phone","createdDate":"2026-12-22T19:52:59Z"}"""
        assertEquals(KomgaServer("https://other.example.com/komga", "made-key", keyId = "0A"), api.createKey("https://other.example.com/komga", login, "My phone"))
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://other.example.com/komga/api/v2/users/me/api-keys", request.url.toString())
        val basic = request.headers[HttpHeaders.Authorization]!!.removePrefix("Basic ")
        assertEquals("me@example.com:café ü:€", Base64.getDecoder().decode(basic).decodeToString())
        assertNull(request.headers[API_KEY_HEADER])
        assertEquals("""{"comment":"My phone"}""", request.body.toByteArray().decodeToString())
        assertEquals("application/json", request.body.contentType.toString())
    }

    @Test fun `gives up on a server that says every name is taken`() {
        status = HttpStatusCode.BadRequest
        body = """{"status":400,"error":"Bad Request","message":"ERR_1034"}"""
        assertThrows(KomgaException.UnexpectedAnswer::class.java) { runBlocking { api.createKey(server.url, login, "My phone") } }
        val names = requests.take(3).map { Json.parseToJsonElement(runBlocking { it.body.toByteArray() }.decodeToString()) }
        assertEquals(listOf("My phone", "My phone (2)", "My phone (3)").map { buildJsonObject { put("comment", it) } }, names)
        requests.clear()
        body = """{"violations":[{"fieldName":"comment","message":"must not be blank"}]}"""
        assertThrows(KomgaException.UnexpectedAnswer::class.java) { runBlocking { api.createKey(server.url, login, "My phone") } }
        assertEquals(1, requests.size)
    }

    @Test fun `keeps the password and the new key out of errors`() {
        fun error() = runCatching { runBlocking { api.createKey(server.url, login, "My phone") } }.exceptionOrNull()!!
        body = """{"id":"0A","key":"made-key"""" // Cut off.
        assertTrue(error() is KomgaException.UnexpectedAnswer)
        assertFalse("made-key" in error().stackTraceToString())
        status = HttpStatusCode.Unauthorized
        assertTrue(error() is KomgaException.LoginRejected)
        failure = IOException("no route to host")
        assertTrue(error() is KomgaException.Unreachable)
        assertFalse("café" in error().stackTraceToString())
        assertFalse("café" in login.toString())
    }

    @Test fun `removes a key the app made, and never one the user made`() = runTest {
        status = HttpStatusCode.NoContent
        body = ""
        api.removeKey(KomgaServer("https://other.example.com", "pasted-key"))
        assertEquals(0, requests.size)
        api.removeKey(KomgaServer("https://other.example.com", "made-key", keyId = "0A"))
        val request = requests.single()
        assertEquals(HttpMethod.Delete, request.method)
        assertEquals("https://other.example.com/api/v2/users/me/api-keys/0A", request.url.toString())
        assertEquals(listOf("made-key"), request.headers.getAll(API_KEY_HEADER))
    }

    @Test fun `removes a key with the password alone, although another key is in use`() = runTest {
        status = HttpStatusCode.NoContent
        body = ""
        api.removeKey(server.copy(apiKey = "made-key", keyId = "0A"), login)
        val headers = requests.single().headers
        assertTrue(headers[HttpHeaders.Authorization]!!.startsWith("Basic "))
        assertNull(headers[API_KEY_HEADER])
    }

    @Test fun `lists series that aren't deleted, by title`() = runTest {
        body = """{"content":[{"id":"0A","libraryId":"lib","booksCount":9,"booksReadCount":4,"booksInProgressCount":2,"booksUnreadCount":3,"metadata":{"title":"Manga","readingDirection":"RIGHT_TO_LEFT"}}],"last":true}"""
        val slice = api.series("lib", index = 2)
        assertTrue(slice.last)
        assertTrue(slice.content.single().rightToLeft)
        assertEquals(4, slice.content.single().booksReadCount)
        assertEquals(2, slice.content.single().booksInProgressCount)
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

    @Test fun `lists the series of every library, and says which one each is in`() = runTest {
        body = """{"content":[{"id":"0A","libraryId":"0LIB","booksCount":3,"booksReadCount":0,"booksInProgressCount":0,"metadata":{"title":"Manga"}}],"last":true}"""
        assertEquals("0LIB", api.series(null, index = 0).content.single().libraryId)
        assertEquals(
            Json.parseToJsonElement("""{"condition":{"allOf":[{"deleted":{"operator":"isFalse"}}]}}"""),
            Json.parseToJsonElement(requests.single().body.toByteArray().decodeToString()),
        )
    }

    @Test fun `sorts by date, with the newest first and the same date by title`() = runTest {
        body = """{"content":[],"last":true}"""
        for (order in ListOrder.entries) {
            api.series(null, index = 0, ListChoice(order))
            api.libraryBooks(null, index = 0, ListChoice(order))
        }
        val byTitle = "metadata.titleSort,asc"
        val inSeries = "series,metadata.numberSort,asc"
        assertEquals(
            listOf(
                listOf(byTitle),
                listOf(inSeries),
                listOf("createdDate,desc", byTitle),
                listOf("createdDate,desc", inSeries),
                listOf("lastModified,desc", byTitle),
                listOf("lastModified,desc", inSeries),
                listOf("booksMetadata.releaseDate,desc", byTitle),
                listOf("metadata.releaseDate,desc", inSeries),
            ),
            requests.map { it.url.parameters.getAll("sort") },
        )
    }

    @Test fun `leaves out what's finished, or everything the user isn't reading`() = runTest {
        body = """{"content":[],"last":true,"totalElements":0}"""
        for (filter in ListFilter.entries) {
            api.series(null, index = 0, ListChoice(filter = filter))
            api.libraryBooks(null, index = 0, ListChoice(filter = filter))
        }
        val conditions = listOf(
            "[]",
            """[{"readStatus":{"operator":"isNot","value":"READ"}}]""",
            """[{"readStatus":{"operator":"is","value":"IN_PROGRESS"}}]""",
        )
        assertEquals(
            conditions.flatMap {
                listOf(
                    "/komga/api/v1/series/list metadata.titleSort,asc 50 $it",
                    "/komga/api/v1/books/list series,metadata.numberSort,asc 50 $it",
                )
            },
            requests.map { it.search() },
        )
    }

    @Test fun `reads books that are unread, unfinished or not ready`() = runTest {
        body = """{"content":[
            {"id":"a","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY","pagesCount":24},"metadata":{"title":"One","number":"1"}},
            {"id":"b","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY","pagesCount":312,"mediaProfile":"EPUB","epubDivinaCompatible":false},"metadata":{"title":"Novel","number":"2"},"readProgress":null},
            {"id":"c","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"ERROR","pagesCount":9},"metadata":{"title":"Three","number":"3"},"readProgress":{"page":4,"completed":false}}
        ],"last":false}"""
        val books = api.books("s", index = 0).content
        assertEquals(listOf(true, false, false), books.map { it.hasPages })
        assertNull(books[0].readProgress)
        assertEquals(4, books[2].readProgress?.page)
    }

    /** By number, and those with the same one by the name of their file. */
    private val inOrder = listOf("metadata.numberSort,asc", "name,asc")

    @Test fun `lists books that aren't deleted, in order`() = runTest {
        body = """{"content":[],"last":true}"""
        api.books("ser", index = 1)
        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/komga/api/v1/books/list", request.url.encodedPath)
        assertEquals("1", request.url.parameters["page"])
        assertEquals("50", request.url.parameters["size"])
        assertEquals(inOrder, request.url.parameters.getAll("sort"))
        assertEquals(
            Json.parseToJsonElement("""{"condition":{"allOf":[{"seriesId":{"operator":"is","value":"ser"}},{"deleted":{"operator":"isFalse"}}]}}"""),
            Json.parseToJsonElement(request.body.toByteArray().decodeToString()),
        )
    }

    @Test fun `lists the books of one library or of all, by series and then in order`() = runTest {
        body = """{"content":[${book("a")}],"last":true}"""
        assertEquals("lib", api.libraryBooks(null, index = 0).content.single().libraryId)
        api.libraryBooks("lib", index = 0)
        assertEquals(
            listOf(
                "/komga/api/v1/books/list series,metadata.numberSort,asc 50 []",
                """/komga/api/v1/books/list series,metadata.numberSort,asc 50 [{"libraryId":{"operator":"is","value":"lib"}}]""",
            ),
            requests.map { it.search() },
        )
    }

    @Test fun `lists the read lists by name, of one library or of all`() = runTest {
        body = """{"content":[{"id":"0R","name":"Crossover","summary":"","ordered":true,"bookIds":["b","a"],"filtered":false}],"last":false}"""
        val slice = api.readLists(null, index = 0)
        assertEquals(KomgaReadList("0R", "Crossover", listOf("b", "a")), slice.content.single())
        assertFalse(slice.last)
        api.readLists("lib", index = 2)
        assertEquals(
            listOf(
                "https://example.com/komga/api/v1/readlists?page=0&size=50&sort=name%2Casc",
                "https://example.com/komga/api/v1/readlists?library_id=lib&page=2&size=50&sort=name%2Casc",
            ),
            requests.map { it.url.toString() },
        )
    }

    @Test fun `finds series and books by their title, the best match first`() = runTest {
        body = """{"content":[],"last":true}"""
        api.findSeries("Fate/Stay", index = 0)
        api.findBooks("What?", index = 1)
        assertEquals(
            listOf(
                """/komga/api/v1/series/list?page=0&size=20 {"fullTextSearch":"(title:Fate\\/Stay)","condition":{"allOf":[{"deleted":{"operator":"isFalse"}}]}}""",
                """/komga/api/v1/books/list?page=1&size=50 {"fullTextSearch":"(title:What\\?)","condition":{"allOf":[$ready,{"deleted":{"operator":"isFalse"}}]}}""",
            ),
            requests.map { "${it.url.encodedPathAndQuery} ${it.body.toByteArray().decodeToString()}" },
        )
        assertEquals(listOf(HttpMethod.Post, HttpMethod.Post), requests.map { it.method })
    }

    @Test fun `finds read lists by their name, the best match first`() = runTest {
        body = """{"content":[{"id":"0R","name":"Summer: 2024/25","bookIds":["b"]}],"last":true}"""
        assertEquals("Summer: 2024/25", api.findReadLists("summer: 2", index = 3).content.single().name)
        val request = requests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("/komga/api/v1/readlists", request.url.encodedPath)
        assertEquals(setOf("search", "page", "size"), request.url.parameters.names())
        assertEquals("""(name:summer\: (name:2 OR (name:2*)))""", request.url.parameters["search"])
        assertEquals("3", request.url.parameters["page"])
        assertEquals("20", request.url.parameters["size"])
    }

    @Test fun `finds nothing for signs alone, without asking`() = runTest {
        for (find in listOf(api::findSeries, api::findBooks, api::findReadLists)) {
            assertEquals(KomgaSlice<Any>(emptyList(), last = true), find("?!", 0))
        }
        assertEquals(0, requests.size)
    }

    @Test fun `has no cover for a read list without books`() {
        val list = KomgaReadList("r/1", "Crossover", listOf("a"))
        assertEquals("https://example.com/komga/api/v1/readlists/r%2F1/thumbnail", api.readListCoverUrl(list))
        assertNull(api.readListCoverUrl(list.copy(bookIds = emptyList())))
    }

    @Test fun `lists the books of a read list that aren't deleted, in the order Komga sends them`() = runTest {
        body = slice(listOf(book("b"), book("a")), last = true)
        assertEquals(listOf("b", "a"), api.readListBooks("r/1", index = 1).content.map { it.id })
        val request = requests.single()
        assertEquals(HttpMethod.Get, request.method)
        assertEquals("https://example.com/komga/api/v1/readlists/r%2F1/books?deleted=false&page=1&size=50", request.url.toString())
    }

    /** What the app asked for: the sort order, how many, and the conditions besides that nothing is deleted. */
    private suspend fun HttpRequestData.search(): String {
        assertEquals(HttpMethod.Post, method)
        assertEquals("0", url.parameters["page"])
        val conditions = Json.parseToJsonElement(body.toByteArray().decodeToString()).jsonObject.getValue("condition")
            .jsonObject.getValue("allOf").jsonArray.map { it.toString() }
        val notDeleted = """{"deleted":{"operator":"isFalse"}}"""
        assertTrue(notDeleted in conditions)
        return "${url.encodedPath} ${url.parameters["sort"]} ${url.parameters["size"]} ${conditions - notDeleted}"
    }

    private val ready = """{"mediaStatus":{"operator":"is","value":"READY"}}"""

    private fun book(id: String, profile: String = "DIVINA", deleted: Boolean = false, number: Float = 1f) =
        """{"id":"$id","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY","pagesCount":9,"mediaProfile":"$profile"},"metadata":{"title":"$id","numberSort":$number},"deleted":$deleted}"""

    private fun slice(books: List<String>, last: Boolean) = """{"content":[${books.joinToString(",")}],"last":$last}"""

    @Test fun `asks for the books and series on Home, from every library`() = runTest {
        body = """{"content":[],"last":true}"""
        api.startedBooks(libraryId = null)
        api.finishedBooks(libraryId = null)
        api.newBooks(libraryId = null)
        api.recentSeries(libraryId = null)
        api.lastReadSeries(libraryId = null)
        api.randomUnreadSeries(libraryId = null)
        assertEquals(
            listOf(
                """/komga/api/v1/books/list readProgress.readDate,desc 20 [$ready, {"readStatus":{"operator":"is","value":"IN_PROGRESS"}}]""",
                """/komga/api/v1/books/list readProgress.readDate,desc 20 [$ready, {"readStatus":{"operator":"is","value":"READ"}}]""",
                "/komga/api/v1/books/list createdDate,desc 20 [$ready]",
                "/komga/api/v1/series/list lastModified,desc 20 []",
                "/komga/api/v1/series/list readDate,desc 20 []",
                """/komga/api/v1/series/list random,asc 20 [{"readStatus":{"operator":"is","value":"UNREAD"}}]""",
            ),
            requests.map { it.search() },
        )
    }

    @Test fun `asks for the books and series on Home from one library`() = runTest {
        body = """{"content":[],"last":true}"""
        api.startedBooks("lib")
        api.finishedBooks("lib")
        api.newBooks("lib")
        api.recentSeries("lib")
        api.lastReadSeries("lib")
        api.randomUnreadSeries("lib")
        val inLibrary = """{"libraryId":{"operator":"is","value":"lib"}}"""
        assertEquals(6, requests.size)
        for (request in requests) assertTrue(request.search(), inLibrary in request.search())
        requests.clear()
        api.nextBooks("lib")
        assertEquals("https://example.com/komga/api/v1/books/ondeck?library_id=lib&size=20", requests.single().url.toString())
    }

    @Test fun `looks further for books with pages, without showing one twice`() = runTest {
        val novels = List(19) { book("novel$it", profile = "EPUB") }
        earlierBodies += slice(novels + book("a"), last = false)
        body = slice(listOf(book("a"), book("b")), last = true)
        assertEquals(listOf("a", "b"), api.newBooks(libraryId = null).map { it.id })
        assertEquals(listOf("0", "1"), requests.map { it.url.parameters["page"] })
    }

    @Test fun `has no more books than fit in a row, and doesn't look through all the novels`() = runTest {
        body = slice(List(15) { book("${requests.size}-$it") }, last = false)
        earlierBodies += slice(List(15) { book("first$it") }, last = false)
        assertEquals(20, api.newBooks(libraryId = null).size)
        assertEquals(2, requests.size)
        requests.clear()
        body = slice(List(20) { book("novel$it", profile = "EPUB") }, last = false)
        assertEquals(emptyList<KomgaBook>(), api.newBooks(libraryId = null))
        assertEquals(5, requests.size)
    }

    @Test fun `finds another next book if Komga's is deleted or has no pages`() = runTest {
        earlierBodies += slice(listOf(book("a"), book("gone", deleted = true)), last = true)
        body = slice(listOf(book("novel", profile = "EPUB"), book("b"), book("c")), last = true)
        assertEquals(listOf("a", "b"), api.nextBooks(libraryId = null).map { it.id })
        assertEquals("https://example.com/komga/api/v1/books/ondeck?size=20", requests.first().url.toString())
        assertEquals(
            """/komga/api/v1/books/list metadata.numberSort,asc 20 [$ready, {"seriesId":{"operator":"is","value":"s"}}, {"readStatus":{"operator":"is","value":"UNREAD"}}]""",
            requests.last().search(),
        )
        assertEquals(inOrder, requests.last().url.parameters.getAll("sort"))
    }

    private suspend fun nextInSeries(id: String, number: Float): String? {
        val current = KomgaBook(id, "lib", "s", "S", KomgaBook.Media("READY"), KomgaBook.Metadata(id, number))
        return api.nextInSeries(current)?.id
    }

    @Test fun `finds the next book in a series, also if it has the same number`() = runTest {
        body = slice(listOf(book("a"), book("annual"), book("b", number = 2f)), last = true)
        assertEquals("annual", nextInSeries("a", number = 1f))
        assertEquals("b", nextInSeries("annual", number = 1f))
        assertEquals("If this one is deleted", "b", nextInSeries("gone", number = 1f))
        val request = requests.first()
        assertEquals(inOrder, request.url.parameters.getAll("sort"))
        val fromHere = """{"anyOf":[{"numberSort":{"operator":"is","value":1.0}},{"numberSort":{"operator":"greaterThan","value":1.0}}]}"""
        assertEquals(
            """/komga/api/v1/books/list metadata.numberSort,asc 20 [{"seriesId":{"operator":"is","value":"s"}}, $fromHere]""",
            request.search(),
        )
    }

    @Test fun `skips books without pages when it looks for the next in a series, however many there are`() = runTest {
        val novels = List(19) { book("novel$it", profile = "EPUB", number = 2f + it) }
        earlierBodies += slice(listOf(book("a")) + novels, last = false)
        body = slice(listOf(book("novel", profile = "EPUB", number = 21f), book("b", number = 22f)), last = true)
        assertEquals("b", nextInSeries("a", number = 1f))
        assertEquals(listOf("0", "1"), requests.map { it.url.parameters["page"] })
        assertNull(nextInSeries("b", number = 22f))
    }

    private val readList = KomgaReadList("l/1", "List", bookIds = listOf("a", "gone", "novel", "b"))

    @Test fun `finds the next book in a read list that isn't deleted and has pages`() = runTest {
        earlierBodies += listOf(book("gone", deleted = true), book("novel", profile = "EPUB"))
        body = book("b")
        assertEquals("b", api.nextInReadList(readList, "a")?.id)
        assertEquals(
            listOf("a", "gone", "novel").map { "https://example.com/komga/api/v1/readlists/l%2F1/books/$it/next" },
            requests.map { it.url.toString() },
        )
    }

    @Test fun `doesn't ask a server for the next book forever`() = runTest {
        body = book("gone", deleted = true)
        assertNull(api.nextInReadList(readList, "a"))
        assertEquals(4, requests.size)
    }

    @Test fun `has no next book at the end of a read list, but a failure isn't the end`() {
        status = HttpStatusCode.NotFound
        assertNull(runBlocking { api.nextInReadList(readList, "b") })
        status = HttpStatusCode.InternalServerError
        assertThrows(KomgaException.ServerError::class.java) { runBlocking { api.nextInReadList(readList, "b") } }
    }

    @Test fun `asks for one read list`() = runTest {
        body = """{"id":"l/1","name":"List","summary":"","ordered":true,"bookIds":["a","gone","novel","b"],"filtered":false}"""
        assertEquals(readList, api.readList("l/1"))
        assertEquals("https://example.com/komga/api/v1/readlists/l%2F1", requests.single().url.toString())
    }

    @Test fun `finds the reading direction of one series`() = runTest {
        body = """{"id":"s/1","libraryId":"lib","booksCount":3,"booksReadCount":0,"booksInProgressCount":0,"metadata":{"title":"Manga","readingDirection":"RIGHT_TO_LEFT"}}"""
        assertTrue(api.seriesById("s/1").rightToLeft)
        assertEquals("https://example.com/komga/api/v1/series/s%2F1", requests.single().url.toString())
    }

    @Test fun `asks how far a book was read`() = runTest {
        body = """{"id":"b/1","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY","pagesCount":9},"metadata":{"title":"One"},"readProgress":{"page":4,"completed":false,"deviceId":""}}"""
        assertEquals(KomgaBook.ReadProgress(page = 4, completed = false), api.book("b/1").readProgress)
        assertEquals("https://example.com/komga/api/v1/books/b%2F1", requests.single().url.toString())
    }

    @Test fun `saves progress on the server the book was read on, although another one is in use`() = runTest {
        status = HttpStatusCode.NoContent
        body = ""
        api.saveProgress(KomgaServer("https://other.example.com", "other-key"), "b/1", page = 7)
        val request = requests.single()
        assertEquals(HttpMethod.Patch, request.method)
        assertEquals("https://other.example.com/api/v1/books/b%2F1/read-progress", request.url.toString())
        assertEquals(listOf("other-key"), request.headers.getAll(API_KEY_HEADER))
        assertEquals("""{"page":7}""", request.body.toByteArray().decodeToString())
        assertEquals("application/json", request.body.contentType.toString())
    }

    @Test fun `marks a book as read on the server it's on, although another one is in use`() = runTest {
        status = HttpStatusCode.NoContent
        body = ""
        api.markRead(KomgaServer("https://other.example.com", "other-key"), "b/1")
        val request = requests.single()
        assertEquals(HttpMethod.Patch, request.method)
        assertEquals("https://other.example.com/api/v1/books/b%2F1/read-progress", request.url.toString())
        assertEquals(listOf("other-key"), request.headers.getAll(API_KEY_HEADER))
        assertEquals("""{"completed":true}""", request.body.toByteArray().decodeToString())
        assertEquals("application/json", request.body.contentType.toString())
    }

    @Test fun `marks a book as unread on the server it's on, although another one is in use`() = runTest {
        status = HttpStatusCode.NoContent
        body = ""
        api.clearProgress(KomgaServer("https://other.example.com", "other-key"), "b/1")
        val request = requests.single()
        assertEquals(HttpMethod.Delete, request.method)
        assertEquals("https://other.example.com/api/v1/books/b%2F1/read-progress", request.url.toString())
        assertEquals(listOf("other-key"), request.headers.getAll(API_KEY_HEADER))
    }

    @Test fun `says when Komga refuses to change how far a book was read`() {
        status = HttpStatusCode.Forbidden
        assertThrows(KomgaException.NotAllowed::class.java) { runBlocking { api.saveProgress(server, "b", page = 7) } }
        assertThrows(KomgaException.NotAllowed::class.java) { runBlocking { api.markRead(server, "b") } }
        assertThrows(KomgaException.NotAllowed::class.java) { runBlocking { api.clearProgress(server, "b") } }
    }

    @Test fun `reads ebooks made of images`() = runTest {
        body = """{"content":[
            {"id":"a","libraryId":"lib","seriesId":"s","seriesTitle":"S","media":{"status":"READY","pagesCount":24,"mediaProfile":"EPUB","epubDivinaCompatible":true},"metadata":{"title":"One"}}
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

    @Test fun `a small picture of a page has another address once the book has another file`() = runTest {
        body = book("b/1").replaceFirst("{", """{"fileLastModified":"2026-12-21T08:00:00Z",""")
        val book = api.book("b/1")
        val base = "https://example.com/komga/api/v1/books/b%2F1/pages/2/thumbnail"
        val page = KomgaPage(2, "image/jxl")
        assertEquals("$base?file=2026-12-21T08%3A00%3A00Z", api.pageThumbnailUrl(book, page))
        assertEquals("$base?file=", api.pageThumbnailUrl(book.copy(fileLastModified = ""), page))
    }

    @Test fun `image requests carry the key, but only to the server`() = runTest {
        http.get(api.bookCoverUrl("b"))
        http.get("https://example.com/elsewhere")
        http.get("https://example.com.evil.test/komga/api/v1/libraries")
        http.get("https://example.com:8443/komga/api/v1/libraries")
        http.get("http://example.com:443/komga/api/v1/libraries")
        assertEquals(listOf("secret", null, null, null, null), requests.map { it.headers[API_KEY_HEADER] })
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
