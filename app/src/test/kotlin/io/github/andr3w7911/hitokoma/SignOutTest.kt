package io.github.andr3w7911.hitokoma

import android.app.Application
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.disk.DiskCache
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.komgaHttpClient
import io.github.andr3w7911.hitokoma.data.local.HitokomaDatabase
import io.github.andr3w7911.hitokoma.data.local.SavedDetection
import io.github.andr3w7911.hitokoma.data.local.SavedPlace
import io.github.andr3w7911.hitokoma.data.local.SecretCipher
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import io.github.andr3w7911.hitokoma.ui.AppMenu
import io.github.andr3w7911.hitokoma.ui.SignOutViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException

/** Signing out when something gets in the way. [AppTest] covers the normal case. */
@RunWith(RobolectricTestRunner::class)
class SignOutTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    /** Storage that can be full, or slow. */
    private class Storage : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        var full = false
        var ready = CompletableDeferred(Unit)
        var writing = CompletableDeferred<Unit>()

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            if (full) throw IOException("No space left on device")
            writing.complete(Unit)
            ready.await()
            return transform(data.value).also { data.value = it }
        }
    }

    private object PlainCipher : SecretCipher {
        override fun encrypt(plain: String) = plain
        override fun decrypt(encrypted: String) = encrypted
    }

    private val storage = Storage()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ServerStore(storage, PlainCipher, scope)
    private val server = KomgaServer("https://komga.example.com", "good-key", keyId = "0")
    private val komga = FakeKomga("good-key")
    private val api = KomgaApi(komgaHttpClient(komga.engine) { store.current }) { store.current }
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val database = HitokomaDatabase.open(app)
    private val detector = object : PanelDetector {
        override suspend fun detect(page: PagePixels) = Detection.ModelsMissing
    }
    private val detections = PageDetections(detector, database.detections(), "version")
    private val places = ReadingPlaces(database.places(), database.readLists(), scope)
    private val thumbnails = PageThumbnails(app)
    private val signOut = SignOut(app, store, api, detections, places, thumbnails)

    @OptIn(DelicateCoilApi::class)
    @After
    fun tearDown() {
        scope.cancel()
        database.close()
        stopKoin()
        thumbnails.loader.diskCache?.shutdown() // Windows can't delete the test's folder while the cache has a file open.
        SingletonImageLoader.reset()
    }

    @Test
    fun `says so when the key couldn't be removed`() {
        runBlocking { store.save(server) }
        storage.full = true
        val model = SignOutViewModel(signOut)
        val activity = ActivityScenario.launch(MainActivity::class.java)
        activity.onActivity { it.setContent { AppMenu(onLicenses = {}, model) } }
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Sign out").performClick()
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.waitForIdle()
            compose.onAllNodes(hasText("Couldn’t sign out")).fetchSemanticsNodes().isNotEmpty()
        }
        assertNotEquals(emptyPreferences(), storage.data.value)
        assertEquals("The phone still needs it", setOf(FakeKomga.OWN_KEY), komga.keyNames)
        compose.onNodeWithText("OK").performClick()
        compose.onNodeWithText("Couldn’t sign out").assertDoesNotExist()
        compose.onNodeWithContentDescription("More options").assertIsDisplayed()
        activity.close()
    }

    @Test
    fun `finishes when the screen closes meanwhile`() = runBlocking {
        store.save(server)
        val slow = CompletableDeferred<Unit>()
        storage.ready = slow
        storage.writing = CompletableDeferred()
        val job = launch(Dispatchers.Default) { signOut() }
        storage.writing.await()
        job.cancel()
        slow.complete(Unit)
        job.join()
        assertEquals(emptyPreferences(), storage.data.value)
        assertEquals(emptySet<String>(), komga.keyNames)
    }

    @Test
    fun `succeeds when Komga can't be reached or doesn't know the key any more`() = runBlocking {
        store.save(server)
        komga.failure = SocketTimeoutException()
        assertTrue(signOut())
        assertEquals(emptyPreferences(), storage.data.value)
        assertEquals(setOf(FakeKomga.OWN_KEY), komga.keyNames)

        store.save(server)
        komga.failure = null
        komga.removeKeys()
        assertTrue(signOut())
        assertEquals(emptyPreferences(), storage.data.value)
    }

    @Test
    fun `forgets what was found on the pages, where the user was and which read list they were reading`() = runBlocking {
        store.save(server)
        database.detections().save(SavedDetection("page", "version", emptyList(), emptyList()))
        places.save(SavedPlace("book", page = 3, panel = 1))
        places.saveReadList("book", "list")
        assertTrue(signOut())
        assertEquals(null, database.detections().find("page", "version"))
        assertEquals(null, database.places().find("book"))
        assertEquals(null, database.readLists().find("book"))
    }

    @OptIn(DelicateCoilApi::class)
    @Test
    fun `finishes when the database can't be opened`() = runBlocking {
        var cleared = false
        val images = SingletonImageLoader.get(app)
        val cache = object : DiskCache by images.diskCache!! {
            override fun clear() {
                cleared = true
            }
        }
        SingletonImageLoader.setUnsafe(images.newBuilder().diskCache(cache).build())
        assertTrue("Room can't lock the file now", File("${app.getDatabasePath("hitokoma.db")}.lck").mkdirs())
        store.save(server)
        assertTrue(signOut())
        assertTrue(cleared)
        assertEquals(emptyPreferences(), storage.data.value)
        assertEquals(emptySet<String>(), komga.keyNames)
    }

    @OptIn(DelicateCoilApi::class)
    @Test
    fun `removes the key from Komga without waiting for the images`() = runBlocking {
        var removedMeanwhile = false
        val images = SingletonImageLoader.get(ApplicationProvider.getApplicationContext())
        val slowCache = object : DiskCache by images.diskCache!! {
            override fun clear() {
                repeat(500) { if (komga.keyNames.isNotEmpty()) Thread.sleep(10) }
                removedMeanwhile = komga.keyNames.isEmpty()
            }
        }
        SingletonImageLoader.setUnsafe(images.newBuilder().diskCache(slowCache).build())
        store.save(server)
        assertTrue(signOut())
        assertTrue(removedMeanwhile)
    }
}
