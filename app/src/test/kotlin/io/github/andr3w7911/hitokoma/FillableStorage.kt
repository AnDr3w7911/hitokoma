package io.github.andr3w7911.hitokoma

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

/** Keeps preferences like a phone that may get too full to save any. */
class FillableStorage : DataStore<Preferences> {
    override val data = MutableStateFlow(emptyPreferences())

    @Volatile
    var isFull = false

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
        if (isFull) throw IOException("No space left on device")
        return transform(data.value).also { data.value = it }
    }
}
