package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.local.PlaceDao
import io.github.andr3w7911.hitokoma.data.local.ReadListDao
import io.github.andr3w7911.hitokoma.data.local.SavedPlace
import io.github.andr3w7911.hitokoma.data.local.SavedReadList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

/**
 * Remembers the panel the user left each book at, and the read list they last read it in. A finished book keeps that until
 * they go on to the next one, because they can close it at its end. [scope] has to outlive the reader, because the panel
 * is saved after the user has left it.
 */
class ReadingPlaces(
    private val saved: PlaceDao,
    private val readLists: ReadListDao,
    private val scope: CoroutineScope,
) {
    /** Lets everyone in by turns, so a book that's opened again right away finds the panel it was just left at. */
    private val turn = Mutex()

    suspend fun find(book: String): SavedPlace? = turn.withLock { ifPossible { saved.find(book) } }

    fun save(place: SavedPlace) = change { saved.save(place) }

    fun forget(book: String) = change { saved.forget(book) }

    /** The ID of the read list. */
    suspend fun findReadList(book: String): String? = turn.withLock { ifPossible { readLists.find(book) } }

    fun saveReadList(book: String, list: String) = change { readLists.save(SavedReadList(book, list)) }

    fun forgetReadList(book: String) = change { readLists.forget(book) }

    suspend fun clear() {
        turn.withLock {
            ifPossible { saved.clear() }
            ifPossible { readLists.clear() }
        }
    }

    /** Undispatched, so that it gets in line before this returns. */
    private fun change(how: suspend () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            turn.withLock {
                yield() // From here on, it's on a thread of the scope. The caller's is the main one.
                ifPossible(how)
            }
        }
    }
}
