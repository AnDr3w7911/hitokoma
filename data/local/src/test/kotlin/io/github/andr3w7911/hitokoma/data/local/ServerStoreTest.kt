package io.github.andr3w7911.hitokoma.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.ListChoice
import io.github.andr3w7911.hitokoma.data.komga.ListFilter
import io.github.andr3w7911.hitokoma.data.komga.ListOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** Without Robolectric, DataStore takes this for an old Android and saves in a way that fails on Windows with some JDKs. */
@RunWith(RobolectricTestRunner::class)
class ServerStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "server.preferences_pb") }
    private val server = KomgaServer("https://example.com", "secret")

    /** Stands in for the Keystore, which only exists on a device. */
    private class ReversingCipher(private val keyLost: Boolean = false, private val slow: Boolean = false) : SecretCipher {
        override fun encrypt(plain: String) = plain.reversed()
        override fun decrypt(encrypted: String): String? {
            if (slow) Thread.sleep(200)
            return if (keyLost) null else encrypted.reversed()
        }
    }

    /** Opens the store as a fresh app start would. */
    private fun appStart(cipher: SecretCipher = ReversingCipher(), block: suspend (ServerStore) -> Unit) = runBlocking {
        val job = Job()
        val scope = CoroutineScope(Dispatchers.IO + job)
        block(ServerStore.open(cipher, scope) { file })
        job.cancelAndJoin()
    }

    private suspend fun ServerStore.loaded() = saved.first { it != SavedServer.Loading }

    @Test fun `starts without a server`() = appStart {
        assertEquals(SavedServer.None, it.loaded())
        assertNull(it.current)
    }

    @Test fun `remembers the server after a restart, without storing the plain key`() {
        appStart { it.save(server) }
        assertFalse("secret" in file.readBytes().decodeToString())
        appStart {
            assertEquals(SavedServer.Found(server), it.loaded())
            assertEquals("secret", it.current?.apiKey)
        }
    }

    @Test fun `has the new server as soon as it's saved`() = appStart(ReversingCipher(slow = true)) {
        it.save(server)
        assertEquals(server, it.current)
    }

    @Test fun `doesn't save a key it can't read back`() = appStart(ReversingCipher(keyLost = true)) {
        val failure = runCatching { it.save(server) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertFalse("secret" in failure!!.stackTraceToString())
        assertFalse(file.exists())
    }

    @Test fun `remembers which key the app made`() {
        val own = server.copy(keyId = "0ABC")
        appStart { it.save(own) }
        appStart {
            assertEquals(SavedServer.Found(own), it.loaded())
            it.save(server) // With a key the user made.
        }
        appStart { assertEquals(SavedServer.Found(server), it.loaded()) }
    }

    @Test fun `forgets the server after signing out`() {
        appStart { it.save(server.copy(keyId = "0ABC")); it.clear() }
        assertFalse("0ABC" in file.readBytes().decodeToString())
        appStart { assertEquals(SavedServer.None, it.loaded()) }
    }

    @Test fun `remembers the picked library, or that it's all of them`() {
        appStart {
            it.save(server)
            assertNull(it.library.first())
            it.pickLibrary(PickedLibrary("0LIB"))
        }
        appStart {
            assertEquals(PickedLibrary("0LIB"), it.library.first())
            it.pickLibrary(PickedLibrary(null))
        }
        appStart { assertEquals(PickedLibrary(null), it.library.first()) }
    }

    @Test fun `forgets the picked library after signing out, and on another server`() {
        appStart {
            it.save(server)
            it.pickLibrary(PickedLibrary("0LIB"))
            it.save(server.copy(apiKey = "another"))
            assertEquals("It's still the same server", PickedLibrary("0LIB"), it.library.first())
            it.save(server.copy(url = "https://example.org"))
            assertNull(it.library.first())
            it.pickLibrary(PickedLibrary("0LIB"))
            it.clear()
            assertNull(it.library.first())
        }
        assertFalse("0LIB" in file.readBytes().decodeToString())
    }

    @Test fun `remembers how the user wants to see each list, until they sign out`() {
        val latest = ListChoice(ListOrder.Added, ListFilter.Unfinished)
        appStart {
            it.save(server)
            assertEquals(ListChoice(ListOrder.Title, ListFilter.Everything), it.choice(ListTab.Books).first())
            it.choose(ListTab.Books, latest)
        }
        appStart {
            assertEquals(latest, it.choice(ListTab.Books).first())
            assertEquals(ListChoice(), it.choice(ListTab.Series).first())
            it.pickLibrary(PickedLibrary("0LIB"))
            assertEquals("It's for all libraries", latest, it.choice(ListTab.Books).first())
            it.clear()
            assertEquals(ListChoice(), it.choice(ListTab.Books).first())
        }
    }

    @Test fun `picking a library doesn't sign the user out if the Keystore fails just then`() {
        val failsLater = object : SecretCipher by ReversingCipher() {
            var hasFailed = false
            override fun decrypt(encrypted: String) = if (hasFailed) null else encrypted.reversed()
        }
        appStart(failsLater) {
            it.save(server)
            failsLater.hasFailed = true
            it.pickLibrary(PickedLibrary("0LIB"))
            it.library.first { picked -> picked != null }
            delay(1_500) // It would give up after three tries.
            assertEquals(SavedServer.Found(server), it.saved.value)
        }
    }

    @Test fun `leaves nothing behind when the saved key can't be read back`() = runTest {
        val job = Job()
        val failsOnceSaved = object : SecretCipher by ReversingCipher() {
            var tries = 0
            override fun decrypt(encrypted: String) = if (tries++ == 0) encrypted.reversed() else null
        }
        val store = ServerStore.open(failsOnceSaved, CoroutineScope(Dispatchers.IO + job)) { file }
        assertTrue(runCatching { store.save(server) }.exceptionOrNull() is IllegalStateException)
        job.cancelAndJoin()
        appStart { assertEquals(SavedServer.None, it.loaded()) }
    }

    @Test fun `starts over when the file is damaged`() {
        file.writeText("not what DataStore writes")
        appStart {
            assertEquals(SavedServer.None, it.loaded())
            it.save(server)
            assertEquals(SavedServer.Found(server), it.saved.first { saved -> saved is SavedServer.Found })
        }
    }

    @Test fun `tries again when the file can't be read at first`() = runBlocking {
        val job = Job()
        var reads = 0
        val storage = object : DataStore<Preferences> {
            override val data = flow {
                if (reads++ == 0) throw IOException("busy")
                emit(preferencesOf(stringPreferencesKey("server_url") to server.url, stringPreferencesKey("server_api_key") to "terces"))
                awaitCancellation()
            }
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences) = error("not used")
        }
        val store = ServerStore(storage, ReversingCipher(), CoroutineScope(Dispatchers.IO + job))
        assertEquals(SavedServer.None, store.loaded())
        withTimeout(10_000) { assertEquals(SavedServer.Found(server), store.saved.first { it is SavedServer.Found }) }
        job.cancelAndJoin()
    }

    @Test fun `tries again when the Keystore fails for a moment`() {
        appStart { it.save(server) }
        val busyAtFirst = object : SecretCipher by ReversingCipher() {
            var tries = 0
            override fun decrypt(encrypted: String) = if (tries++ == 0) null else encrypted.reversed()
        }
        appStart(busyAtFirst) { assertEquals(SavedServer.Found(server), it.loaded()) }
    }

    @Test fun `asks to sign in again when the encryption key is lost`() {
        appStart { it.save(server) }
        appStart(ReversingCipher(keyLost = true)) { assertEquals(SavedServer.None, it.loaded()) }
    }
}
