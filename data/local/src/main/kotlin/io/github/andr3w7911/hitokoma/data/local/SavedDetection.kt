package io.github.andr3w7911.hitokoma.data.local

import androidx.room3.ColumnTypeConverter
import androidx.room3.ColumnTypeConverters
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import java.nio.ByteBuffer

/**
 * What a [model] found on a page. [page] is the hash of the page's image, so this still fits after the book was moved
 * or renamed in Komga, and no longer once the page has changed. A page that can't be read is saved without any boxes.
 */
@Entity(tableName = "detections")
@ColumnTypeConverters(BoxConverter::class)
data class SavedDetection(
    @PrimaryKey val page: String,
    val model: String,
    val panels: List<SavedBox>,
    val balloons: List<SavedBox>,
)

data class SavedBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val score: Float)

@Dao
interface DetectionDao {
    @Query("SELECT * FROM detections WHERE page = :page AND model = :model")
    suspend fun find(page: String, model: String): SavedDetection?

    /** Replaces what another model found on the same page. */
    @Upsert
    suspend fun save(detection: SavedDetection)

    @Query("DELETE FROM detections")
    suspend fun clear()
}

/** Boxes are always read together, so they're saved as one list of numbers and not in a table of their own. */
internal object BoxConverter {
    private const val BOX_BYTES = 5 * Float.SIZE_BYTES

    @ColumnTypeConverter
    fun toBytes(boxes: List<SavedBox>): ByteArray {
        val buffer = ByteBuffer.allocate(boxes.size * BOX_BYTES)
        for (box in boxes) {
            buffer.putFloat(box.left).putFloat(box.top).putFloat(box.right).putFloat(box.bottom).putFloat(box.score)
        }
        return buffer.array()
    }

    @ColumnTypeConverter
    fun toBoxes(bytes: ByteArray): List<SavedBox> {
        val buffer = ByteBuffer.wrap(bytes)
        return List(bytes.size / BOX_BYTES) {
            SavedBox(buffer.float, buffer.float, buffer.float, buffer.float, buffer.float)
        }
    }
}
