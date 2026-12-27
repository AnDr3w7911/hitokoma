package io.github.andr3w7911.hitokoma.data.local

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SavedPlaceTest {
    private val app = RuntimeEnvironment.getApplication()
    private var database = HitokomaDatabase.open(app)
    private val places get() = database.places()

    @After
    fun tearDown() = database.close()

    @Test
    fun `finds the last place in each book, also after the app was closed`() = runTest {
        places.save(SavedPlace("one", page = 3, panel = 1))
        places.save(SavedPlace("two", page = 7, panel = 0))
        places.save(SavedPlace("one", page = 4, panel = 2))
        database.close()
        database = HitokomaDatabase.open(app)
        assertEquals(SavedPlace("one", page = 4, panel = 2), places.find("one"))
        assertEquals(SavedPlace("two", page = 7, panel = 0), places.find("two"))
        assertEquals(null, places.find("three"))
    }

    @Test
    fun `forgets one book, or all of them`() = runTest {
        for (book in listOf("one", "two", "three")) places.save(SavedPlace(book, page = 3, panel = 1))
        places.forget("one")
        assertEquals(listOf(null, 3, 3), listOf("one", "two", "three").map { places.find(it)?.page })
        places.clear()
        assertEquals(listOf(null, null), listOf("two", "three").map { places.find(it) })
    }
}
