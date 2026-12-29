package io.github.andr3w7911.hitokoma.data.local

import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SavedReadListTest {
    private val app = RuntimeEnvironment.getApplication()
    private var database = HitokomaDatabase.open(app)
    private val readLists get() = database.readLists()

    @After
    fun tearDown() = database.close()

    @Test
    fun `finds the last read list of each book, also after the app was closed`() = runTest {
        readLists.save(SavedReadList("one", "a"))
        readLists.save(SavedReadList("two", "a"))
        readLists.save(SavedReadList("one", "b"))
        database.close()
        database = HitokomaDatabase.open(app)
        assertEquals(listOf("b", "a", null), listOf("one", "two", "three").map { readLists.find(it) })
    }

    @Test
    fun `forgets the read list of one book, or of all of them`() = runTest {
        for (book in listOf("one", "two", "three")) readLists.save(SavedReadList(book, "a"))
        readLists.forget("one")
        assertEquals(listOf(null, "a", "a"), listOf("one", "two", "three").map { readLists.find(it) })
        readLists.clear()
        assertEquals(listOf(null, null), listOf("two", "three").map { readLists.find(it) })
    }
}
