package io.github.andr3w7911.hitokoma.data.komga

import kotlinx.serialization.Serializable

// Only the fields the app uses. IDs are plain strings and never parsed, because Komga 2.0 may change what they look like.

@Serializable
data class KomgaUser(val id: String, val email: String, val roles: Set<String> = emptySet())

@Serializable
data class KomgaLibrary(val id: String, val name: String, val unavailable: Boolean = false)

@Serializable
data class KomgaSeries(
    val id: String,
    val booksCount: Int,
    val booksUnreadCount: Int = 0,
    val metadata: Metadata,
) {
    @Serializable
    data class Metadata(val title: String, val readingDirection: String = "")

    val rightToLeft get() = metadata.readingDirection == "RIGHT_TO_LEFT"
}

@Serializable
data class KomgaBook(
    val id: String,
    val seriesId: String,
    val media: Media,
    val metadata: Metadata,
    val readProgress: ReadProgress? = null,
) {
    @Serializable
    data class Media(
        val status: String,
        val pagesCount: Int = 0,
        val mediaProfile: String = "",
        val epubDivinaCompatible: Boolean = false,
    )

    @Serializable
    data class Metadata(val title: String, val number: String = "")

    @Serializable
    data class ReadProgress(val page: Int, val completed: Boolean)

    /**
     * False while Komga is still analyzing the file, when that failed, and for ebooks that aren't made of images. For
     * those, [Media.pagesCount] is only an estimate from the amount of text.
     */
    val hasPages
        get() = media.status == "READY" && media.pagesCount > 0 &&
            (media.mediaProfile != "EPUB" || media.epubDivinaCompatible)
}

/** One page of a book. [number] starts at 1. */
@Serializable
data class KomgaPage(val number: Int, val mediaType: String, val width: Int? = null, val height: Int? = null)

/** One part of a long list. */
@Serializable
data class KomgaSlice<T>(val content: List<T>, val last: Boolean)
