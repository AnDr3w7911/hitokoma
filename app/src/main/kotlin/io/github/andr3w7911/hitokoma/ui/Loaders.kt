package io.github.andr3w7911.hitokoma.ui

import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaSlice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val error: KomgaException) : Load<Nothing>
}

/** Loads one thing from Komga, right away if it's [eager], and again on [load] after a failure. */
class Loader<T>(private val scope: CoroutineScope, eager: Boolean = true, private val fetch: suspend () -> T) {
    private val _state = MutableStateFlow<Load<T>>(Load.Loading)
    val state: StateFlow<Load<T>> = _state.asStateFlow()
    private var job: Job? = null

    init {
        if (eager) load()
    }

    fun load() {
        _state.value = Load.Loading
        ask()
    }

    /** Loads it again. What's there stays until the answer comes, also if that's a failure. */
    fun refresh() {
        if (_state.value !is Load.Ready) _state.value = Load.Loading
        ask()
    }

    private fun ask() {
        job?.cancel() // It may still wait for an answer that can't come any more, if the phone changed networks.
        job = scope.launch {
            try {
                _state.value = Load.Ready(fetch())
            } catch (e: KomgaException) {
                ensureActive() // It may have failed just before it was cancelled.
                if (_state.value !is Load.Ready) _state.value = Load.Failed(e)
            }
        }
    }
}

data class LoadedList<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val complete: Boolean = false,
    val error: KomgaException? = null,
)

/**
 * Loads a long list one slice at a time, as the user scrolls towards the end of what's there. When the list changes on
 * the server between slices, an item can come back twice; [id] is used to keep only the first. What the list isn't
 * supposed to [keep] is left out. What has left the list on the server stays until a [restart].
 */
class ListLoader<T>(
    private val scope: CoroutineScope,
    private val id: (T) -> String,
    private val keep: (T) -> Boolean = { true },
    private val fetch: suspend (index: Int) -> KomgaSlice<T>,
) {
    private val _state = MutableStateFlow(LoadedList<T>())
    val state: StateFlow<LoadedList<T>> = _state.asStateFlow()
    private var nextIndex = 0

    /** How many items the server had in the whole list when it sent the last slice. */
    private var total = 0
    private var job: Job? = null

    init {
        loadMore()
    }

    /** Starts over, with nothing in the list. */
    fun restart() {
        job?.cancel()
        nextIndex = 0
        total = 0
        _state.value = LoadedList(loading = true)
        load()
    }

    /** Does nothing while a slice is loading or when there are no more. */
    fun loadMore() {
        val now = _state.value
        if (now.loading || now.complete) return
        _state.value = now.copy(loading = true, error = null)
        load()
    }

    private fun load() {
        job = scope.launch {
            try {
                var isFirst = true
                do {
                    val slice = nextSlice(isFirst)
                    isFirst = false
                    val before = _state.value.items
                    val items = (before + slice.content.filter(keep)).distinctBy(id)
                    val complete = slice.last || slice.content.isEmpty()
                    // The user can't scroll any further if nothing was added, so nothing else would ask for the next slice.
                    val goOn = !complete && items.size == before.size
                    _state.update { it.copy(items = items, loading = goOn, complete = complete) }
                } while (goOn)
            } catch (e: KomgaException) {
                ensureActive() // It may have failed just before a restart.
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }

    /**
     * When something has left the list on the server, what comes after it has moved up, maybe into a slice that's already
     * here. So if the list has another length now, this goes back to a slice with something that's in the list. It
     * doesn't notice if exactly as many were added. A longer list only counts for the slice that [isFirst] after the
     * user scrolled down, because a scan may add something before every request.
     */
    private suspend fun nextSlice(isFirst: Boolean): KomgaSlice<T> {
        var slice = fetch(nextIndex)
        if (slice.totalElements < total || (isFirst && slice.totalElements > total)) {
            val known = _state.value.items.map(id).toSet()
            while (nextIndex > 0 && slice.content.none { id(it) in known }) slice = fetch(--nextIndex)
        }
        total = slice.totalElements
        nextIndex++
        return slice
    }

    /** Puts [item] in the place of the one with the same [id], if that's in the list. */
    fun replace(item: T) = _state.update { list ->
        list.copy(items = list.items.map { if (id(it) == id(item)) item else it })
    }
}
