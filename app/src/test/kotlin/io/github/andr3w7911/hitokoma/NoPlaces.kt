package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.local.PlaceDao
import io.github.andr3w7911.hitokoma.data.local.ReadListDao
import io.github.andr3w7911.hitokoma.data.local.SavedPlace
import io.github.andr3w7911.hitokoma.data.local.SavedReadList

/** For tests that aren't about the panel a book was left at. */
object NoPlaces : PlaceDao {
    override suspend fun find(book: String) = null
    override suspend fun save(place: SavedPlace) = Unit
    override suspend fun forget(book: String) = Unit
    override suspend fun clear() = Unit
}

object NoReadLists : ReadListDao {
    override suspend fun find(book: String) = null
    override suspend fun save(readList: SavedReadList) = Unit
    override suspend fun forget(book: String) = Unit
    override suspend fun clear() = Unit
}
