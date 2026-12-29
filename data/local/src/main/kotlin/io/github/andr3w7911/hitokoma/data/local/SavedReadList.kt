package io.github.andr3w7911.hitokoma.data.local

import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert

/** The ID of the read list the user last opened a [book] from. Komga doesn't know that. */
@Entity(tableName = "read_lists")
data class SavedReadList(@PrimaryKey val book: String, val list: String)

@Dao
interface ReadListDao {
    @Query("SELECT list FROM read_lists WHERE book = :book")
    suspend fun find(book: String): String?

    @Upsert
    suspend fun save(readList: SavedReadList)

    @Query("DELETE FROM read_lists WHERE book = :book")
    suspend fun forget(book: String)

    @Query("DELETE FROM read_lists")
    suspend fun clear()
}
