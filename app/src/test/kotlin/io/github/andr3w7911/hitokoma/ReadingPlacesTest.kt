package io.github.andr3w7911.hitokoma

import android.database.SQLException
import io.github.andr3w7911.hitokoma.data.local.PlaceDao
import io.github.andr3w7911.hitokoma.data.local.SavedPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ReadingPlacesTest {
    /** Takes longer for the first changes than for later ones. */
    private class Places : PlaceDao {
        val saved = mutableMapOf<String, SavedPlace>()
        var failure: Exception? = null
        var savedOn: Thread? = null
        private var pause = 1_000L

        private suspend fun <T> use(how: () -> T): T {
            pause /= 2
            delay(pause)
            failure?.let { throw it }
            return how()
        }

        override suspend fun find(book: String) = use { saved[book] }
        override suspend fun save(place: SavedPlace) {
            savedOn = Thread.currentThread()
            use { saved[place.book] = place }
        }

        override suspend fun forget(book: String) = use { saved -= book }
        override suspend fun clear() = use { saved.clear() }
    }

    private val saved = Places()

    @Test
    fun `finds the last place, also while that's still being saved`() = runTest {
        val places = ReadingPlaces(saved, backgroundScope)
        places.save(SavedPlace("one", page = 1, panel = 2))
        places.save(SavedPlace("one", page = 2, panel = 0))
        assertEquals(SavedPlace("one", page = 2, panel = 0), places.find("one"))
        places.save(SavedPlace("one", page = 2, panel = 1))
        places.forget("one")
        assertEquals(null, places.find("one"))
    }

    @Test
    fun `doesn't keep the main thread waiting`() = runBlocking {
        val places = ReadingPlaces(saved, CoroutineScope(Dispatchers.IO))
        places.save(SavedPlace("one", page = 1, panel = 2))
        assertEquals(SavedPlace("one", page = 1, panel = 2), places.find("one"))
        assertNotEquals(Thread.currentThread(), saved.savedOn)
    }

    @Test
    fun `saves nothing after everything was cleared`() = runTest {
        val places = ReadingPlaces(saved, backgroundScope)
        places.save(SavedPlace("one", page = 1, panel = 2))
        places.clear()
        testScheduler.advanceUntilIdle()
        assertEquals(emptyMap<String, SavedPlace>(), saved.saved)
    }

    @Test
    fun `does without the database if that can't be used`() = runTest {
        val places = ReadingPlaces(saved, backgroundScope)
        saved.failure = SQLException("The phone is full")
        places.save(SavedPlace("one", page = 1, panel = 2))
        assertEquals(null, places.find("one"))
        places.clear()
        saved.failure = null
        places.save(SavedPlace("one", page = 1, panel = 2))
        assertEquals(SavedPlace("one", page = 1, panel = 2), places.find("one"))
    }
}
