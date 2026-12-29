package io.github.andr3w7911.hitokoma.data.local

import android.content.Context
import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver

@Database(
    entities = [SavedDetection::class, SavedPlace::class, SavedReadList::class],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class HitokomaDatabase : RoomDatabase() {
    abstract fun detections(): DetectionDao
    abstract fun places(): PlaceDao
    abstract fun readLists(): ReadListDao

    companion object {
        fun open(context: Context): HitokomaDatabase =
            Room.databaseBuilder<HitokomaDatabase>(context, "hitokoma.db").setDriver(AndroidSQLiteDriver()).build()
    }
}
