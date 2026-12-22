package io.github.andr3w7911.hitokoma

import android.app.Application
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import io.github.andr3w7911.hitokoma.data.komga.LocalNetworkException
import io.github.andr3w7911.hitokoma.data.local.SecretCipher
import io.github.andr3w7911.hitokoma.ui.browse.LibrariesViewModel
import io.ktor.client.engine.HttpClientEngine
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.net.SocketTimeoutException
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

    @Before
    fun replaceOutsideWorld() {
        loadKoinModules(
            module {
                single<HttpClientEngine> { komga.engine }
                viewModel { LibrariesViewModel(get(), get()).apply { addCloseable { librariesClosed = true } } }
                single<SecretCipher> {
                    object : SecretCipher {
                        override fun encrypt(plain: String) = plain.reversed()
                        override fun decrypt(encrypted: String) = encrypted.reversed()
                    }
                }
            },
        )
        // In tests, Coil's cache is in the computer's temp folder, where it outlives them.
        SingletonImageLoader.get(ApplicationProvider.getApplicationContext()).diskCache?.clear()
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
    fun `turns the pages of manga the other way`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("Comics")
            tap("Manga")
            tap("Issue 1")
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
        val images = SingletonImageLoader.get(ApplicationProvider.getApplicationContext())
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            tap("Comics")
            waitUntil { images.diskCache!!.size > 0 && images.memoryCache!!.size > 0 }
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
