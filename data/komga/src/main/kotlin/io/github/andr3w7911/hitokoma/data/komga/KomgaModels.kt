package io.github.andr3w7911.hitokoma.data.komga

import kotlinx.serialization.Serializable

// Only the fields the app uses. IDs are plain strings and never parsed, because Komga 2.0 may change what they look like.

@Serializable
data class KomgaUser(val id: String)

@Serializable
data class KomgaLibrary(val id: String, val name: String, val unavailable: Boolean = false)

@Serializable
data class KomgaSeries(
    val id: String,
    val libraryId: String,
    val booksCount: Int,
    val booksReadCount: Int,
    val booksInProgressCount: Int,
    val metadata: Metadata,
) {
    @Serializable
    data class Metadata(val title: String, val readingDirection: String = "")

    val rightToLeft get() = metadata.readingDirection == "RIGHT_TO_LEFT"
}

@Serializable
data class KomgaBook(
    val id: String,
    val libraryId: String,
    val seriesId: String,
    val seriesTitle: String,
    val media: Media,
    val metadata: Metadata,
    val readProgress: ReadProgress? = null,
    val deleted: Boolean = false,
    /** Changes when the book gets another file, also when Komga removes pages from it. */
    val fileLastModified: String = "",
) {
    @Serializable
    data class Media(
        val status: String,
        val pagesCount: Int = 0,
        val mediaProfile: String = "",
        val epubDivinaCompatible: Boolean = false,
    )

    /** [numberSort] is where the book is in its series. Two books can have the same number, such as an issue and an annual. */
    @Serializable
    data class Metadata(val title: String, val numberSort: Float = 0f)

    /** [lastModified] is when that was saved. It's null for a page the app saved, because Komga doesn't tell it then. */
    @Serializable
    data class ReadProgress(val page: Int, val completed: Boolean, val lastModified: String? = null)

    /**
     * False while Komga is still analyzing the file, when that failed, and for ebooks that aren't made of images. For
     * those, [Media.pagesCount] is only an estimate from the amount of text.
     */
    val hasPages
        get() = media.status == "READY" && media.pagesCount > 0 &&
            (media.mediaProfile != "EPUB" || media.epubDivinaCompatible)
}

/** Books that someone put together, from any series and library. [bookIds] are all of them, also deleted ones. */
@Serializable
data class KomgaReadList(val id: String, val name: String, val bookIds: List<String>)

/** One page of a book. [number] starts at 1. */
@Serializable
data class KomgaPage(val number: Int, val mediaType: String)

/** One part of a long list. [totalElements] is how many there are in the whole list. */
@Serializable
data class KomgaSlice<T>(val content: List<T>, val last: Boolean, val totalElements: Int = 0)
