package io.github.andr3w7911.hitokoma.data.komga

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.basicAuth
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.content.OutgoingContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.encodeURLPathPart
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/**
 * The parts of Komga's REST API the app needs. Calls throw a [KomgaException] when they fail.
 *
 * Uses only endpoints that stay in Komga 2.0.
 */
class KomgaApi(private val http: HttpClient, private val server: () -> KomgaServer?) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Checks an address and key before they're saved. */
    suspend fun signIn(candidate: KomgaServer): KomgaUser = call("/api/v2/users/me", candidate)

    /**
     * Makes an API key for the app to use from now on. It's called [name], or "[name] (2)" and so on if the user already
     * has a key by that name, which may belong to another phone.
     */
    suspend fun createKey(url: String, login: KomgaLogin, name: String): KomgaServer {
        for (number in 1..MAX_KEY_NAMES) {
            val answer = send(url + KEYS) {
                method = HttpMethod.Post
                basicAuth(login.email, login.password)
                // The server may close the connection before the next try. A request that's only sent once would fail then.
                header(HttpHeaders.Connection, "close")
                setBody(SentOnce(buildJsonObject { put("comment", if (number == 1) name else "$name ($number)") }))
            }
            if (answer.status == 400 && KEY_NAME_TAKEN in answer.body) continue
            if (answer.status == 401) throw KomgaException.LoginRejected()
            val made = try {
                json.decodeFromString<CreatedKey>(answer.bodyOrThrow())
            } catch (_: SerializationException) {
                throw KomgaException.UnexpectedAnswer() // Without the cause, which can quote the answer and so the key.
            }
            return KomgaServer(url, made.key, made.id)
        }
        throw KomgaException.UnexpectedAnswer()
    }

    /**
     * Removes the server's key from Komga, but only if the app made it. A key the user made may be in use elsewhere.
     * The key can do that itself, but [login] also works when Komga doesn't accept the key.
     */
    suspend fun removeKey(server: KomgaServer, login: KomgaLogin? = null) {
        val id = server.keyId ?: return
        send("${server.url}$KEYS/${id.encodeURLPathPart()}") {
            method = HttpMethod.Delete
            if (login != null) basicAuth(login.email, login.password) else header(API_KEY_HEADER, server.apiKey)
        }.bodyOrThrow()
    }

    suspend fun libraries(): List<KomgaLibrary> = call("/api/v1/libraries")

    /**
     * The series in a library, or in all of them if it's null, as the user chose to see them. [SLICE_SIZE] at a time.
     * [index] starts at 0.
     */
    suspend fun series(libraryId: String?, index: Int, choice: ListChoice = ListChoice()): KomgaSlice<KomgaSeries> {
        val date = when (choice.order) {
            ListOrder.Title -> null
            ListOrder.Added -> "createdDate,desc"
            ListOrder.Updated -> "lastModified,desc"
            ListOrder.Released -> "booksMetadata.releaseDate,desc"
        }
        val sort = listOfNotNull(date, "metadata.titleSort,asc") // Many have the same date, or no release date.
        return search(SERIES, *inLibrary(libraryId), sort = sort, index = index, filter = choice.filter)
    }

    suspend fun seriesById(seriesId: String): KomgaSeries = call("/api/v1/series/${seriesId.encodeURLPathPart()}")

    /**
     * The series that are new or were updated, the latest first. Like the ones below, these are no more than [ROW_SIZE],
     * from one library or from all of them if it's null.
     */
    suspend fun recentSeries(libraryId: String?): List<KomgaSeries> =
        firstSeries(*inLibrary(libraryId), sort = "lastModified,desc")

    /** The series the user has read in last, on any device, the latest first. */
    suspend fun lastReadSeries(libraryId: String?): List<KomgaSeries> =
        firstSeries(*inLibrary(libraryId), sort = "readDate,desc")

    /** Any series the user hasn't started. They're other ones each time. */
    suspend fun randomUnreadSeries(libraryId: String?): List<KomgaSeries> =
        firstSeries(*inLibrary(libraryId), "readStatus" to "UNREAD", sort = "random,asc")

    /** The books in a series in order, [SLICE_SIZE] at a time. [index] starts at 0. */
    suspend fun books(seriesId: String, index: Int): KomgaSlice<KomgaBook> =
        search(BOOKS, "seriesId" to seriesId, sort = IN_SERIES, index = index)

    /**
     * The book after this one in its series, or null if it's the last. Those that are deleted or have no pages don't count.
     * Komga has a request for that too, but it leaves out a book with the same number.
     */
    suspend fun nextInSeries(book: KomgaBook): KomgaBook? {
        val number = book.metadata.numberSort
        var isPast = false
        var index = 0
        while (true) {
            val slice = search<KomgaBook>(
                BOOKS, "seriesId" to book.seriesId, sort = IN_SERIES, index = index++, size = ROW_SIZE, fromNumber = number,
            )
            for (other in slice.content) {
                // This one isn't there if it's deleted.
                if ((isPast || other.metadata.numberSort > number) && other.hasPages) return other
                if (other.id == book.id) isPast = true
            }
            if (slice.last || slice.content.isEmpty()) return null
        }
    }

    /**
     * The books in a library, or in all of them if it's null, as the user chose to see them. [SLICE_SIZE] at a time. By
     * title is by that of their series, and then in order.
     */
    suspend fun libraryBooks(libraryId: String?, index: Int, choice: ListChoice = ListChoice()): KomgaSlice<KomgaBook> {
        val date = when (choice.order) {
            ListOrder.Title -> null
            ListOrder.Added -> "createdDate,desc"
            ListOrder.Updated -> "lastModified,desc" // The app doesn't offer it, because it says little about a book.
            ListOrder.Released -> "metadata.releaseDate,desc"
        }
        val sort = listOfNotNull(date, "series,metadata.numberSort,asc")
        return search(BOOKS, *inLibrary(libraryId), sort = sort, index = index, filter = choice.filter)
    }

    /** The read lists with a book in this library, or all of them if it's null, by name. [SLICE_SIZE] at a time. */
    suspend fun readLists(libraryId: String?, index: Int): KomgaSlice<KomgaReadList> = call(READ_LISTS) {
        parameter("library_id", libraryId) // Left out if it's null.
        parameter("page", index)
        parameter("size", SLICE_SIZE)
        parameter("sort", "name,asc")
    }

    /** The books in a read list, from whatever library, [SLICE_SIZE] at a time. Komga has them in the list's own order. */
    suspend fun readListBooks(readListId: String, index: Int): KomgaSlice<KomgaBook> =
        call("$READ_LISTS/${readListId.encodeURLPathPart()}/books") {
            parameter("deleted", false)
            parameter("page", index)
            parameter("size", SLICE_SIZE)
        }

    suspend fun readList(readListId: String): KomgaReadList = call("$READ_LISTS/${readListId.encodeURLPathPart()}")

    /** Like [nextInSeries], but in the order of a read list. Also null if the book isn't in the [list]. */
    suspend fun nextInReadList(list: KomgaReadList, bookId: String): KomgaBook? {
        var id = bookId
        repeat(list.bookIds.size) {
            val next = try {
                call<KomgaBook>("$READ_LISTS/${list.id.encodeURLPathPart()}/books/${id.encodeURLPathPart()}/next")
            } catch (_: KomgaException.NotFound) {
                return null
            }
            if (next.hasPages && !next.deleted) return next
            id = next.id
        }
        return null
    }

    /** The series with this [text] in their title, in any library. The best match comes first. [ROW_SIZE] at a time. */
    suspend fun findSeries(text: String, index: Int): KomgaSlice<KomgaSeries> = find(text, "title") {
        search(SERIES, sort = emptyList(), index = index, size = ROW_SIZE, text = it)
    }

    /** The same for books, but [SLICE_SIZE] at a time, because many can be ebooks made of text, which have no pages. */
    suspend fun findBooks(text: String, index: Int): KomgaSlice<KomgaBook> = find(text, "title") {
        searchBooks(sort = null, index = index, size = SLICE_SIZE, text = it)
    }

    /** The same for read lists, by their name. [ROW_SIZE] at a time. */
    suspend fun findReadLists(text: String, index: Int): KomgaSlice<KomgaReadList> = find(text, "name") {
        call(READ_LISTS) {
            parameter("search", it)
            parameter("page", index)
            parameter("size", ROW_SIZE)
        }
    }

    private inline fun <T> find(text: String, field: String, ask: (String) -> KomgaSlice<T>): KomgaSlice<T> =
        searchFor(text, field)?.let(ask) ?: KomgaSlice(emptyList(), last = true)

    /**
     * The books the user has started, the last one they read first. Like the ones below, these are no more than
     * [ROW_SIZE], and only books that have pages. They're from one library, or from all of them if it's null.
     */
    suspend fun startedBooks(libraryId: String?): List<KomgaBook> =
        firstBooks(*inLibrary(libraryId), "readStatus" to "IN_PROGRESS", sort = "readProgress.readDate,desc")

    /** The books the user has finished, the latest first. */
    suspend fun finishedBooks(libraryId: String?): List<KomgaBook> =
        firstBooks(*inLibrary(libraryId), "readStatus" to "READ", sort = "readProgress.readDate,desc")

    /**
     * The first unread book of each series where the user finished one and isn't in the middle of another. Only the
     * series they read last count.
     */
    suspend fun nextBooks(libraryId: String?): List<KomgaBook> = coroutineScope {
        val next = call<KomgaSlice<KomgaBook>>("/api/v1/books/ondeck") {
            parameter("library_id", libraryId) // Left out if it's null.
            parameter("size", ROW_SIZE)
        }.content
        // Komga only has one for each series, even if it's deleted or has no pages.
        next.map { async { if (it.hasPages && !it.deleted) it else nextWithPages(it.seriesId) } }.awaitAll().filterNotNull()
    }

    private suspend fun nextWithPages(seriesId: String): KomgaBook? =
        searchBooks("seriesId" to seriesId, "readStatus" to "UNREAD", sort = "metadata.numberSort,asc", index = 0)
            .content.find { it.hasPages }

    /** The books that were added last. */
    suspend fun newBooks(libraryId: String?): List<KomgaBook> =
        firstBooks(*inLibrary(libraryId), sort = "createdDate,desc")

    suspend fun book(bookId: String, server: KomgaServer = currentServer()): KomgaBook =
        call("/api/v1/books/${bookId.encodeURLPathPart()}", server)

    /**
     * Saves that the user got to [page], which counts from 1. On the last page Komga marks the book as read, and on any
     * other as unfinished, even if it was read before. It takes the [server] the page was read on, because another one may
     * be in use by now.
     */
    suspend fun saveProgress(server: KomgaServer, bookId: String, page: Int) =
        changeProgress(server, bookId, buildJsonObject { put("page", page) })

    /** Marks a book as read on this [server], whatever page the user is on. */
    suspend fun markRead(server: KomgaServer, bookId: String) =
        changeProgress(server, bookId, buildJsonObject { put("completed", true) })

    private suspend fun changeProgress(server: KomgaServer, bookId: String, change: JsonObject) {
        send("${server.url}/api/v1/books/${bookId.encodeURLPathPart()}/read-progress") {
            method = HttpMethod.Patch
            header(API_KEY_HEADER, server.apiKey)
            contentType(ContentType.Application.Json)
            setBody(change.toString())
        }.bodyOrThrow()
    }

    /** Marks a book as unread on this [server]. Komga then forgets the page too. */
    suspend fun clearProgress(server: KomgaServer, bookId: String) {
        send("${server.url}/api/v1/books/${bookId.encodeURLPathPart()}/read-progress") {
            method = HttpMethod.Delete
            header(API_KEY_HEADER, server.apiKey)
        }.bodyOrThrow()
    }

    suspend fun pages(bookId: String): List<KomgaPage> = call("/api/v1/books/${bookId.encodeURLPathPart()}/pages")

    fun seriesCoverUrl(seriesId: String) = url("/api/v1/series/${seriesId.encodeURLPathPart()}/thumbnail")

    /** Null for a list without books. Komga would never stop making that cover, even after the app has given up. */
    fun readListCoverUrl(list: KomgaReadList): String? =
        if (list.bookIds.isEmpty()) null else url("$READ_LISTS/${list.id.encodeURLPathPart()}/thumbnail")

    fun bookCoverUrl(bookId: String) = url("/api/v1/books/${bookId.encodeURLPathPart()}/thumbnail")

    /** The page as stored, or converted to JPEG by the server if Android 10 can't show the format. */
    fun pageUrl(bookId: String, page: KomgaPage): String {
        val convert = if (page.mediaType in SHOWN_BY_ANDROID) "" else "?convert=jpeg"
        return url("/api/v1/books/${bookId.encodeURLPathPart()}/pages/${page.number}$convert")
    }

    /**
     * A small picture of the page as JPEG, 300 pixels on its longest side. Komga makes it again for each request. It takes
     * no notice of the date, which gives a page of another file another address.
     */
    fun pageThumbnailUrl(book: KomgaBook, page: KomgaPage): String {
        val file = book.fileLastModified.encodeURLParameter()
        return url("/api/v1/books/${book.id.encodeURLPathPart()}/pages/${page.number}/thumbnail?file=$file")
    }

    private fun url(path: String) = currentServer().url + path

    private fun currentServer() = server() ?: throw KomgaException.KeyRejected()

    private suspend fun firstSeries(vararg where: Pair<String, String>, sort: String): List<KomgaSeries> =
        search<KomgaSeries>(SERIES, *where, sort = listOf(sort), index = 0, size = ROW_SIZE).content

    /**
     * The first books that have pages. Komga can't leave out ebooks made of text, so this looks further until there are
     * enough, but not through a whole library of them.
     */
    private suspend fun firstBooks(vararg where: Pair<String, String>, sort: String): List<KomgaBook> {
        val found = mutableListOf<KomgaBook>()
        for (index in 0 until MAX_SEARCHES) {
            val slice = searchBooks(*where, sort = sort, index = index)
            found += slice.content.filter { it.hasPages }
            if (found.size >= ROW_SIZE || slice.last) break
        }
        return found.distinctBy { it.id }.take(ROW_SIZE) // A book that's added meanwhile moves others to the next slice.
    }

    /** Books that Komga could read. That includes ebooks made of text. */
    private suspend fun searchBooks(
        vararg where: Pair<String, String>,
        sort: String?,
        index: Int,
        size: Int = ROW_SIZE,
        text: String? = null,
    ): KomgaSlice<KomgaBook> {
        val order = listOfNotNull(sort)
        return search(BOOKS, "mediaStatus" to "READY", *where, sort = order, index = index, size = size, text = text)
    }

    /**
     * Finds what isn't deleted and has these values for the fields in [where]. What's the same in one [sort] order goes by
     * the next. The [text] comes from [searchFor]. What matches it best comes first if there's no [sort]. With
     * [fromNumber], only books with that number in their series or a later one count.
     */
    private suspend inline fun <reified T> search(
        path: String,
        vararg where: Pair<String, String>,
        sort: List<String>,
        index: Int,
        size: Int = SLICE_SIZE,
        text: String? = null,
        filter: ListFilter = ListFilter.Everything,
        fromNumber: Float? = null,
    ): KomgaSlice<T> = call(path) {
        method = HttpMethod.Post
        parameter("page", index)
        parameter("size", size)
        sort.forEach { parameter("sort", it) }
        contentType(ContentType.Application.Json)
        setBody(notDeletedWhere(*where, text = text, filter = filter, fromNumber = fromNumber).toString())
    }

    private suspend inline fun <reified T> call(
        path: String,
        server: KomgaServer = currentServer(),
        crossinline configure: HttpRequestBuilder.() -> Unit = {},
    ): T {
        val body = send(server.url + path) {
            header(API_KEY_HEADER, server.apiKey)
            configure()
        }.bodyOrThrow()
        return try {
            withContext(Dispatchers.Default) { json.decodeFromString<T>(body) }
        } catch (e: SerializationException) {
            throw KomgaException.UnexpectedAnswer(e)
        }
    }

    private suspend fun send(url: String, configure: HttpRequestBuilder.() -> Unit): Answer = try {
        val response = http.request(url) {
            header(HttpHeaders.Accept, ContentType.Application.Json)
            configure()
        }
        Answer(response.status.value, response.bodyAsText())
    } catch (e: CancellationException) {
        throw e
    } catch (e: LocalNetworkException) {
        throw KomgaException.LocalNetworkBlocked(e)
    } catch (e: IOException) {
        throw KomgaException.Unreachable(e)
    } catch (e: Exception) {
        // Ktor and OkHttp have their own exceptions for answers and addresses they can't make sense of.
        throw KomgaException.UnexpectedAnswer(e)
    }

    private class Answer(val status: Int, val body: String) {
        fun bodyOrThrow(): String = when (status) {
            in 200..299 -> body
            401 -> throw KomgaException.KeyRejected()
            403 -> throw KomgaException.NotAllowed()
            404 -> throw KomgaException.NotFound()
            in 500..599 -> throw KomgaException.ServerError(status)
            else -> throw KomgaException.UnexpectedAnswer()
        }
    }

    /**
     * A body for a request that mustn't be repeated. When the connection drops, OkHttp sends most requests again by
     * itself, and Komga would make a second key. It doesn't repeat a stream.
     */
    private class SentOnce(json: JsonObject) : OutgoingContent.ReadChannelContent() {
        private val bytes = json.toString().encodeToByteArray()
        override val contentType = ContentType.Application.Json
        override val contentLength = bytes.size.toLong()
        override fun readFrom() = ByteReadChannel(bytes)
    }

    /** Not a data class, because its text would show the key. */
    @Serializable
    private class CreatedKey(val id: String, val key: String)

    companion object {
        const val SLICE_SIZE = 50
        const val ROW_SIZE = 20
        private const val MAX_SEARCHES = 5

        /** The file name decides between books with the same number, so that they're always in the same order. */
        private val IN_SERIES = listOf("metadata.numberSort,asc", "name,asc")
        private const val SERIES = "/api/v1/series/list"
        private const val BOOKS = "/api/v1/books/list"
        private const val READ_LISTS = "/api/v1/readlists"
        private const val KEYS = "/api/v2/users/me/api-keys"
        private const val KEY_NAME_TAKEN = "ERR_1034"
        private const val MAX_KEY_NAMES = 50 // Far more than anyone has, but a broken server mustn't keep the app busy.
        private val SHOWN_BY_ANDROID = setOf("image/jpeg", "image/png", "image/webp", "image/gif")
    }
}

