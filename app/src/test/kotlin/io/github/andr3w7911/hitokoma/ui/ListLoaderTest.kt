package io.github.andr3w7911.hitokoma.ui

import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaSlice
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

    @Test fun `doesn't go through a whole library of what's left out`() = runTest {
        val loader = ListLoader(this, id = { it }, keep = { it == "a" }) { index ->
            asked += index
            KomgaSlice(listOf(if (index == 0) "a" else "x$index"), last = false)
        }
        runCurrent()
        assertFalse(loader.state.value.complete)
        loader.loadMore()
        runCurrent()
        assertEquals(LoadedList(listOf("a"), complete = true), loader.state.value)
        assertEquals((0..5).toList(), asked)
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
