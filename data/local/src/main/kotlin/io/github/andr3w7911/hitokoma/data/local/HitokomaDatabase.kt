package io.github.andr3w7911.hitokoma.data.local

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.AndroidSQLiteDriver

@Database(entities = [SavedDetection::class], version = 1)
abstract class HitokomaDatabase : RoomDatabase() {
    abstract fun detections(): DetectionDao

    companion object {
        fun open(context: Context): HitokomaDatabase =
            Room.databaseBuilder<HitokomaDatabase>(context, "hitokoma.db").setDriver(AndroidSQLiteDriver()).build()
    }
}