/** The condition for a search in one library, or none for all of them. */
private fun inLibrary(libraryId: String?) = listOfNotNull(libraryId).map { "libraryId" to it }.toTypedArray()

private fun notDeletedWhere(
    vararg where: Pair<String, String>,
    text: String?,
    filter: ListFilter,
    fromNumber: Float?,
): JsonObject = buildJsonObject {
    if (text != null) put("fullTextSearch", text)
    putJsonObject("condition") {
        putJsonArray("allOf") {
            fun addCondition(field: String, operator: String, value: String) =
                addJsonObject { putJsonObject(field) { put("operator", operator); put("value", value) } }
            for ((field, value) in where) addCondition(field, "is", value)
            when (filter) {
                ListFilter.Everything -> {}
                ListFilter.Unfinished -> addCondition("readStatus", "isNot", "READ")
                ListFilter.Reading -> addCondition("readStatus", "is", "IN_PROGRESS")
            }
            if (fromNumber != null) addJsonObject {
                putJsonArray("anyOf") {
                    for (operator in listOf("is", "greaterThan")) addJsonObject {
                        putJsonObject("numberSort") { put("operator", operator); put("value", fromNumber) }
                    }
                }
            }
            addJsonObject { putJsonObject("deleted") { put("operator", "isFalse") } }
        }
    }
}
