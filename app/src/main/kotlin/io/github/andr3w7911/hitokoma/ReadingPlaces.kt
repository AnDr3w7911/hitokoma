package io.github.andr3w7911.hitokoma

import io.github.andr3w7911.hitokoma.data.local.PlaceDao
import io.github.andr3w7911.hitokoma.data.local.SavedPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

/**
 * Remembers the panel the user left each book at. [scope] has to outlive the reader, because the panel is saved after the
 * user has left it.
 */
class ReadingPlaces(private val saved: PlaceDao, private val scope: CoroutineScope) {
    /** Lets everyone in by turns, so a book that's opened again right away finds the panel it was just left at. */
    private val turn = Mutex()

    suspend fun find(book: String): SavedPlace? = turn.withLock { ifPossible { saved.find(book) } }

    fun save(place: SavedPlace) = change { saved.save(place) }

    fun forget(book: String) = change { saved.forget(book) }

    suspend fun clear() {
        turn.withLock { ifPossible { saved.clear() } }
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
