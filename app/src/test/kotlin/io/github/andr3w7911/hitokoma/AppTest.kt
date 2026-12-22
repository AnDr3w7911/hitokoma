package io.github.andr3w7911.hitokoma

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.core.view.WindowCompat
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import io.github.andr3w7911.hitokoma.data.komga.LocalNetworkException
import io.github.andr3w7911.hitokoma.data.local.SecretCipher
import io.github.andr3w7911.hitokoma.ui.browse.LibrariesViewModel
import io.github.andr3w7911.hitokoma.ui.connect.ConnectViewModel
import io.ktor.client.engine.HttpClientEngine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/** Walks through the real app, with only the server and the Android Keystore replaced. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Needed to decode images.
class AppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val komga = FakeKomga(apiKey = "good-key")
    private var librariesClosed = false
    private var keyLost = false
    private val images get() = SingletonImageLoader.get(ApplicationProvider.getApplicationContext())

    /**
     * Robolectric's graphics library finishes setting itself up when it's first given a file or a buffer. If a second
     * thread does the same meanwhile, it can stop the whole test run with "Class not found: java/nio/LongBuffer". The app
     * loads several images at once, so give it a buffer before that. On Windows it reads images another way.
     */
    @Before
    fun finishSettingUpGraphics() {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(ByteBuffer.allocateDirect(4))
    }

    @Before
    fun replaceOutsideWorld() {
        loadKoinModules(
            module {
                single<HttpClientEngine> { komga.engine }
                viewModel { LibrariesViewModel(get(), get()).apply { addCloseable { librariesClosed = true } } }
                single<SecretCipher> {
                    object : SecretCipher {
                        override fun encrypt(plain: String) = plain.reversed()
                        override fun decrypt(encrypted: String) = if (keyLost) null else encrypted.reversed()
                    }
                }
            },
        )
        // In tests, Coil's cache is in the computer's temp folder, where it outlives them.
        images.diskCache?.clear()
    }

    @OptIn(DelicateCoilApi::class)
    @After
    fun tearDown() {
        stopKoin()
        SingletonImageLoader.reset()
    }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        compose.waitForIdle() // Lets the app do its work, which a condition outside the screen wouldn't.
        condition()
    }

    private fun waitFor(what: SemanticsMatcher) = waitUntil { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    private fun waitFor(text: String) = waitFor(hasText(text))

    private fun tap(text: String) {
        waitFor(text)
        compose.onNodeWithText(text).performClick()
    }

    private fun type(label: String, text: String) {
        compose.onNodeWithText(label).performTextClearance()
        compose.onNodeWithText(label).performTextInput(text)
    }

    private fun signIn() {
        waitFor("Connect to Komga")
        type("Server address", "komga.example.com")
        type("API key", "good-key")
        tap("Connect")
        waitFor("Comics")
    }

    private fun openIssue1() {
        signIn()
        tap("Comics")
        tap("Space / Patrol?")
        tap("Issue 1")
    }

    @Test
    fun `signs in when more lines were pasted along with the address and key`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "https://komga.example.com\nThis is the one behind nginx.\n")
            compose.onNodeWithText("https://komga.example.com").assertIsDisplayed()
            type("API key", "good-key\nMade for the phone.")
            tap("Connect")
            waitFor("Comics")
        }
    }

    @Test
    fun `explains what's wrong when signing in fails`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "http://komga.example.com")
            type("API key", "bad-key")
            tap("Connect")
            waitFor("Use an https:// address, so your API key isn’t sent in the open.")
            type("Server address", "komga.example.com")
            tap("Connect")
            waitFor("Komga didn’t accept the API key.")
            type("Server address", "komga.example.com/elsewhere")
            type("API key", "good-key")
            tap("Connect")
            waitFor("Something answered at this address, but it isn’t Komga.")
            for (key in listOf(" ", "kéy", "good key")) {
                type("API key", key)
                tap("Connect")
                waitFor("That doesn’t look like an API key.")
            }
            type("API key", "good-key")
            type("Server address", "what!")
            tap("Connect")
            waitFor(hasText("That doesn’t look like a server address.", substring = true))
            type("Server address", " ")
            tap("Connect")
            waitFor("Enter your server’s address.")
        }
    }

    @Test
    fun `says so when the key can't be saved`() {
        keyLost = true
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "komga.example.com")
            type("API key", "good-key")
            tap("Connect")
            waitFor("Couldn’t save the API key on this phone.")
        }
    }

    @Test
    fun `recovers from failures while browsing`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            komga.failure = SocketTimeoutException()
            tap("Comics")
            waitFor(hasText("Can’t reach the server.", substring = true))
            komga.failure = null
            tap("Try again")
            waitFor("Zebra") // From the second slice, so it loads by itself.
            tap("Space / Patrol?")
            waitFor("Issue 1")
            komga.failure = SocketTimeoutException()
            tap("Issue 1")
            waitFor(hasText("Can’t reach the server.", substring = true))
            komga.failure = null
            tap("Try again")
            waitFor("1 of 3")
        }
    }

    @Test
    fun `offers to allow the local network while browsing`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            komga.failure = LocalNetworkException(SocketTimeoutException())
            tap("Comics")
            waitFor("Allow access")
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(LOCAL_NETWORK_PERMISSION)
            komga.failure = null
            tap("Allow access")
            waitFor("Manga")
        }
    }

    @Test
    fun `explains why a user who may only browse sees no pages`() {
        komga.mayReadPages = false
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor("Couldn’t load page 1")
            compose.onAllNodesWithText("Your Komga user isn’t allowed to do this.")[0].assertIsDisplayed() // Page 2 has it too.
        }
    }

    @Test
    fun `tries again after the local network was declined`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            komga.failure = LocalNetworkException(SocketTimeoutException())
            tap("Comics")
            waitFor("Allow access")
            komga.failure = null // As when a VPN comes up.
            tap("Allow access")
            compose.waitForIdle()
            scenario.onActivity {
                val asked = shadowOf(it).lastRequestedPermission
                val answer = Intent()
                    .putExtra(RequestMultiplePermissions.EXTRA_PERMISSIONS, asked.requestedPermissions)
                    .putExtra(RequestMultiplePermissions.EXTRA_PERMISSION_GRANT_RESULTS, intArrayOf(PackageManager.PERMISSION_DENIED))
                it.activityResultRegistry.dispatchResult(asked.requestCode, Activity.RESULT_OK, answer)
            }
            waitFor("Manga")
        }
    }

    @Test
    fun `remembers the typed address but not the key`() {
        fun model(state: SavedStateHandle) = GlobalContext.get().run { ConnectViewModel(get(), get(), state) }
        val state = SavedStateHandle()
        model(state).apply {
            onAddressChange("komga.example.com")
            onKeyChange("good-key")
        }
        assertEquals("komga.example.com", model(state).address)
        assertEquals(setOf("address"), state.keys())
    }

    @Test
    fun `shows saved images when the server doesn't answer`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitUntil { pagesInMemory() == 2 }
        }
        images.memoryCache!!.clear() // As after an app restart.
        komga.imageFailure = SocketTimeoutException()
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Comics")
            tap("Space / Patrol?")
            tap("Issue 1")
            waitUntil { pagesInMemory() == 2 }
            compose.onNodeWithText("Couldn’t load page 1").assertDoesNotExist()
        }
    }

    @Test
    fun `asks about images again each time a book is opened`() {
        val cover = "/api/v1/series/ser/thumbnail"
        val page = "/api/v1/books/one/pages/1"
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitUntil { pagesInMemory() == 2 }
            komga.imageVersions += mapOf(cover to 1, page to 1)
            repeat(2) { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
            waitFor("Manga")
            assertEquals("Going back needs no new cover", 1, komga.images.count { it == cover })
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Comics")
            waitUntil { komga.sentImages.count { it == cover } == 2 }
            tap("Space / Patrol?")
            tap("Issue 1")
            waitUntil { komga.sentImages.count { it == page } == 2 }
        }
    }

    private fun pagesInMemory() = images.memoryCache!!.keys.count { "/books/one/pages/" in it.key }

    @Test
    fun `shows images that changed on the server, and only downloads those again`() {
        val cover = "/api/v1/series/ser/thumbnail"
        val page = "/api/v1/books/one/pages/1"
        val unchanged = "/api/v1/books/one/pages/2"
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitUntil { unchanged in komga.sentImages && page in komga.sentImages }
            waitFor(hasContentDescription("Page 1"))
        }
        images.memoryCache!!.clear() // As after an app restart.
        komga.imageVersions += mapOf(cover to 1, page to 1)
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Comics")
            tap("Space / Patrol?")
            tap("Issue 1")
            waitUntil { komga.images.count { it == unchanged } == 2 && komga.sentImages.count { it == page } == 2 }
            waitUntil { pagesInMemory() == 2 }
            assertEquals(2, komga.sentImages.count { it == cover })
            assertEquals(1, komga.sentImages.count { it == unchanged })
            assertEquals(setOf(FakeKomga.LAST_MODIFIED), komga.pagesSavedSince.toSet())
            val shown = images.memoryCache!!.keys.filter { it.key.endsWith(page) }.map { images.memoryCache!![it]!!.image.width }
            assertEquals(listOf(21), shown)
        }
    }

    @Test
    fun `status icons stay visible when the bar is hidden`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var darkIcons = false
            fun update() = scenario.onActivity {
                darkIcons = WindowCompat.getInsetsController(it.window, it.window.decorView).isAppearanceLightStatusBars
            }
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            waitUntil { update(); darkIcons }
            compose.onNodeWithContentDescription("Page 1").performClick()
            waitUntil { update(); !darkIcons }
            compose.onNodeWithContentDescription("Page 1").performClick()
            waitUntil { update(); darkIcons }
        }
    }

    @Test
    fun `opens a book from the library and pages through it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("Comics")
            waitFor("2 books")
            tap("Space / Patrol?")
            waitFor("3 pages")
            compose.onNodeWithText("Issue 2").assertIsNotEnabled()
            compose.onNodeWithText("Novel").assertIsNotEnabled()
            tap("Issue 1")
            waitFor("1 of 3")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            waitFor("2 of 3")
            waitUntil { "/api/v1/books/one/pages/3" in komga.images }
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("3 pages")
            assertTrue("/api/v1/series/ser/thumbnail" in komga.images)
        }
    }

    @Test
    fun `shows what's unavailable and how far books were read`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            compose.onNodeWithText("USB stick").assertIsDisplayed()
            compose.onNodeWithText("Unavailable").assertIsDisplayed()
            tap("Comics")
            tap("Manga")
            waitFor("Page 42 of 180")
            waitFor("Read")
        }
    }

    @Test
    fun `turns the pages of manga the other way`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("Comics")
            tap("Manga")
            tap("Volume 1")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            compose.waitForIdle()
            waitFor("1 of 3")
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeRight() }
            waitFor("2 of 3")
        }
    }

    @Test
    fun `asks again for a cover that wasn't there yet`() {
        val cover = "/api/v1/series/ser/thumbnail"
        komga.missingOnce += cover
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("Comics")
            waitUntil { komga.images.count { it == cover } == 1 }
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Comics")
            waitUntil { komga.images.count { it == cover } == 2 }
        }
    }

    @Test
    fun `tells connection problems apart`() {
        val problems = listOf(
            "Can’t reach the server." to SocketTimeoutException(),
            "Couldn’t make a secure connection." to SSLException("Unable to parse TLS packet header"),
            "Android doesn’t trust this server’s security certificate." to
                SSLHandshakeException("Untrusted").apply { initCause(CertificateException("Trust anchor not found")) },
            "This server is on your home network" to LocalNetworkException(SocketTimeoutException()),
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "komga.example.com")
            type("API key", "good-key")
            for ((message, failure) in problems) {
                komga.failure = failure
                type("API key", "good-key")
                tap("Connect")
                waitFor(hasText(message, substring = true))
            }
            compose.onNodeWithText("Allow access").assertIsDisplayed()
        }
    }

    @Test
    fun `connects once the local network is allowed`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "komga.example.com")
            type("API key", "good-key")
            komga.failure = LocalNetworkException(SocketTimeoutException())
            tap("Connect")
            waitFor("Allow access")
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(LOCAL_NETWORK_PERMISSION)
            komga.failure = null
            tap("Allow access")
            waitFor("Comics")
        }
    }

    @Test
    fun `trying a damaged page again asks the server for it`() {
        komga.damagedOnce += "/api/v1/books/one/pages/1"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("Comics")
            tap("Space / Patrol?")
            tap("Issue 1")
            waitFor("Couldn’t load page 1")
            tap("Try again")
            waitFor(hasContentDescription("Page 1"))
        }
    }

    @Test
    fun `stays signed in when reopened, until signing out`() {
        ActivityScenario.launch(MainActivity::class.java).use { signIn() }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Comics")
            compose.onNodeWithContentDescription("More options").performClick()
            tap("Sign out")
            waitFor("Connect to Komga")
            compose.onNodeWithText("Connect").assertIsDisplayed()
        }
    }

    @Test
    fun `signing out leaves no images and no screens behind`() {
        val cover = "/api/v1/series/ser/thumbnail"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("Comics")
            waitUntil { cover in komga.sentImages && images.diskCache!!.size > 0 && images.memoryCache!!.size > 0 }
            compose.onNodeWithContentDescription("Back").performClick()
            // A saved image that Komga then fails to send has to go too.
            images.memoryCache!!.clear()
            komga.missingOnce += cover
            tap("Comics")
            waitUntil { cover !in komga.missingOnce && images.memoryCache!!.size > 0 }
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Libraries")
            compose.onNodeWithContentDescription("More options").performClick()
            tap("Sign out")
            waitFor("Connect to Komga")
            waitUntil { images.diskCache!!.size == 0L && images.memoryCache!!.size == 0L }
            waitUntil { librariesClosed }
        }
    }
}
