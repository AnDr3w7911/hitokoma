package io.github.andr3w7911.hitokoma

import android.app.Activity
import android.app.Application
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.view.MotionEvent
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.BackEventCompat
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import io.github.andr3w7911.hitokoma.data.komga.LocalNetworkException
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import io.github.andr3w7911.hitokoma.ui.Load
import io.github.andr3w7911.hitokoma.ui.connect.ConnectViewModel
import io.github.andr3w7911.hitokoma.ui.connect.LoginEmail
import io.github.andr3w7911.hitokoma.ui.read.ReaderViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.koin.core.context.GlobalContext
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException

/** Walks through the real app. */
class AppTest : WholeAppTest() {
    /** For tests that open no screen. Compose would spend seconds looking for one. */
    private fun waitWithoutScreen(condition: () -> Boolean) {
        repeat(1_000) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Nothing happened")
    }

    private fun signInWithOwnKey() {
        tap("Use an API key instead")
        type("Server address", "komga.example.com")
        type("API key", "good-key")
        tap("Connect")
        waitForLibraries()
    }

    private fun signOut() {
        waitFor("Home")
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Sign out")
        waitFor("Connect to Komga")
    }

    private val appKey = "Hitokoma on ${Build.MODEL}"

    @Test
    @Config(shadows = [FreeSpace::class])
    fun `downloads the detection models once signed in`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val downloads = shadowOf(app.getSystemService(DownloadManager::class.java))
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            waitFor("Connect to Komga")
            compose.onNodeWithText("downloads 111 MB", substring = true).performScrollTo().assertIsDisplayed()
            waitABit()
            assertEquals(0, downloads.requestCount)
            signIn()
            waitUntil { downloads.requestCount == 2 }
            screen.recreate()
            waitFor("Home")
            waitABit()
            screen.moveToState(Lifecycle.State.CREATED)
            screen.moveToState(Lifecycle.State.RESUMED)
            waitABit()
            assertEquals(2, downloads.requestCount)
        }
    }

    @Test
    fun `signs in when more lines were pasted along with the address and key`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Use an API key instead")
            type("Server address", "https://komga.example.com\nThis is the one behind nginx.\n")
            compose.onNodeWithText("https://komga.example.com").assertIsDisplayed()
            type("API key", "good-key\nMade for the phone.")
            tap("Connect")
            waitForLibraries()
        }
    }

    @Test
    fun `signs in with an email and password pasted with more lines`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "komga.example.com")
            type("Email", " \u200B${FakeKomga.EMAIL}\u200E \nMy account") // Copied text can bring invisible characters.
            type("Password", "\n${FakeKomga.PASSWORD}\n")
            tap("Connect")
            waitForLibraries()
        }
    }

    @Test
    fun `makes a key for the app, and removes it when signing out`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            assertEquals(setOf(FakeKomga.OWN_KEY, appKey), komga.keyNames)
            signOut()
            waitUntil { komga.keyNames == setOf(FakeKomga.OWN_KEY) }
        }
    }

    @Test
    fun `leaves another phone's key alone`() {
        komga.addKey(appKey.uppercase()) // Komga doesn't tell these names apart.
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            assertEquals(setOf(FakeKomga.OWN_KEY, appKey.uppercase(), "$appKey (2)"), komga.keyNames)
            signOut()
            waitUntil { komga.keyNames == setOf(FakeKomga.OWN_KEY, appKey.uppercase()) }
        }
    }

    @Test
    fun `leaves a key the user made in Komga`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signInWithOwnKey()
            assertTrue(runBlocking { GlobalContext.get().get<SignOut>().invoke() })
            assertEquals(setOf(FakeKomga.OWN_KEY), komga.keyNames)
        }
    }

    @Test
    fun `explains what's wrong with an email and password`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "http://komga.example.com")
            tap("Connect")
            waitFor("Use an https:// address, so your sign-in isn’t sent in the open.")
            type("Server address", "komga.example.com")
            tap("Connect")
            waitFor("Enter your Komga email and password.")
            type("Email", FakeKomga.EMAIL)
            tap("Connect")
            waitFor("Enter your Komga email and password.")
            type("Password", FakeKomga.PASSWORD.trim())
            tap("Connect")
            waitFor("Komga didn’t accept the email or password.")
            komga.mayMakeKeys = false
            type("Password", FakeKomga.PASSWORD)
            tap("Connect")
            waitFor("This server doesn’t let your Komga user make API keys.")
            komga.isKomga = false
            tap("Connect")
            waitFor("Something answered at this address, but it isn’t Komga.")
        }
    }

    @Test
    fun `explains that Komga is too old for the key it made`() {
        komga.acceptsKeys = false
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "komga.example.com")
            type("Email", FakeKomga.EMAIL)
            type("Password", FakeKomga.PASSWORD)
            tap("Connect")
            waitFor("This server doesn’t accept API keys from apps. Hitokoma needs Komga 1.20 or newer.")
            assertEquals(1, komga.keysMade)
            assertEquals(setOf(FakeKomga.OWN_KEY), komga.keyNames)
        }
    }

    @Test
    fun `lets a password manager fill in the email and password`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            for ((label, type) in listOf("Email" to LoginEmail, "Password" to ContentType.Password)) {
                compose.onNodeWithText(label).assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentType, type))
            }
        }
    }

    @Test
    fun `hides the password and the API key while they're typed`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Password", "secret")
            compose.onNodeWithText("Password").assert(hasText("••••••"))
            tap("Use an API key instead")
            type("API key", "secret")
            compose.onNodeWithText("API key").assert(hasText("••••••"))
        }
    }

    @Test
    fun `shows the password and the API key when asked, and hides them again`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            showAndHide("Password", show = "Show password", hide = "Hide password")
            compose.onNodeWithContentDescription("Show password").performClick()
            tap("Use an API key instead")
            showAndHide("API key", show = "Show API key", hide = "Hide API key")
            tap("Use email and password instead")
            type("Password", "secret")
            compose.onNodeWithText("Password").assert(hasText("••••••"))
        }
    }

    private fun showAndHide(label: String, show: String, hide: String) {
        type(label, "secret")
        compose.onNodeWithContentDescription(show).performClick()
        compose.onNodeWithText(label).assert(hasText("secret"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentType, ContentType.Password))
        compose.onNodeWithContentDescription(hide).performClick()
        compose.onNodeWithText(label).assert(hasText("••••••"))
    }

    @Test
    fun `hides the password and the API key after leaving the app, and when Android restores it`() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            waitFor("Connect to Komga")
            hidesAfterReturning(screen, "Password", show = "Show password")
            tap("Use an API key instead")
            hidesAfterReturning(screen, "API key", show = "Show API key")
        }
    }

    private fun ActivityScenario<MainActivity>.isSecure(): Boolean {
        var isSecure = false
        onActivity { isSecure = it.window.attributes.flags and FLAG_SECURE != 0 }
        return isSecure
    }

    @Test
    fun `keeps a shown password out of Recents until it's hidden`() {
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            waitFor("Connect to Komga")
            assertFalse(screen.isSecure())
            compose.onNodeWithContentDescription("Show password").performClick()
            compose.waitForIdle()
            assertTrue(screen.isSecure())
            screen.moveToState(Lifecycle.State.CREATED)
            compose.waitForIdle()
            assertTrue(screen.isSecure())
            screen.moveToState(Lifecycle.State.RESUMED)
            waitFor(hasContentDescription("Show password"))
            assertFalse(screen.isSecure())
        }
    }

    @Test
    fun `can still hide the password while signing in`() {
        komga.readyToMakeKeys = CompletableDeferred()
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            waitFor("Connect to Komga")
            compose.onNodeWithContentDescription("Show password").performClick()
            type("Server address", "komga.example.com")
            type("Email", FakeKomga.EMAIL)
            type("Password", FakeKomga.PASSWORD)
            tap("Connect")
            waitUntil { komga.askedForKey.isCompleted }
            compose.onNodeWithContentDescription("Hide password").assertIsEnabled().performClick()
            waitFor(hasContentDescription("Show password"))
            assertFalse(screen.isSecure())
            compose.onNodeWithContentDescription("Show password").performClick()
            komga.readyToMakeKeys.complete(Unit)
            waitForLibraries()
            assertFalse(screen.isSecure())
        }
    }

    private fun hidesAfterReturning(screen: ActivityScenario<MainActivity>, label: String, show: String) {
        type(label, "secret")
        val returns = listOf(
            {
                screen.moveToState(Lifecycle.State.CREATED)
                screen.moveToState(Lifecycle.State.RESUMED)
            },
            { screen.recreate() },
        )
        for (comeBack in returns) {
            compose.onNodeWithContentDescription(show).performClick()
            compose.onNodeWithText(label).assert(hasText("secret"))
            comeBack()
            waitFor(label)
            compose.onNodeWithText(label).assert(hasText("••••••"))
        }
    }

    @Test
    fun `a sign-in that the app was closed on doesn't replace a newer one`() {
        val answer = CompletableDeferred<Unit>()
        komga.readyToMakeKeys = answer
        val store = GlobalContext.get().get<ServerStore>()
        fun connect(address: String) = connectModel(SavedStateHandle()).apply {
            onAddressChange(address)
            onEmailChange(FakeKomga.EMAIL)
            onPasswordChange(FakeKomga.PASSWORD)
            connect()
        }
        val screens = ViewModelStore()
        screens.put("connect", connect("old.example.com"))
        waitWithoutScreen { komga.askedForKey.isCompleted }
        screens.clear()

        komga.readyToMakeKeys = CompletableDeferred(Unit)
        connect("new.example.com")
        waitWithoutScreen { store.current != null }
        val signedIn = store.current
        assertEquals("https://new.example.com", signedIn?.url)

        answer.complete(Unit)
        waitWithoutScreen { komga.keysMade == 2 && komga.keyNames.size == 2 }
        assertEquals(signedIn, store.current)
        assertEquals(setOf(FakeKomga.OWN_KEY, appKey), komga.keyNames)
    }

    @Test
    fun `explains what's wrong when signing in with a key fails`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Use an API key instead")
            type("Server address", "http://komga.example.com")
            type("API key", "bad-key")
            tap("Connect")
            waitFor("Use an https:// address, so your sign-in isn’t sent in the open.")
            type("Server address", "komga.example.com")
            tap("Connect")
            waitFor("Komga didn’t accept the API key.")
            komga.isKomga = false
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
    fun `explains what's wrong with an address copied from the browser`() {
        val problem = "Something answered at this address, but it doesn’t look like Komga. If you copied it from your browser, " +
            "leave out the page at the end, such as /dashboard."
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "https://komga.example.com/libraries/lib/series?page=1")
            type("Email", FakeKomga.EMAIL)
            type("Password", FakeKomga.PASSWORD)
            tap("Connect")
            waitFor(problem)
            tap("Use an API key instead")
            compose.onNodeWithText(problem).assertDoesNotExist()
            type("API key", "good-key")
            tap("Connect")
            waitFor(problem)
            komga.isKomga = false
            type("Server address", "https://example.com/komga")
            tap("Connect")
            waitFor(problem)
            komga.isKomga = true
            type("Server address", "https://komga.example.com")
            tap("Connect")
            waitForLibraries()
        }
    }

    @Test
    fun `screen readers say why signing in failed`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            val error = compose.onNodeWithText("Enter your server’s address.")
            tap("Connect")
            error.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            // The same error is only read out again if it's a new one on the screen.
            val before = error.fetchSemanticsNode().id
            tap("Connect")
            assertNotEquals(before, error.fetchSemanticsNode().id)
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h200dp")
    fun `shows why signing in failed when there's little room`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Password", FakeKomga.PASSWORD)
            compose.onNodeWithText("Password").performImeAction()
            waitFor("Enter your server’s address.")
            compose.onNodeWithText("Enter your server’s address.").assertIsDisplayed()
        }
    }

    @Test
    fun `says so when the key can't be saved`() {
        keyLost = true
        ActivityScenario.launch(MainActivity::class.java).use {
            tap("Use an API key instead")
            type("Server address", "komga.example.com")
            type("API key", "good-key")
            tap("Connect")
            waitFor("Couldn’t save the API key on this phone.")
            assertEquals(setOf(FakeKomga.OWN_KEY), komga.keyNames)
        }
    }

    @Test
    fun `removes the key it made when that can't be saved`() {
        keyLost = true
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "komga.example.com")
            type("Email", FakeKomga.EMAIL)
            type("Password", FakeKomga.PASSWORD)
            tap("Connect")
            waitFor("Couldn’t save the API key on this phone.")
            assertTrue(komga.askedForKey.isCompleted)
            assertEquals(setOf(FakeKomga.OWN_KEY), komga.keyNames)
        }
    }

    @Test
    fun `says so when the key it made can't be saved or removed`() {
        keyLost = true
        komga.mayRemoveKeys = false
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            type("Server address", "komga.example.com")
            type("Email", FakeKomga.EMAIL)
            type("Password", FakeKomga.PASSWORD)
            tap("Connect")
            waitFor("Couldn’t save the API key on this phone.")
        }
    }

    @Test
    fun `recovers from failures while browsing`() {
        komga.broken += "/api/v1/libraries"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTab("Series")
            waitFor(hasText("Komga had a problem", substring = true))
            compose.onNodeWithText("Libraries").assertDoesNotExist() // That's the title of their list, which isn't there.
            komga.broken.clear()
            tap("Try again")
            waitFor("Comics")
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
            waitForLibraries()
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
            waitForLibraries()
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

    private fun connectModel(state: SavedStateHandle) = GlobalContext.get().run { ConnectViewModel(get(), get(), state) }

    @Test
    fun `remembers the typed address, email and way to sign in, but not the key or password`() {
        val state = SavedStateHandle()
        connectModel(state).apply {
            onAddressChange("komga.example.com")
            onEmailChange(FakeKomga.EMAIL)
            onPasswordChange(FakeKomga.PASSWORD)
            switchMethod()
            onKeyChange("good-key")
        }
        val restored = connectModel(state)
        assertEquals("komga.example.com", restored.address)
        assertEquals(FakeKomga.EMAIL, restored.email)
        assertTrue(restored.usesOwnKey)
        assertEquals(setOf("address", "email", "uses_own_key"), state.keys())
    }

    @Test
    fun `forgets the password and key once they aren't needed`() {
        val model = connectModel(SavedStateHandle())
        model.onPasswordChange(FakeKomga.PASSWORD)
        model.switchMethod()
        assertEquals("", model.password)
        model.onKeyChange("good-key")
        model.switchMethod()
        assertEquals("", model.apiKey)

        model.onAddressChange("komga.example.com")
        model.onEmailChange(FakeKomga.EMAIL)
        model.onPasswordChange(FakeKomga.PASSWORD)
        model.connect()
        model.switchMethod() // Too late.
        assertFalse(model.usesOwnKey)
        waitWithoutScreen { !model.connecting }
        assertEquals(null, model.error)
        assertEquals("", model.password)
    }

    @Test
    fun `signs out without a connection`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            komga.failure = SocketTimeoutException()
            signOut()
            waitUntil { images.diskCache!!.size == 0L }
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("Connect to Komga")
            assertEquals(null, GlobalContext.get().get<ServerStore>().current)
        }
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
            openTab("Series")
            tap("Space / Patrol?")
            tap("Issue 1")
            waitUntil { pagesInMemory() == 2 }
            compose.onNodeWithText("Couldn’t load page 1").assertDoesNotExist()
        }
    }

    /** The cover of a book Komga couldn't read. Home leaves those out, so only the list of books asks for it. */
    private val coverInList = "/api/v1/books/two/thumbnail"

    @Test
    fun `asks about images again each time a book is opened`() {
        val page = "/api/v1/books/one/pages/1"
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitUntil { pagesInMemory() == 2 }
            komga.imageVersions += mapOf(coverInList to 1, page to 1)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Issue 2")
            compose.waitForIdle()
            assertEquals("Going back needs no new cover", 1, komga.images.count { it == coverInList })
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Space / Patrol?")
            waitUntil { komga.sentImages.count { it == coverInList } == 2 }
            tap("Issue 1")
            waitUntil { komga.sentImages.count { it == page } == 2 }
        }
    }

    private fun pagesInMemory() = images.memoryCache!!.keys.count { "/books/one/pages/" in it.key }

    @Test
    fun `shows images that changed on the server, and only downloads those again`() {
        val page = "/api/v1/books/one/pages/1"
        val unchanged = "/api/v1/books/one/pages/2"
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitUntil { unchanged in komga.sentImages && page in komga.sentImages }
            waitFor(hasContentDescription("Page 1"))
        }
        images.memoryCache!!.clear() // As after an app restart.
        komga.imageVersions += mapOf(coverInList to 1, page to 1)
        ActivityScenario.launch(MainActivity::class.java).use {
            openTab("Series")
            tap("Space / Patrol?")
            tap("Issue 1")
            waitUntil { komga.images.count { it == unchanged } == 2 && komga.sentImages.count { it == page } == 2 }
            waitUntil { pagesInMemory() == 2 }
            assertEquals(2, komga.sentImages.count { it == coverInList })
            assertEquals(1, komga.sentImages.count { it == unchanged })
            assertEquals("Komga fails if it only gets the date", emptyList<String>(), komga.pagesSavedSince)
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
            openComics()
            waitFor("1 book")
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
            waitFor("Page 2 of 3")
            assertTrue("/api/v1/series/ser/thumbnail" in komga.images)
        }
    }

    @Test
    fun `shows what's unavailable and how far books were read`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openTab("Series")
            waitFor("USB stick")
            compose.onNodeWithText("Unavailable").assertIsDisplayed()
            tap("Comics")
            tap("Manga")
            waitFor("Page 42 of 180")
            waitFor(hasStateDescription("Read"))
        }
    }

    @Test
    fun `a screen can be used soon after it opens, but not by the second tap of a double tap`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            waitFor("Manga")
            compose.waitForIdle()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithText("Manga").performClick()
            compose.mainClock.advanceTimeBy(250)
            compose.onNodeWithContentDescription("Back").performClick()
            compose.mainClock.advanceTimeBy(150)
            compose.onNodeWithText("Comics").assertDoesNotExist()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.mainClock.autoAdvance = true
            waitFor("Comics")
        }
    }

    @Test
    fun `turns the pages of manga the other way`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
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

    private fun swipeToNextPage(from: Int) {
        waitFor(hasContentDescription("Page $from"))
        compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeLeft() }
        waitFor(hasText("${from + 1} of ", substring = true))
    }

    private fun swipeToPreviousPage(from: Int) {
        waitFor(hasContentDescription("Page $from"))
        compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeRight() }
        waitFor(hasText("${from - 1} of ", substring = true))
    }

    @Test
    fun `opens a book at the page where the user left it a moment ago`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Issue 1")
            waitFor("2 of 3")
            assertEquals(listOf("one" to 2), sentProgress("one"))
        }
    }

    @Test
    fun `marks a book as read on its last page, although the user leaves the app right away`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            swipeToNextPage(from = 1)
            swipeToNextPage(from = 2)
            scenario.moveToState(Lifecycle.State.CREATED)
            waitWithoutScreen { komga.progress["one"] == FakeKomga.Progress(3, completed = true) }
        }
    }

    @Test
    fun `tries again to save the last page when the user goes back`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            assertEquals(listOf("one" to 2), sentProgress("one"))
            komga.savesProgress = false
            swipeToNextPage(from = 2)
            assertEquals(listOf("one" to 2), sentProgress("one"))
            komga.savesProgress = true
            swipeToPreviousPage(from = 3)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor(hasStateDescription("Read"))
            assertEquals(listOf("one" to 2, "one" to 3), sentProgress("one"))
        }
    }

    @Test
    fun `turning the phone isn't leaving the book, so a page that couldn't be saved is still tried again after that`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            komga.savesProgress = false
            swipeToNextPage(from = 1)
            sentProgress("one")
            scenario.recreate()
            waitFor("2 of 3")
            sentProgress("one")
            komga.savesProgress = true
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Page 2 of 3")
            assertEquals(listOf("one" to 2), sentProgress("one"))
        }
    }

    @Test
    fun `tries only once, because another device may have got further later`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            komga.savesProgress = false
            swipeToNextPage(from = 1)
            sentProgress("one")
            scenario.moveToState(Lifecycle.State.CREATED)
            runBlocking { GlobalContext.get().get<ProgressSaver>().awaitSent() }
            komga.savesProgress = true
            komga.progress["one"] = FakeKomga.Progress(3, completed = true)
            scenario.moveToState(Lifecycle.State.RESUMED)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor(hasStateDescription("Read"))
            assertEquals(emptyList<Any>(), sentProgress("one"))
        }
    }

    /** Leaves the app and comes back to it, with [meanwhile] in between. */
    private fun ActivityScenario<MainActivity>.leaveAndReturn(meanwhile: () -> Unit) {
        moveToState(Lifecycle.State.CREATED)
        runBlocking { GlobalContext.get().get<ProgressSaver>().awaitSent() }
        meanwhile()
        moveToState(Lifecycle.State.RESUMED)
    }

    private fun turnPageOfManga(from: Int) {
        waitFor(hasContentDescription("Page $from"))
        compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeRight() }
        waitFor(hasText("${from + 1} of ", substring = true))
    }

    @Test
    fun `offers the page another device got to while the book was left open`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            turnPageOfManga(from = 42)
            scenario.leaveAndReturn { komga.progress["volume2"] = FakeKomga.Progress(100) }
            tap("Go")
            waitFor("100 of 180")
            assertEquals("Going there isn't reading", listOf("volume2" to 43), sentProgress("volume2"))
            turnPageOfManga(from = 100)
            assertEquals(listOf("volume2" to 43, "volume2" to 101), sentProgress("volume2"))
        }
    }

    @Test
    fun `keeps the newer page of another device until the user stays and turns a page`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            scenario.leaveAndReturn { komga.progress["volume2"] = FakeKomga.Progress(100) }
            waitFor("Go to page 100?")
            scenario.leaveAndReturn {}
            tap("Stay here")
            waitUntil { compose.onAllNodes(hasText("Stay here")).fetchSemanticsNodes().isEmpty() }
            scenario.leaveAndReturn {}
            waitUntil { komga.toldAbout.count { it == "volume2" } == 4 }
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
            compose.onNodeWithText("Stay here").assertDoesNotExist()
            turnPageOfManga(from = 42)
            assertEquals(listOf("volume2" to 43), sentProgress("volume2"))
        }
    }

    @Test
    fun `also offers the newer page after Android closed the app in the background`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.savedState()
        }
        komga.progress["volume2"] = FakeKomga.Progress(180, completed = true)
        restoreApp(state) {
            waitFor("Go to page 180?")
            compose.onNodeWithText("42 of 180").assertExists()
            tap("Go")
            waitFor("180 of 180")
            sentProgress("volume2")
            assertEquals(FakeKomga.Progress(180, completed = true), komga.progress["volume2"])
        }
    }

    @Test
    fun `saves no page of a book that was left open until Komga says how far it has`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            val answer = CompletableDeferred<Unit>()
            scenario.leaveAndReturn {
                komga.progress["volume2"] = FakeKomga.Progress(100)
                komga.readyToTell = answer
            }
            turnPageOfManga(from = 42)
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
            answer.complete(Unit)
            waitFor("Go to page 100?")
            assertEquals("The user hasn't answered", emptyList<Any>(), sentProgress("volume2"))
            tap("Stay here")
            compose.waitForIdle()
            assertEquals(listOf("volume2" to 43), sentProgress("volume2"))
        }
    }

    @Test
    fun `only the buttons answer the offer of a newer page, and going back leaves the book`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            val answer = CompletableDeferred<Unit>()
            scenario.leaveAndReturn {
                komga.progress["volume2"] = FakeKomga.Progress(100)
                komga.readyToTell = answer
            }
            turnPageOfManga(from = 42)
            answer.complete(Unit)
            waitFor("Go to page 100?")
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                ShadowDialog.getLatestDialog().dispatchTouchEvent(MotionEvent.obtain(0, 0, action, -100f, -100f, 0))
            }
            compose.waitForIdle()
            compose.onNodeWithText("Go to page 100?").assertExists("A tap beside it isn't an answer")
            Espresso.pressBack()
            waitFor("Page 100 of 180")
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `offers the newest page when the user left without answering`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            scenario.leaveAndReturn { komga.progress["volume2"] = FakeKomga.Progress(100) }
            waitFor("Go to page 100?")
            val answer = CompletableDeferred<Unit>()
            scenario.leaveAndReturn {
                komga.progress["volume2"] = FakeKomga.Progress(120)
                komga.readyToTell = answer
            }
            waitFor("42 of 180")
            compose.onNodeWithText("Go").assertDoesNotExist()
            answer.complete(Unit)
            waitFor("Go to page 120?")
        }
    }

    @Test
    fun `also offers the newer page when the user left while the book was loading`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val answer = CompletableDeferred<Unit>()
            komga.readyToTell = answer
            openManga("Volume 2")
            waitUntil { "volume2" in komga.toldAbout }
            scenario.moveToState(Lifecycle.State.CREATED)
            answer.complete(Unit)
            repeat(20) {
                Thread.sleep(10)
                shadowOf(Looper.getMainLooper()).idle()
            }
            komga.progress["volume2"] = FakeKomga.Progress(100)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("Go to page 100?")
        }
    }

    @Test
    fun `asks again with the next page if Komga couldn't say how far it has`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            scenario.leaveAndReturn { komga.knowsProgress = false }
            turnPageOfManga(from = 42)
            waitUntil { komga.toldAbout.count { it == "volume2" } == 3 }
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
            komga.knowsProgress = true
            turnPageOfManga(from = 43)
            waitUntil { komga.toldAbout.count { it == "volume2" } == 4 }
            waitUntil { sentProgress("volume2") == listOf("volume2" to 44) }
        }
    }

    @Test
    fun `asks again when the user comes back, because an answer from before that may be old`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            val answer = CompletableDeferred<Unit>()
            scenario.leaveAndReturn { komga.readyToTell = answer }
            waitUntil { komga.toldAbout.count { it == "volume2" } == 2 }
            scenario.leaveAndReturn {
                answer.complete(Unit)
                repeat(20) {
                    Thread.sleep(10)
                    shadowOf(Looper.getMainLooper()).idle()
                }
                komga.progress["volume2"] = FakeKomga.Progress(100)
            }
            waitFor("Go to page 100?")
        }
    }

    @Test
    fun `saves the page the user leaves at, although Komga didn't say in time how far it has`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            swipeToNextPage(from = 1)
            assertEquals(listOf("one" to 2), sentProgress("one"))
            val answer = CompletableDeferred<Unit>()
            scenario.leaveAndReturn { komga.readyToTell = answer }
            swipeToNextPage(from = 2)
            scenario.moveToState(Lifecycle.State.CREATED)
            answer.complete(Unit)
            waitWithoutScreen { komga.progress["one"] == FakeKomga.Progress(3, completed = true) }
        }
    }

    @Test
    fun `doesn't save that page in time if another device got further`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            val answer = CompletableDeferred<Unit>()
            scenario.leaveAndReturn {
                komga.progress["volume2"] = FakeKomga.Progress(100)
                komga.readyToTell = answer
            }
            turnPageOfManga(from = 42)
            compose.onNodeWithContentDescription("Back").performClick()
            answer.complete(Unit)
            waitFor("Page 100 of 180")
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `saves a page in time that's before the one it saved last, because no other device got further`() {
        komga.progress["one"] = FakeKomga.Progress(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            komga.savesProgress = false
            swipeToNextPage(from = 1)
            sentProgress("one")
            komga.savesProgress = true
            scenario.leaveAndReturn { komga.knowsProgress = false }
            assertEquals(listOf("one" to 2), sentProgress("one"))
            swipeToPreviousPage(from = 2)
            waitUntil { komga.toldAbout.count { it == "one" } == 4 }
            komga.knowsProgress = true
            scenario.leaveAndReturn {}
            assertEquals(listOf("one" to 2, "one" to 1), sentProgress("one"))
        }
    }

    @Test
    fun `doesn't offer the user's own last page after Android closed the app`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            swipeToNextPage(from = 1)
            sentProgress("one")
            komga.readyToSave = CompletableDeferred()
            swipeToNextPage(from = 2)
            swipeToPreviousPage(from = 3)
            scenario.moveToState(Lifecycle.State.CREATED)
            scenario.savedState().also {
                komga.readyToSave.complete(Unit)
                waitWithoutScreen { komga.progress["one"] == FakeKomga.Progress(3, completed = true) }
            }
        }
        val before = komga.toldAbout.size
        restoreApp(state) {
            waitFor("2 of 3")
            // Once to open the book, and once to ask whether another device got further.
            waitUntil { komga.toldAbout.size == before + 2 }
            waitABit()
            compose.onNodeWithText("Stay here").assertDoesNotExist()
        }
    }

    /** The reader's view model without its screen. */
    private fun readerModel(bookId: String, savedState: SavedStateHandle = SavedStateHandle()): ReaderViewModel {
        val model = GlobalContext.get().run { ReaderViewModel(bookId, incognito = false, get(), get(), get(), savedState) }
        waitUntil { model.state.value is Load.Ready }
        return model
    }

    /** What's left of this if Android closes the app now. */
    private fun SavedStateHandle.restored() = SavedStateHandle.createHandle(savedStateProvider().saveState(), null)

    /**
     * For a book that was left open at [page] while another device got to 100. After coming back, the user turns to the
     * pages at [indexes] before Komga answers.
     */
    private fun modelLeftAt(page: Int, vararg indexes: Int): ReaderViewModel {
        val model = readerModel("volume2")
        model.onPageShown(41)
        model.onPageShown(page - 1)
        waitUntil { model.saved?.page == page }
        model.onLeave(page - 1)
        komga.progress["volume2"] = FakeKomga.Progress(100)
        komga.sentProgress.clear()
        komga.readyToTell = CompletableDeferred()
        model.onReturn()
        for (index in indexes) model.onPageShown(index)
        komga.readyToTell.complete(Unit)
        return model
    }

    @Test
    fun `saves the pages after the newer one, but not one from before, although the book was finished here`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = modelLeftAt(180, 10) // Looking back.
            waitUntil { model.newer == 99 }
            komga.readyToTell = CompletableDeferred() // The user goes there before Komga answers again.
            model.onPageShown(179)
            model.onWentToNewer(99)
            model.onPageShown(99)
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
            model.onPageShown(100)
            assertEquals(listOf("volume2" to 101), sentProgress("volume2"))
        }
    }

    @Test
    fun `saves the pages after the one the user stays at, although the book was finished here`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = modelLeftAt(180, 10) // Looking back.
            waitUntil { model.newer == 99 }
            model.onStay()
            model.onPageShown(11)
            assertEquals(listOf("volume2" to 12), sentProgress("volume2"))
        }
    }

    @Test
    fun `knows the page it sent when the user left, also if it only arrived after Android closed the app`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val state = SavedStateHandle()
            komga.readyToSave = CompletableDeferred()
            readerModel("volume2", state).run {
                onPageShown(41)
                onPageShown(42)
                onLeave(42)
            }
            val restored = state.restored()
            komga.readyToSave.complete(Unit)
            waitUntil { komga.progress["volume2"] == FakeKomga.Progress(43) }
            val model = readerModel("volume2", restored)
            komga.readyToTell = CompletableDeferred()
            model.onReturn()
            model.onPageShown(42)
            model.onPageShown(41) // Back again before Komga answers.
            komga.readyToTell.complete(Unit)
            waitUntil { komga.progress["volume2"] == FakeKomga.Progress(42) }
            assertNull(model.newer)
        }
    }

    @Test
    fun `offers the last page when another device finished a book that was started over here`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val state = SavedStateHandle()
            komga.readyToSave = CompletableDeferred()
            readerModel("volume3", state).run {
                onPageShown(0)
                onPageShown(3)
                onLeave(3)
            }
            val restored = state.restored()
            komga.readyToSave.complete(Unit)
            waitUntil { komga.progress["volume3"] == FakeKomga.Progress(4) }
            komga.progress["volume3"] = FakeKomga.Progress(190, completed = true)
            val model = readerModel("volume3", restored)
            model.onPageShown(3)
            model.onReturn()
            waitUntil { model.newer == 189 }
            model.onWentToNewer(189)
            model.onPageShown(189)
            model.onPageShown(188)
            assertEquals("Looking back leaves it read", listOf("volume3" to 4), sentProgress("volume3"))
        }
    }

    @Test
    fun `offers no page of its own after the user looked back while Komga couldn't be reached`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            model.onPageShown(41)
            model.onPageShown(42)
            model.onLeave(42)
            waitUntil { model.saved?.page == 43 }
            komga.knowsProgress = false
            model.onReturn()
            model.onPageShown(41)
            waitABit()
            model.onLeave(41)
            sentProgress("volume2")
            assertEquals(FakeKomga.Progress(43), komga.progress["volume2"])
            komga.knowsProgress = true
            model.onReturn()
            waitUntil { komga.progress["volume2"] == FakeKomga.Progress(42) }
            assertNull(model.newer)
        }
    }

    @Test
    fun `offers no page of its own that arrived after the user looked back and Android closed the app`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val state = SavedStateHandle()
            komga.readyToSave = CompletableDeferred()
            readerModel("volume2", state).run {
                onPageShown(41)
                onPageShown(42)
                waitUntil { "volume2" in komga.toldToSave }
                onPageShown(41)
                onLeave(41)
            }
            val restored = state.restored()
            komga.readyToSave.complete(Unit)
            waitUntil { komga.progress["volume2"] == FakeKomga.Progress(43) }
            komga.savesProgress = false
            sentProgress("volume2")
            val model = readerModel("volume2", restored)
            model.onPageShown(41)
            val asked = komga.toldAbout.size
            model.onReturn()
            waitUntil { komga.toldAbout.size > asked }
            waitABit()
            assertNull(model.newer)
        }
    }

    @Test
    fun `saves the last page the user got to while Komga was asked, instead of offering one before it`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = modelLeftAt(43, 179, 50) // Looking back.
            waitUntil { komga.progress["volume2"] == FakeKomga.Progress(180, completed = true) }
            assertNull(model.newer)
        }
    }

    @Test
    fun `saves the page the user stays at, also if they left without answering first`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = modelLeftAt(43, 43)
            waitUntil { model.newer == 99 }
            model.onLeave(43)
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
            model.onReturn()
            waitUntil { model.newer == 99 }
            model.onStay()
            assertEquals(listOf("volume2" to 44), sentProgress("volume2"))
        }
    }

    @Test
    fun `doesn't save the page the user leaves at if another device gets further before it's sent`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            model.onPageShown(41)
            model.onPageShown(42)
            model.onLeave(42)
            komga.progress["volume2"] = FakeKomga.Progress(100)
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
            model.onReturn()
            waitUntil { model.newer == 99 }
        }
    }

    @Test
    fun `offers the page of another device again until the user answers, also in a book that wasn't started`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume")
            model.onPageShown(0)
            model.onLeave(0)
            komga.progress["volume"] = FakeKomga.Progress(2)
            repeat(2) {
                model.onReturn()
                waitUntil { model.newer == 1 }
                model.onLeave(0)
            }
        }
    }

    @Test
    fun `offers a page that was read here before the user looked back, when another device gets there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            model.onPageShown(41)
            for (index in listOf(79, 49)) {
                model.onPageShown(index)
                waitUntil { model.saved?.page == index + 1 }
            }
            model.onLeave(49)
            komga.progress["volume2"] = FakeKomga.Progress(80)
            model.onReturn()
            waitUntil { model.newer == 79 }
        }
    }

    @Test
    fun `offers a page that was still being sent when the user looked back and left, once another device gets there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            komga.readyToSave = CompletableDeferred()
            model.onPageShown(41)
            model.onPageShown(79)
            waitUntil { "volume2" in komga.toldToSave }
            model.onPageShown(49)
            model.onLeave(49)
            komga.readyToSave.complete(Unit)
            waitUntil { model.saved?.page == 50 }
            komga.progress["volume2"] = FakeKomga.Progress(80)
            model.onReturn()
            waitUntil { model.newer == 79 }
        }
    }

    @Test
    fun `offers a page the user only flicked past here, when another device gets there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val state = SavedStateHandle()
            readerModel("volume2", state).run {
                onPageShown(41)
                for (index in listOf(43, 46, 42)) onPageShown(index)
                onLeave(42)
            }
            val restored = state.restored()
            assertEquals("Only the last page was sent", listOf("volume2" to 43), sentProgress("volume2"))
            komga.progress["volume2"] = FakeKomga.Progress(47)
            val model = readerModel("volume2", restored)
            model.onPageShown(42)
            model.onReturn()
            waitUntil { model.newer == 46 }
        }
    }

    @Test
    fun `offers a page that couldn't be saved here before the user looked back, when another device gets there`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            komga.savesProgress = false
            model.onPageShown(41)
            for (index in listOf(57, 59, 49)) {
                model.onPageShown(index)
                sentProgress("volume2")
            }
            model.onLeave(49)
            sentProgress("volume2")
            komga.savesProgress = true
            komga.progress["volume2"] = FakeKomga.Progress(58)
            model.onReturn()
            waitUntil { model.newer == 57 }
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `saves the page the user turned to again after leaving, although Komga only gets to the ones from before then`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            komga.readyToSave = CompletableDeferred()
            model.onPageShown(41)
            model.onPageShown(42)
            waitUntil { "volume2" in komga.toldToSave }
            model.onPageShown(41)
            model.onLeave(41)
            model.onReturn()
            model.onPageShown(42)
            komga.readyToSave.complete(Unit)
            waitUntil { komga.sentProgress == listOf("volume2" to 43, "volume2" to 42, "volume2" to 43) }
        }
    }

    @Test
    fun `offers nothing when both devices finished the book`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            model.onPageShown(41)
            model.onPageShown(179)
            model.onPageShown(10) // Looking back.
            waitUntil { model.saved?.completed == true }
            model.onLeave(10)
            // Coming back twice, because only Komga's answer tells when it was saved.
            repeat(2) {
                komga.progress["volume2"] = FakeKomga.Progress(180, completed = true)
                val asked = komga.toldAbout.size
                model.onReturn()
                waitUntil { komga.toldAbout.size > asked }
                waitABit()
                assertNull(model.newer)
                model.onLeave(10)
            }
        }
    }

    @Test
    fun `offers the last page when another device read a finished book again while the user didn't answer`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume3")
            model.onPageShown(0)
            model.onLeave(0)
            komga.progress["volume3"] = FakeKomga.Progress(10)
            model.onReturn()
            waitUntil { model.newer == 9 }
            model.onLeave(0)
            komga.progress["volume3"] = FakeKomga.Progress(190, completed = true)
            model.onReturn()
            waitUntil { model.newer == 189 }
        }
    }

    @Test
    fun `also offers the newer page when the user left before the loaded book was on screen`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = readerModel("volume2")
            model.onStop()
            komga.progress["volume2"] = FakeKomga.Progress(100)
            model.onReturn()
            model.onPageShown(41)
            waitUntil { model.newer == 99 }
        }
    }

    @Test
    fun `asks nothing when Android restores a book that wasn't left open`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val state = SavedStateHandle()
            readerModel("volume2", state).onReturn()
            val model = readerModel("volume2", state.restored())
            val before = komga.toldAbout.size
            model.onReturn()
            waitABit()
            assertEquals(before, komga.toldAbout.size)
        }
    }

    @Test
    fun `offers a newer page only once when the user stays`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = modelLeftAt(43)
            waitUntil { model.newer == 99 }
            val answer = CompletableDeferred<Unit>()
            komga.readyToTell = answer
            val before = komga.toldAbout.size
            model.onPageShown(43) // A page that was still moving when it was offered.
            waitUntil { komga.toldAbout.size == before + 1 }
            model.onStay()
            waitUntil { model.saved?.page == 44 }
            answer.complete(Unit)
            waitABit()
            assertNull(model.newer)
            assertEquals("That answer is older", 44, model.saved?.page)
            assertEquals(listOf("volume2" to 44), sentProgress("volume2"))
        }
    }

    @Test
    fun `offers no other page when the user looked back, started over or reads incognito`() {
        fun comeBack(scenario: ActivityScenario<MainActivity>, book: String, position: String, questions: Int) {
            waitFor(position)
            compose.waitForIdle()
            val before = komga.toldAbout.count { it == book }
            scenario.leaveAndReturn {}
            waitFor(position)
            waitUntil { komga.toldAbout.count { it == book } >= before + questions }
            waitABit()
            assertEquals(before + questions, komga.toldAbout.count { it == book })
            compose.onNodeWithText("Stay here").assertDoesNotExist()
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            swipeToNextPage(from = 1)
            sentProgress("one")
            komga.savesProgress = false
            swipeToNextPage(from = 2)
            sentProgress("one")
            komga.savesProgress = true // Leaving is another try to save the last page, so Komga is ahead only then.
            swipeToPreviousPage(from = 3)
            comeBack(scenario, "one", "2 of 3", questions = 2) // One before the last page is saved.
            repeat(2) { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
            tap("Manga")
            tap("Volume 3")
            comeBack(scenario, "volume3", "1 of 190", questions = 1)
            compose.onNodeWithContentDescription("Back").performClick()
            holdAndTap("Volume 2", "Read incognito")
            comeBack(scenario, "volume2", "42 of 180", questions = 0)
        }
    }

    @Test
    fun `the list shows how far the user got in the book they come back from`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Page 2 of 3")
            tap("Issue 1")
            swipeToNextPage(from = 2)
            assertEquals(listOf("one" to 2, "one" to 3), sentProgress("one"))
            komga.knowsProgress = false
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Page 2 of 3") // Komga couldn't say, so the list stays as it was.
            komga.knowsProgress = true
            tap("Issue 1")
            waitFor("1 of 3")
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor(hasStateDescription("Read"))
        }
    }

    @Test
    fun `the list shows a page that was still moving when the user went back`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() } // A click would give the page time to stop.
            compose.mainClock.autoAdvance = true
            waitFor("Page 2 of 3")
        }
    }

    @Test
    fun `the list shows how far the user got after Android restored the app in the reader`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            swipeToNextPage(from = 1)
            scenario.savedState()
        }
        restoreApp(state) {
            swipeToNextPage(from = 2)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor(hasStateDescription("Read"))
        }
    }

    @Test
    fun `the list also shows that when the user first started to go back, but didn't`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            scenario.savedState()
        }
        restoreApp(state) { activity ->
            waitFor(hasContentDescription("Page 1"))
            // The gesture already shows the list behind the page.
            activity.onBackPressedDispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT))
            activity.onBackPressedDispatcher.dispatchOnBackProgressed(BackEventCompat(90f, 0f, 0.4f, BackEventCompat.EDGE_LEFT))
            waitFor("3 pages")
            activity.onBackPressedDispatcher.dispatchOnBackCancelled()
            swipeToNextPage(from = 1)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Page 2 of 3")
        }
    }

    @Test
    fun `opens a book and a list although the server doesn't answer to a page it was sent`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            komga.readyToSave = CompletableDeferred()
            swipeToNextPage(from = 1)
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Issue 1")
            waitFor("1 of 3")
            repeat(2) { compose.onNodeWithContentDescription("Back").performClick(); compose.waitForIdle() }
            tap("Space / Patrol?")
            waitFor("Issue 1")
        }
    }

    @Test
    fun `a slow answer about a book doesn't replace a newer one in the list`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            sentProgress("one")
            val slow = CompletableDeferred<Unit>()
            komga.readyToTell = slow
            compose.onNodeWithContentDescription("Back").performClick()
            waitUntil { komga.toldAbout.count { it == "one" } == 2 }
            komga.readyToTell = CompletableDeferred(Unit)
            tap("Issue 1")
            swipeToNextPage(from = 2)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor(hasStateDescription("Read"))
            slow.complete(Unit)
            waitABit()
            compose.onNode(hasStateDescription("Read")).assertIsDisplayed()
        }
    }

    private val anyReadBar = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    @Test
    fun `a bar shows how much was read, on the page and on the covers of started books`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            waitFor(hasReadBar(42 / 180f)) // Not one for each book: the others weren't started, or are finished.
            assertEquals(1, compose.onAllNodes(anyReadBar).fetchSemanticsNodes().size)
            tap("Volume 1")
            waitFor(hasContentDescription("Page 1"))
            waitFor(slider and hasStateDescription("1 of 3"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeRight() }
            waitFor(slider and hasStateDescription("2 of 3"))
            compose.onNodeWithContentDescription("Page 2").performClick()
            waitUntil { compose.onAllNodes(slider).fetchSemanticsNodes().isEmpty() }
            compose.onNodeWithContentDescription("Page 2").performClick()
            waitFor(slider and hasStateDescription("2 of 3"))
        }
    }

    @Test
    fun `a book the app can't open has a bar too when it was started somewhere else`() {
        komga.progress["novel"] = FakeKomga.Progress(42)
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Space / Patrol?")
            waitFor(hasReadBar(42 / 312f))
        }
    }

    /** How bright the bar is at its left and right end. */
    private fun endsOfReadBar(): Pair<Float, Float> {
        val bar = compose.onNode(anyReadBar, useUnmergedTree = true).captureToImage().toPixelMap()
        val middle = bar.height - 4 // It's 4 pixels high with an edge of 2, at the bottom of the picture.
        return bar[4, middle].luminance() to bar[bar.width - 5, middle].luminance()
    }

    /** How bright the slider is at its left and right end. */
    private fun endsOfSlider(): Pair<Float, Float> {
        val bar = compose.onNode(slider).captureToImage().toPixelMap()
        // On the first page, only the handle is bright there.
        fun brightest(columns: IntRange) = columns.maxOf { bar[it, bar.height / 2].luminance() }
        return brightest(8..14) to brightest(bar.width - 15..bar.width - 9)
    }

    @Test
    fun `the bar fills in the direction the book is read, on the cover too`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor(slider and hasStateDescription("42 of 180"))
            waitFor(hasContentDescription("Page 42"))
            endsOfSlider().let { (left, right) -> assertTrue("$left, $right", right > 0.9f && left < 0.5f) }
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Page 42 of 180")
            endsOfReadBar().let { (left, right) -> assertTrue("$left, $right", right > 0.9f && left < 0.5f) }
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Space / Patrol?")
            tap("Issue 1")
            waitFor(hasContentDescription("Page 1"))
            endsOfSlider().let { (left, right) -> assertTrue("$left, $right", left > 0.9f && right < 0.5f) }
        }
    }

    @Test
    fun `marks a finished book as unread, and forgets the page of a started one`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 3", "Mark as unread")
            waitFor("190 pages")
            holdAndTap("Volume 2", "Reset progress")
            tap("Volume 2")
            waitFor("1 of 180")
            assertEquals(listOf("volume3" to null, "volume2" to null), sentProgress("volume2"))
            assertEquals(emptyMap<String, Any>(), komga.progress)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("180 pages")
            compose.onNodeWithText("Volume 2").performTouchInput { longClick() }
            waitFor("Mark as read")
            compose.onNodeWithText("Reset progress").assertDoesNotExist() // There's nothing left to reset.
        }
    }

    /** Opens the open book's menu, and closes it again. */
    private fun optionsOfOpenBook(): List<String> {
        compose.onNodeWithContentDescription("More options").performClick()
        waitFor(hasAnyAncestor(isPopup()) and hasClickAction())
        val options = compose.onAllNodes(hasAnyAncestor(isPopup()) and hasClickAction()).fetchSemanticsNodes()
            .map { it.config[SemanticsProperties.Text].single().text }
        Espresso.pressBack()
        waitUntil { compose.onAllNodes(isPopup()).fetchSemanticsNodes().isEmpty() }
        return options
    }

    @Test
    fun `an open book's menu offers what fits how far it was read by now`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            assertEquals(listOf("Mark as read"), optionsOfOpenBook())
            swipeToNextPage(from = 1)
            sentProgress("one")
            assertEquals(listOf("Mark as read", "Reset progress"), optionsOfOpenBook())
            swipeToNextPage(from = 2)
            sentProgress("one")
            assertEquals(listOf("Mark as unread"), optionsOfOpenBook())
            swipeToPreviousPage(from = 3)
            sentProgress("one")
            assertEquals("It's still read", listOf("Mark as unread"), optionsOfOpenBook())
            komga.savesProgress = false
            swipeToNextPage(from = 2)
            compose.waitForIdle()
            assertEquals("Komga already has the last page", listOf("Mark as unread"), optionsOfOpenBook())
        }
    }

    @Test
    fun `an open book can still be marked as read when Komga couldn't save its last page`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            sentProgress("one")
            komga.savesProgress = false
            swipeToNextPage(from = 2)
            assertEquals(listOf("one" to 2), sentProgress("one"))
            assertEquals(listOf("Mark as read", "Reset progress"), optionsOfOpenBook())
        }
    }

    @Test
    fun `a finished book can still be marked as unread when Komga couldn't save a page of it`() {
        komga.progress["one"] = FakeKomga.Progress(3, completed = true)
        komga.savesProgress = false
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            assertEquals(emptyList<Pair<String, Int?>>(), sentProgress("one"))
            assertEquals(listOf("Mark as unread"), optionsOfOpenBook())
        }
    }

    @Test
    fun `a menu doesn't change while it's open or closing`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            sentProgress("one")
            val answer = CompletableDeferred<Unit>()
            komga.readyToSave = answer
            swipeToNextPage(from = 2)
            compose.onNodeWithContentDescription("More options").performClick()
            waitFor("Mark as read")
            answer.complete(Unit)
            assertEquals("one" to 3, sentProgress("one").last())
            compose.waitForIdle()
            compose.onNodeWithText("Mark as read").assertIsDisplayed()
            compose.onNodeWithText("Mark as unread").assertDoesNotExist()
            compose.mainClock.autoAdvance = false
            Espresso.pressBack()
            repeat(3) { compose.mainClock.advanceTimeByFrame() }
            compose.onNodeWithText("Mark as read").assertExists("It's still fading out")
            compose.onNodeWithText("Mark as unread").assertDoesNotExist()
            compose.mainClock.autoAdvance = true
            waitUntil { compose.onAllNodes(isPopup()).fetchSemanticsNodes().isEmpty() }
            assertEquals(listOf("Mark as unread"), optionsOfOpenBook())
        }
    }

    @Test
    fun `marking an open book closes it, and the list shows the change`() {
        fun choose(action: String) {
            compose.onNodeWithContentDescription("More options").performClick()
            tap(action)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            swipeToNextPage(from = 1)
            choose("Reset progress")
            waitFor("3 pages")
            assertEquals("one" to null, sentProgress("one").last())
            tap("Issue 1")
            waitFor("1 of 3")
            choose("Mark as read")
            waitFor(hasStateDescription("Read"))
            assertEquals("one" to 3, sentProgress("one").last())
            tap("Issue 1")
            waitFor("1 of 3")
            choose("Mark as unread")
            waitFor("3 pages")
            assertNull(komga.progress["one"])
        }
    }

    @Test
    fun `no page undoes that the book was marked, whether it stops moving after that or wasn't saved before`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = GlobalContext.get().run { ReaderViewModel("one", incognito = false, get(), get(), get(), SavedStateHandle()) }
            waitUntil { model.state.value is Load.Ready }
            model.onPageShown(0)
            komga.savesProgress = false
            model.onPageShown(1)
            assertEquals(emptyList<Any>(), sentProgress("one"))
            komga.savesProgress = true
            model.markUnread()
            model.onLeave(2)
            assertEquals(listOf("one" to null), sentProgress("one"))
        }
    }

    @Test
    fun `no page undoes that the book was marked while Komga was asked how far it has`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            val model = GlobalContext.get().run { ReaderViewModel("one", incognito = false, get(), get(), get(), SavedStateHandle()) }
            waitUntil { model.state.value is Load.Ready }
            model.onPageShown(0)
            model.onLeave(0)
            val answer = CompletableDeferred<Unit>()
            komga.readyToTell = answer
            model.onReturn()
            model.onPageShown(1)
            waitUntil { komga.toldAbout.count { it == "one" } == 2 }
            model.markUnread()
            answer.complete(Unit)
            waitABit()
            assertEquals(listOf("one" to null), sentProgress("one"))
        }
    }

    @Test
    fun `reading incognito opens a book where the user left it and saves nothing, also after Android restored the app`() {
        fun turnPage(from: Int) {
            waitFor(hasContentDescription("Page $from"))
            compose.onNodeWithContentDescription("Page $from").performTouchInput { swipeRight() }
            waitFor("${from + 1} of 180")
            compose.onNodeWithContentDescription("Incognito").assertIsDisplayed()
        }
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 2", "Read incognito")
            waitFor("42 of 180")
            compose.onNodeWithContentDescription("More options").assertDoesNotExist()
            turnPage(from = 42)
            scenario.savedState()
        }
        restoreApp(state) {
            turnPage(from = 43)
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Page 42 of 180")
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `a finished book stays read when it's read again incognito`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 3", "Read incognito")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeRight() }
            waitFor("2 of 190")
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor(hasStateDescription("Read"))
            assertEquals(emptyList<Any>(), sentProgress("volume3"))
        }
    }

    @Test
    fun `marks a book as read, whether it was started or not`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            holdAndTap("Volume 1", "Mark as read")
            waitUntil { compose.onAllNodes(hasStateDescription("Read")).fetchSemanticsNodes().size == 2 } // Volume 3 was read before.
            compose.onNode(hasText("Volume 1") and hasStateDescription("Read")).assertIsDisplayed()
            holdAndTap("Volume 2", "Mark as read")
            waitUntil { compose.onAllNodes(hasStateDescription("Read")).fetchSemanticsNodes().size == 3 }
            compose.onNode(anyReadBar, useUnmergedTree = true).assertDoesNotExist()
            assertEquals(listOf("volume" to 3, "volume2" to 180), sentProgress("volume2"))
            compose.onNodeWithText("Volume 2").performTouchInput { longClick() }
            waitFor("Mark as unread")
            compose.onNodeWithText("Mark as read").assertDoesNotExist()
            tap("Mark as unread")
            waitFor("180 pages")
        }
    }

    @Test
    fun `says so when a book couldn't be marked as unread, although the user has moved on`() {
        fun fail(whileWaiting: () -> Unit) {
            val answer = CompletableDeferred<Unit>()
            komga.readyToSave = answer
            holdAndTap("Volume 2", "Reset progress")
            whileWaiting()
            answer.complete(Unit)
            waitFor("Komga had a problem (error 500).")
            tap("OK")
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            compose.onNodeWithContentDescription("Back").performClick()
            komga.savesProgress = false
            fail {
                scenario.moveToState(Lifecycle.State.STARTED)
                scenario.moveToState(Lifecycle.State.RESUMED)
                compose.onNodeWithText("Couldn’t change this in Komga").assertDoesNotExist()
            }
            waitFor("Page 42 of 180")
            fail {
                compose.onNodeWithContentDescription("Back").performClick()
                waitFor("1 of 3 read")
            }
            tap("Manga")
            waitFor("Page 42 of 180")
        }
    }

    @Test
    fun `leaves the list as it was when Komga can't say how far a book was read, until it's shown again`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            signIn()
            openComics()
            tap("Manga")
            komga.knowsProgress = false
            holdAndTap("Volume 2", "Reset progress")
            waitUntil { komga.progress["volume2"] == null }
            waitFor("Page 42 of 180")
            compose.onNodeWithText("Couldn’t change this in Komga").assertDoesNotExist() // Because that did work.
            komga.knowsProgress = true
            scenario.moveToState(Lifecycle.State.STARTED)
            scenario.moveToState(Lifecycle.State.RESUMED)
            waitFor("180 pages")
        }
    }

    @Test
    fun `opens a book where another device left it, although the list is older`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Manga")
            waitFor("Page 42 of 180")
            komga.progress["volume2"] = FakeKomga.Progress(100)
            tap("Volume 2")
            waitFor("100 of 180")
            assertEquals("Opening a book isn't reading it", emptyList<Any>(), sentProgress("volume2"))
            compose.onNodeWithContentDescription("Back").performClick()
            waitFor("Page 100 of 180")
        }
    }

    @Test
    fun `starts a finished book over, but leaves it finished until a page is turned`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 3")
            waitFor("1 of 190")
            waitFor(hasContentDescription("Page 1"))
            assertEquals(emptyList<Any>(), sentProgress("volume3"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeRight() }
            waitFor("2 of 190")
            assertEquals(listOf("volume3" to 2), sentProgress("volume3"))
        }
    }

    @Test
    fun `dragging a page and letting it go back isn't reading`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 3")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput {
                down(centerLeft)
                repeat(8) { moveBy(Offset(width / 10f, 0f)) }
            }
            waitFor("2 of 190") // Closer to the next page, but not turned.
            compose.onNodeWithContentDescription("Page 1").performTouchInput {
                // Still closer to the next page when the finger is lifted. Fast enough to count, also after a pause.
                repeat(4) { moveBy(Offset(-10f, 0f)) }
                up()
            }
            waitFor("1 of 190")
            assertEquals(emptyList<Any>(), sentProgress("volume3"))
            assertEquals(FakeKomga.Progress(190, completed = true), komga.progress["volume3"])
        }
    }

    @Test
    fun `a page the user still holds isn't turned when the app is closed`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 3")
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").performTouchInput {
                down(centerLeft)
                repeat(4) { moveBy(Offset(width / 10f, 0f)) } // Far enough for the pager to go on, if it was let go of.
            }
            scenario.moveToState(Lifecycle.State.CREATED)
            runBlocking { GlobalContext.get().get<ProgressSaver>().awaitSent() }
            assertEquals(emptyList<Any>(), komga.sentProgress)
        }
    }

    @Test
    fun `leaves a book read when the user looks back from its end, also after Android restored the app`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            swipeToNextPage(from = 1)
            swipeToNextPage(from = 2)
            swipeToPreviousPage(from = 3)
            assertEquals("one" to 3, sentProgress("one").last())
            scenario.savedState()
        }
        restoreApp(state) {
            swipeToPreviousPage(from = 2)
            assertEquals("one" to 3, sentProgress("one").last())
            assertEquals(FakeKomga.Progress(3, completed = true), komga.progress["one"])
        }
    }

    @Test
    fun `saves a page that's still moving when the user leaves`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            waitFor(hasContentDescription("Page 1"))
            compose.mainClock.autoAdvance = false
            compose.onNodeWithContentDescription("Page 1").performTouchInput { swipeLeft() }
            scenario.moveToState(Lifecycle.State.CREATED)
            waitWithoutScreen { komga.progress["one"] == FakeKomga.Progress(2) }
        }
    }

    @Test
    fun `a book with one page is read once it's open`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Zebra")
            tap("Strip")
            waitFor("1 of 1")
            assertEquals(listOf("strip" to 1), sentProgress("strip"))
            assertEquals(FakeKomga.Progress(1, completed = true), komga.progress["strip"])
        }
    }

    @Test
    fun `doesn't start at the first page when it can't tell where the user was`() {
        komga.knowsProgress = false
        ActivityScenario.launch(MainActivity::class.java).use {
            openManga("Volume 2")
            waitFor("Komga had a problem (error 500).")
            komga.knowsProgress = true
            tap("Try again")
            waitFor("42 of 180")
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `opens a book that got shorter at its last page, but doesn't mark it as read`() {
        komga.progress["one"] = FakeKomga.Progress(40)
        ActivityScenario.launch(MainActivity::class.java).use {
            openIssue1()
            waitFor("3 of 3")
            assertEquals(emptyList<Any>(), sentProgress("one"))
        }
    }

    @Test
    fun `keeps the page on screen when the phone is turned or Android restores the app`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            swipeToNextPage(from = 1)
            assertEquals(listOf("one" to 2), sentProgress("one"))
            komga.progress["one"] = FakeKomga.Progress(3) // From another device.
            scenario.recreate()
            waitFor("2 of 3")
            scenario.savedState()
        }
        restoreApp(state) {
            waitFor("2 of 3")
            assertEquals("The other device got further", listOf("one" to 2), sentProgress("one"))
        }
    }

    /** Pulls a page to where the next one starts to show, without letting go. */
    private fun holdPagePartway() {
        waitFor(hasContentDescription("Page 1"))
        compose.onNodeWithContentDescription("Page 1").performTouchInput {
            down(centerRight)
            repeat(4) { moveBy(Offset(-width / 10f, 0f)) }
        }
        compose.onNodeWithContentDescription("Page 2").assertIsDisplayed()
    }

    @Test
    fun `a page that's being dragged when the phone is turned moves into place`() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            holdPagePartway()
            scenario.recreate()
            waitFor(hasContentDescription("Page 1"))
            compose.onNodeWithContentDescription("Page 1").assertLeftPositionInRootIsEqualTo(0.dp)
            assertEquals(emptyList<Any>(), sentProgress("one"))
        }
    }

    @Test
    fun `saves the first page turned to after Android closed the app in the middle of a swipe`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openIssue1()
            holdPagePartway()
            scenario.savedState()
        }
        restoreApp(state) {
            swipeToNextPage(from = 1)
            assertEquals(listOf("one" to 2), sentProgress("one"))
        }
    }

    @Test
    fun `goes to the last page if the book got shorter before Android restored the app`() {
        val state = ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            openManga("Volume 2")
            waitFor("42 of 180")
            scenario.savedState()
        }
        komga.replaceFile("volume2", pages = 20)
        restoreApp(state) {
            waitFor("20 of 20")
            assertEquals(emptyList<Any>(), sentProgress("volume2"))
        }
    }

    @Test
    fun `asks again for a cover that wasn't there yet`() {
        komga.missingOnce += coverInList
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
            tap("Space / Patrol?")
            waitUntil { komga.images.count { it == coverInList } == 1 }
            compose.onNodeWithContentDescription("Back").performClick()
            tap("Space / Patrol?")
            waitUntil { komga.sentImages.count { it == coverInList } == 1 }
            assertEquals(2, komga.images.count { it == coverInList })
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
            type("Email", FakeKomga.EMAIL)
            for ((message, failure) in problems) {
                komga.failure = failure
                type("Password", FakeKomga.PASSWORD)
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
            type("Email", FakeKomga.EMAIL)
            type("Password", FakeKomga.PASSWORD)
            komga.failure = LocalNetworkException(SocketTimeoutException())
            tap("Connect")
            waitFor("Allow access")
            shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(LOCAL_NETWORK_PERMISSION)
            komga.failure = null
            tap("Allow access")
            waitForLibraries()
        }
    }

    @Test
    fun `trying a damaged page again asks the server for it`() {
        komga.damagedOnce += "/api/v1/books/one/pages/1"
        ActivityScenario.launch(MainActivity::class.java).use {
            signIn()
            openComics()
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
            waitForLibraries()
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
            openComics()
            waitUntil { cover in komga.sentImages && images.diskCache!!.size > 0 && images.memoryCache!!.size > 0 }
            openTab("Home")
            // A saved image that Komga then fails to send has to go too.
            images.memoryCache!!.clear()
            komga.missingOnce += cover
            openTab("Series")
            waitUntil { cover !in komga.missingOnce && images.memoryCache!!.size > 0 }
            compose.onNodeWithContentDescription("More options").performClick()
            tap("Sign out")
            waitFor("Connect to Komga")
            waitUntil { images.diskCache!!.size == 0L && images.memoryCache!!.size == 0L }
            waitUntil { librariesClosed }
        }
    }
}
