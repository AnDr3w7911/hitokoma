package io.github.andr3w7911.hitokoma.data.local

import android.content.ContentValues
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class HitokomaDatabaseTest {
    private val app = RuntimeEnvironment.getApplication()

    /** Makes the database as an older version of the app did, from the schema that Room saved then. */
    private fun makeVersion(version: Int, detection: SavedDetection, place: SavedPlace? = null) {
        val file = File("schemas/${HitokomaDatabase::class.qualifiedName}/$version.json")
        val schema = JSONObject(file.readText()).getJSONObject("database")
        app.openOrCreateDatabase("hitokoma.db", 0, null).use { database ->
            for (table in schema.getJSONArray("entities").objects()) {
                database.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName")))
            }
            val setup = schema.getJSONArray("setupQueries")
            repeat(setup.length()) { database.execSQL(setup.getString(it)) }
            val row = ContentValues().apply {
                put("page", detection.page)
                put("model", detection.model)
                put("panels", BoxConverter.toBytes(detection.panels))
                put("balloons", BoxConverter.toBytes(detection.balloons))
            }
            database.insertOrThrow("detections", null, row)
            if (place != null) {
                val values = ContentValues().apply {
                    put("book", place.book)
                    put("page", place.page)
                    put("panel", place.panel)
                }
                database.insertOrThrow("places", null, values)
            }
            database.version = version
        }
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    private val detection = SavedDetection("page", "model", listOf(SavedBox(0f, 0.1f, 0.5f, 1f, 0.9f)), emptyList())

    @Test
    fun `keeps where the user was in each book when the app is updated`() = runTest {
        val place = SavedPlace("book", page = 3, panel = 1)
        makeVersion(2, detection, place)
        val database = HitokomaDatabase.open(app)
        try {
            assertEquals(detection, database.detections().find("page", "model"))
            assertEquals(place, database.places().find("book"))
            database.readLists().save(SavedReadList("book", "list"))
            assertEquals("list", database.readLists().find("book"))
        } finally {
            database.close()
        }
    }

    @Test
    fun `keeps what was found on the pages when the app is updated`() = runTest {
        makeVersion(1, detection)
        val database = HitokomaDatabase.open(app)
        try {
            assertEquals(detection, database.detections().find("page", "model"))
            val place = SavedPlace("book", page = 3, panel = 1)
            database.places().save(place)
            assertEquals(place, database.places().find("book"))
        } finally {
            database.close()
        }
    }
}
