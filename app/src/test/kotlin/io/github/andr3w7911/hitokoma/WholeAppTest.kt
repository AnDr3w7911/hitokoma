package io.github.andr3w7911.hitokoma

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.disk.DiskCache
import coil3.disk.directory
import io.github.andr3w7911.hitokoma.data.local.HitokomaDatabase
import io.github.andr3w7911.hitokoma.data.local.SecretCipher
import io.github.andr3w7911.hitokoma.detection.Detection
import io.github.andr3w7911.hitokoma.detection.ModelFiles
import io.github.andr3w7911.hitokoma.detection.PagePixels
import io.github.andr3w7911.hitokoma.detection.PanelDetector
import io.github.andr3w7911.hitokoma.ui.browse.LibrariesViewModel
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.core.context.stopKoin
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.nio.ByteBuffer
import kotlin.math.abs

/** For tests that use the real app, with only the server and the Android Keystore replaced. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // Needed to decode images.
@Config(qualifiers = "w360dp-h740dp") // Robolectric's own screen is smaller than any phone's.
abstract class WholeAppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    protected val komga = FakeKomga(apiKey = "good-key")
    protected var librariesClosed = false
    protected var keyLost = false
    protected val images get() = SingletonImageLoader.get(ApplicationProvider.getApplicationContext())
    protected val thumbnails get() = GlobalContext.get().get<PageThumbnails>().loader

    /**
     * Robolectric's graphics library finishes setting itself up when it's first given a file or a buffer. If a second
     * thread does the same meanwhile, it can stop the whole test run with "Class not found: java/nio/LongBuffer". The app
     * loads several images at once, so give it a buffer before that. On Windows it reads images another way.
     */
    @Before
    fun finishSettingUpGraphics() {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).copyPixelsToBuffer(ByteBuffer.allocateDirect(4))
    }

    @OptIn(DelicateCoilApi::class)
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
        // All tests share Coil's own disk cache, and it can't save an image that the test before still has open.
        val folder = ApplicationProvider.getApplicationContext<Context>().cacheDir.resolve("images")
        val diskCache = DiskCache.Builder().directory(folder).build()
        SingletonImageLoader.setUnsafe(images.newBuilder().diskCache(diskCache).build())
    }

    @OptIn(DelicateCoilApi::class)
    @After
    fun tearDown() {
        GlobalContext.get().get<HitokomaDatabase>().close()
        // Windows can't delete the test's folder while a cache has a file open.
        images.diskCache?.shutdown()
        thumbnails.diskCache?.shutdown()
        stopKoin()
        SingletonImageLoader.reset()
    }

    /** Stands in for the models, which aren't there in the tests. */
    protected fun replaceDetector(detect: suspend (PagePixels) -> Detection) {
        val detector = object : PanelDetector {
            override suspend fun detect(page: PagePixels) = detect(page)
        }
        loadKoinModules(module { single<PanelDetector> { detector } })
        models.forEach {
            it.parentFile!!.mkdirs()
            it.createNewFile()
        }
    }

    protected val models get() = GlobalContext.get().get<ModelFiles>().run { listOf(panels, balloons) }

    protected fun waitUntil(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        compose.waitForIdle() // Lets the app do its work, which a condition outside the screen wouldn't.
        condition()
    }

    /** For something that shouldn't happen, or that can't be seen. */
    protected fun waitABit() = repeat(20) {
        Thread.sleep(10)
        compose.waitForIdle()
    }

    protected fun waitFor(what: SemanticsMatcher) = waitUntil { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }

    protected fun waitFor(text: String) = waitFor(hasText(text))

    protected fun tap(text: String) {
        waitFor(text)
        compose.onNodeWithText(text).performClick()
    }

    protected fun type(label: String, text: String) {
        compose.onNodeWithText(label).performTextClearance()
        compose.onNodeWithText(label).performTextInput(text)
    }

    protected fun signIn() {
        waitFor("Connect to Komga")
        type("Server address", "komga.example.com")
        type("Email", FakeKomga.EMAIL)
        type("Password", FakeKomga.PASSWORD)
        tap("Connect")
        waitFor("Home")
    }

    protected fun openTab(name: String) {
        val tab = hasText(name) and isSelectable()
        waitFor(tab)
        compose.onNode(tab).performClick()
    }

    /** The tabs are there right after signing in. The libraries to pick from only are if the saved address and key work. */
    protected fun waitForLibraries() {
        openTab("Series")
        waitFor("Comics")
    }

    /** Picks the library called Comics, which shows its series. */
    protected fun openComics() {
        waitForLibraries()
        tap("Comics")
    }

    /** Where a page is, including what doesn't fit on the screen. */
    protected fun boundsOf(number: Int): Rect {
        val picture = compose.onNodeWithContentDescription("Page $number", useUnmergedTree = true)
            .fetchSemanticsNode().layoutInfo.coordinates
        return picture.findRootCoordinates().localBoundingBoxOf(picture, clipBounds = false)
    }

    protected fun hasReadBar(part: Float) = SemanticsMatcher("has a bar at $part") {
        val bar = it.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)
        bar != null && bar.range == 0f..1f && abs(bar.current - part) < 0.001f
    }

    /** Goes to other pages of an open book. */
    protected val slider = hasContentDescription("Go to page")

    /** Moves the slider like a screen reader does, right to this page. */
    protected fun slideTo(page: Int) {
        waitFor(slider)
        compose.onNode(slider).performSemanticsAction(SemanticsActions.SetProgress) { it(page - 1f) }
    }

    /** Presses and holds a book in the list, then taps what that offers. */
    protected fun holdAndTap(book: String, action: String) {
        waitFor(book)
        compose.onNodeWithText(book).performTouchInput { longClick() }
        tap(action)
    }

    protected fun openIssue1() {
        signIn()
        openComics()
        tap("Space / Patrol?")
        tap("Issue 1")
    }

    protected fun openManga(volume: String) {
        signIn()
        openComics()
        tap("Manga")
        tap(volume)
    }

    /** What Android keeps of the app when it closes it. */
    protected fun ActivityScenario<MainActivity>.savedState(): Bundle {
        lateinit var saved: Bundle
        onActivity { saved = savedState(it) }
        return saved
    }

    protected fun savedState(activity: MainActivity): Bundle {
        val state = Bundle()
        InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(activity, state)
        val parcel = Parcel.obtain()
        parcel.writeBundle(state) // The bundle itself would still change when the activity is destroyed.
        parcel.setDataPosition(0)
        return parcel.readBundle(MainActivity::class.java.classLoader)!!
    }

    /** Android also keeps the [orientation] that the app asked for. */
    protected fun restoreApp(
        state: Bundle,
        orientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
        check: (MainActivity) -> Unit,
    ) = Robolectric.buildActivity(MainActivity::class.java).use {
        it.get().requestedOrientation = orientation
        it.setup(state)
        check(it.get())
        it.pause().stop().destroy()
    }

    /** What the app told Komga so far, including what it's about to. */
    protected fun sentProgress(bookId: String): List<Pair<String, Int?>> {
        compose.waitForIdle()
        runBlocking { GlobalContext.get().get<ProgressSaver>().awaitSent(bookId) }
        return komga.sentProgress
    }
}
