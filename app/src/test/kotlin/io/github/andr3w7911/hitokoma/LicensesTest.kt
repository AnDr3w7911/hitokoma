package io.github.andr3w7911.hitokoma

import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.andr3w7911.hitokoma.ui.librariesInApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the app is made with, and on what terms. */
class LicensesTest : WholeAppTest() {
    private val libraries get() = librariesInApp(ApplicationProvider.getApplicationContext())

    /** A new library can bring a license that isn't in `app/licenses` yet, or one that names who made the library. */
    @Test
    fun `every library has the whole text of its license`() {
        assertEquals(emptyList<String>(), libraries.filter { it.licenses.isEmpty() }.map { it.uniqueId })
    }

    /** Its text also has the licenses of everything built into it, which can change with each version. */
    @Test
    fun `the license of ONNX Runtime is for the version in the app`() {
        val onnxRuntime = libraries.single { it.uniqueId == "com.microsoft.onnxruntime:onnxruntime-android" }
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
        tap("onnx-runtime")
        waitFor(hasText("Copyright (c) Microsoft Corporation", substring = true))
        compose.onNodeWithContentDescription("Back").performClick()
        waitFor("onnx-runtime") // The list is still where it was.
        activity.close()
    }
}
