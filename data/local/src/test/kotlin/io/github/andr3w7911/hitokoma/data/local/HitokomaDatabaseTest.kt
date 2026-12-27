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
    private fun makeVersion1(detection: SavedDetection) {
        val file = File("schemas/${HitokomaDatabase::class.qualifiedName}/1.json")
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
            database.version = 1
        }
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    @Test
    fun `keeps what was found on the pages when the app is updated`() = runTest {
        val detection = SavedDetection("page", "model", listOf(SavedBox(0f, 0.1f, 0.5f, 1f, 0.9f)), emptyList())
        makeVersion1(detection)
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
