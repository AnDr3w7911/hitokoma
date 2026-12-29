package io.github.andr3w7911.hitokoma.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import com.mikepenz.aboutlibraries.Libs
import com.mikepenz.aboutlibraries.entity.Library
import com.mikepenz.aboutlibraries.util.withJson
import io.github.andr3w7911.hitokoma.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The libraries in the app, sorted by name. The build lists them, and adds what's in `app/licenses`: the models, and the
 * texts of the licenses. If a library has a text of its own there, the build also keeps the license without one. Some
 * libraries come in parts with the same name and license, such as Koin. They're listed once.
 */
fun librariesInApp(context: Context): List<Library> =
    Libs.Builder().withJson(context, R.raw.aboutlibraries).build().libraries.map { library ->
        library.copy(licenses = library.licenses.filterNot { it.licenseContent.isNullOrBlank() }.toSet())
    }.distinctBy { it.name to it.licenses }

/** Null while they load. */
@Composable
private fun rememberLibraries(): List<Library>? {
    val context = LocalContext.current
    val libraries by produceState<List<Library>?>(null) {
        value = withContext(Dispatchers.IO) { librariesInApp(context) }
    }
    return libraries
}

/** Everything the app is made with. */
@Composable
fun LicensesScreen(onOpen: (Library) -> Unit, onBack: () -> Unit) {
    val libraries = rememberLibraries()
    val position = rememberLazyListState()
    Scaffold(topBar = { TitleBar(stringResource(R.string.licenses), onBack) }) { insets ->
        if (libraries != null) {
            LazyColumn(Modifier.fillMaxSize(), position, contentPadding = insets) {
                items(libraries, key = { it.uniqueId }) { library ->
                    ListItem(
                        headlineContent = { Text(library.name) },
                        supportingContent = { Text(library.licenses.joinToString { it.name }) },
                        modifier = Modifier.clickable(onClick = dropUnlessResumed { onOpen(library) }),
                    )
                }
            }
        }
    }
}

/** The text of a library's license. It's shown in parts, because the one for ONNX Runtime has over 5,000 lines. */
@Composable
fun LicenseScreen(libraryId: String, name: String, onBack: () -> Unit) {
    val library = rememberLibraries()?.find { it.uniqueId == libraryId }
    val parts = remember(library) {
        library?.licenses.orEmpty().flatMap { it.licenseContent!!.split("\n\n") }.filter { it.isNotBlank() }
    }
    val position = rememberLazyListState()
    Scaffold(topBar = { TitleBar(name, onBack) }) { insets ->
        if (parts.isNotEmpty()) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                position,
                contentPadding = insets,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(parts) { Text(it.trimIndent(), style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
