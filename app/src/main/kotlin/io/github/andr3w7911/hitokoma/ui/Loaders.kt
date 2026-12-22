package io.github.andr3w7911.hitokoma.ui

import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaSlice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

/** Loads one thing from Komga right away, and again on [load] after a failure. */
class Loader<T>(private val scope: CoroutineScope, private val fetch: suspend () -> T) {
    private val _state = MutableStateFlow<Load<T>>(Load.Loading)
    val state: StateFlow<Load<T>> = _state.asStateFlow()
    private var job: Job? = null

    init {
        load()
    }

    fun load() {
        if (job?.isActive == true) return
        _state.value = Load.Loading
        job = scope.launch {
            _state.value = try {
                Load.Ready(fetch())
            } catch (e: KomgaException) {
                Load.Failed(e)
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
 * the server between slices, an item can come back twice; [id] is used to keep only the first.
 */
class ListLoader<T>(
    private val scope: CoroutineScope,
    private val id: (T) -> String,
    private val fetch: suspend (index: Int) -> KomgaSlice<T>,
) {
    private val _state = MutableStateFlow(LoadedList<T>())
    val state: StateFlow<LoadedList<T>> = _state.asStateFlow()
    private var nextIndex = 0

    init {
        loadMore()
    }

    /** Does nothing while a slice is loading or when there are no more. */
    fun loadMore() {
        val now = _state.value
        if (now.loading || now.complete) return
        _state.value = now.copy(loading = true, error = null)
        scope.launch {
            try {
                val slice = fetch(nextIndex++)
                _state.update {
                    it.copy(items = (it.items + slice.content).distinctBy(id), loading = false, complete = slice.last)
                }
            } catch (e: KomgaException) {
                nextIndex--
                _state.update { it.copy(loading = false, error = e) }
            }
        }
    }
}
