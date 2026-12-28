package io.github.andr3w7911.hitokoma.ui

import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaSlice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListLoaderTest {
    private val asked = mutableListOf<Int>()
    private var failing = false

    private fun TestScope.loader(vararg slices: List<String>) = ListLoader<String>(this, id = { it }) { index ->
        asked += index
        if (failing) throw KomgaException.ServerError(500)
        KomgaSlice(slices[index], last = index == slices.lastIndex)
    }

    @Test fun `loads slices in order and stops at the last`() = runTest {
        val loader = loader(listOf("a", "b"), listOf("c"))
        loader.loadMore()       // Already loading, so ignored.
        runCurrent()
        assertEquals(listOf("a", "b"), loader.state.value.items)
        assertFalse(loader.state.value.complete)
        loader.loadMore()
        runCurrent()
        loader.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b", "c"), loader.state.value.items)
        assertTrue(loader.state.value.complete)
        assertEquals(listOf(0, 1), asked)
    }

    @Test fun `keeps what it has after a failure and retries the same slice`() = runTest {
        val loader = loader(listOf("a"), listOf("b"))
        runCurrent()
        failing = true
        loader.loadMore()
        runCurrent()
        assertEquals(listOf("a"), loader.state.value.items)
        assertTrue(loader.state.value.error is KomgaException.ServerError)
        failing = false
        loader.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b"), loader.state.value.items)
        assertEquals(null, loader.state.value.error)
        assertEquals(listOf(0, 1, 1), asked)
    }

    /** The items a server has by now, in slices of this [size]. */
    private fun TestScope.loader(items: List<String>, size: Int = 2) = ListLoader<String>(this, id = { it }) { index ->
        asked += index
        val slices = items.chunked(size)
        KomgaSlice(slices.getOrNull(index).orEmpty(), last = index >= slices.lastIndex, totalElements = items.size)
    }

    @Test fun `skips nothing when items have left the list on the server`() = runTest {
        val items = ('a'..'j').map { it.toString() }.toMutableList()
        val loader = loader(items)
        repeat(2) { runCurrent(); loader.loadMore() }
        runCurrent()
        items -= listOf("a", "b", "d")
        do {
            loader.loadMore()
            runCurrent()
        } while (!loader.state.value.complete)
        assertEquals("What has left stays", ('a'..'j').map { it.toString() }, loader.state.value.items)
    }

    @Test fun `skips nothing when so many have left that the next slice is empty`() = runTest {
        val items = ('a'..'e').map { it.toString() }.toMutableList()
        val loader = loader(items)
        runCurrent()
        loader.loadMore()
        runCurrent()
        items -= listOf("a", "b")
        loader.loadMore()
        runCurrent()
        assertEquals(('a'..'e').map { it.toString() }, loader.state.value.items)
        assertTrue(loader.state.value.complete)
    }

    @Test fun `goes back no further than it has to`() = runTest {
        val items = (1..50).map { "$it" }.toMutableList()
        val loader = loader(items, size = 10)
        repeat(2) { runCurrent(); loader.loadMore() }
        runCurrent()
        items -= listOf("1", "2", "3", "4")
        loader.loadMore()
        runCurrent()
        assertEquals((1..34).map { "$it" }, loader.state.value.items)
        assertEquals(listOf(0, 1, 2, 3, 2), asked)
    }

    @Test fun `skips nothing when one has left and more were added`() = runTest {
        val items = ('a'..'d').map { it.toString() }.toMutableList()
        val loader = loader(items)
        runCurrent()
        items -= "a"
        items += listOf("e", "f")
        do {
            loader.loadMore()
            runCurrent()
        } while (!loader.state.value.complete)
        assertEquals(('a'..'f').map { it.toString() }, loader.state.value.items)
    }

    @Test fun `gets on while the server adds something before each request`() = runTest {
        val items = ('a'..'f').map { it.toString() }.toMutableList()
        val loader = ListLoader<String>(this, id = { it }) { index ->
            asked += index
            items += "new ${asked.size}"
            KomgaSlice(items.chunked(2)[index], last = false, totalElements = items.size)
        }
        runCurrent()
        loader.loadMore()
        runCurrent()
        assertEquals(('a'..'d').map { it.toString() }, loader.state.value.items)
        assertEquals(listOf(0, 1, 0, 1), asked)
    }

    @Test fun `only goes back if something has left`() = runTest {
        val items = ('b'..'e').map { it.toString() }.toMutableList()
        val loader = loader(items)
        runCurrent()
        items.add(0, "a")
        loader.loadMore()
        runCurrent()
        assertEquals(listOf("b", "c", "d"), loader.state.value.items)
        assertEquals(listOf(0, 1), asked)
    }

    @Test fun `starts over, without what was still on its way`() = runTest {
        val answers = mutableListOf<CompletableDeferred<List<String>>>()
        val loader = ListLoader<String>(this, id = { it }) { index ->
            asked += index
            val items = CompletableDeferred<List<String>>().also { answers += it }.await()
            KomgaSlice(items, last = false, totalElements = 9 - answers.size) // One less each time.
        }
        runCurrent()
        answers[0].complete(listOf("a"))
        runCurrent()
        loader.loadMore()
        runCurrent()
        loader.restart()
        assertEquals(LoadedList<String>(loading = true), loader.state.value)
        runCurrent()
        answers[1].complete(listOf("b"))
        runCurrent()
        assertEquals(emptyList<String>(), loader.state.value.items)
        answers[2].complete(listOf("c"))
        runCurrent()
        assertEquals(LoadedList(listOf("c")), loader.state.value)
        assertEquals(listOf(0, 1, 0), asked)
    }

    @Test fun `a failure from before a restart doesn't count`() = runTest {
        val answers = mutableListOf<CompletableDeferred<KomgaSlice<String>>>()
        val loader = ListLoader<String>(this, id = { it }) {
            CompletableDeferred<KomgaSlice<String>>().also { answers += it }.await()
        }
        runCurrent()
        answers[0].completeExceptionally(KomgaException.ServerError(500))
        loader.restart() // Before the loader gets to see that.
        runCurrent()
        assertEquals(LoadedList<String>(loading = true), loader.state.value)
        answers[1].complete(KomgaSlice(listOf("a"), last = true))
        runCurrent()
        assertEquals(LoadedList(listOf("a"), complete = true), loader.state.value)
    }

    @Test fun `replaces an item in its place, and adds none`() = runTest {
        val loader = ListLoader(this, id = { it.take(1) }) { KomgaSlice(listOf("a1", "b1", "c1"), last = true) }
        runCurrent()
        loader.replace("b2")
        loader.replace("d2")
        assertEquals(listOf("a1", "b2", "c1"), loader.state.value.items)
    }

    @Test fun `goes on when a slice only has repeats`() = runTest {
        val loader = loader(listOf("a", "b"), listOf("a", "b"), listOf("c"))
        runCurrent()
        loader.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b", "c"), loader.state.value.items)
        assertTrue(loader.state.value.complete)
        assertFalse(loader.state.value.loading)
    }

    @Test fun `goes on when a slice only has what's left out`() = runTest {
        val slices = listOf(listOf("a", "x1"), listOf("x2", "x3"), listOf("x4", "b"))
        val loader = ListLoader(this, id = { it }, keep = { !it.startsWith("x") }) { index ->
            asked += index
            KomgaSlice(slices[index], last = index == slices.lastIndex)
        }
        runCurrent()
        assertEquals(listOf("a"), loader.state.value.items)
        loader.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b"), loader.state.value.items)
        assertEquals(listOf(0, 1, 2), asked)
    }

    @Test fun `stops at an empty slice, even if the server says there's more`() = runTest {
        val loader = loader(listOf("a"), emptyList(), listOf("b"))
        runCurrent()
        loader.loadMore()
        runCurrent()
        assertTrue(loader.state.value.complete)
        assertEquals(listOf(0, 1), asked)
    }

    @Test fun `shows an item once when the server repeats it`() = runTest {
        val loader = loader(listOf("a", "b"), listOf("b", "c"))
        runCurrent()
        loader.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b", "c"), loader.state.value.items)
    }
}
