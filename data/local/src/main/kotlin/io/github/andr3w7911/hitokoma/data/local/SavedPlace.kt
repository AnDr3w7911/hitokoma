package io.github.andr3w7911.hitokoma.data.local

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert

/** The page and panel the user left a [book] at. Komga only keeps the page. */
@Entity(tableName = "places")
data class SavedPlace(@PrimaryKey val book: String, val page: Int, val panel: Int)

@Dao
interface PlaceDao {
    @Query("SELECT * FROM places WHERE book = :book")
    suspend fun find(book: String): SavedPlace?

    @Upsert
    suspend fun save(place: SavedPlace)

    @Query("DELETE FROM places WHERE book = :book")
    suspend fun forget(book: String)

    @Query("DELETE FROM places")
    suspend fun clear()
}
