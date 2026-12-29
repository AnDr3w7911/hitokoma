package io.github.andr3w7911.hitokoma

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.util.withJson
import io.github.andr3w7911.hitokoma.ui.librariesInApp
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app is made with, and on what terms. */
class LicensesTest : WholeAppTest() {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    /**
     * A new library can bring a license that isn't in `app/licenses` yet, or one that names who made the library. The app
     * leaves out a license without a text, so this looks at what the build made. For a library that's in `app/licenses`
     * itself, only the licenses it has there count.
     */
    @Test
    fun `every license has its text`() {
        val own = File("licenses/libraries").listFiles()!!.map { JSONObject(it.readText()) }.associate { library ->
            val licenses = library.getJSONArray("licenses")
            library.getString("uniqueId") to List(licenses.length()) { licenses.getString(it) }
        }
        val built = Libs.Builder().withJson(context, R.raw.aboutlibraries).build().libraries
        val incomplete = built.filter { library ->
            val withText = library.licenses.filterNot { it.licenseContent.isNullOrBlank() }.map { it.hash }
            val needed = own[library.uniqueId] ?: library.licenses.map { it.hash }
            needed.isEmpty() || !withText.containsAll(needed)
        }
        assertEquals(emptyList<String>(), incomplete.map { it.uniqueId })
    }

    @Test
    fun `no two libraries look the same`() {
        val rows = librariesInApp(context).map { library -> library.name to library.licenses.map { it.name } }
        assertEquals(rows.distinct(), rows)
    }

    /** Its text also has the licenses of everything built into it, which can change with each version. */
    @Test
    fun `the license of ONNX Runtime is for the version in the app`() {
        val onnxRuntime = librariesInApp(context).single { it.uniqueId == "com.microsoft.onnxruntime:onnxruntime-android" }
        val version = onnxRuntime.artifactVersion!!
        assertTrue("Update app/licenses/licenses/onnxruntime.json", "/v$version/" in onnxRuntime.licenses.single().url!!)
    }

    @Test
    fun `shows the libraries and their licenses`() {
        val activity = ActivityScenario.launch(MainActivity::class.java)
        signIn()
        compose.onNodeWithContentDescription("More options").performClick()
        tap("Licenses")
        waitFor(hasScrollToNodeAction())
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("onnx-runtime"))
        // The row can end up behind the title, where a tap wouldn't reach it.
        compose.onNodeWithText("onnx-runtime").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(hasText("Copyright (c) Microsoft Corporation", substring = true))
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Licenses")
        waitFor("onnx-runtime") // The list is still where it was.
        activity.close()
    }

    @Test
    fun `opens once when tapped twice`() {
        val activity = ActivityScenario.launch(MainActivity::class.java)
        signIn()
        compose.onNodeWithContentDescription("More options").performClick()
        waitFor("Licenses")
        compose.onNodeWithText("Licenses").performTouchInput { doubleClick(delayMillis = 80) }
        waitFor(hasScrollToNodeAction())
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("Home")
        activity.close()
    }
}
