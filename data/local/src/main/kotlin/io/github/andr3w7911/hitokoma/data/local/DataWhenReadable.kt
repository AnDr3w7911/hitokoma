package io.github.andr3w7911.hitokoma.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

private const val RETRY_MILLIS = 2_000L

/** Empty while the file can't be read. Giving up instead of trying again would also miss everything that's saved later. */
internal fun DataStore<Preferences>.dataWhenReadable(): Flow<Preferences> = data.retryWhen { cause, _ ->
    if (cause !is IOException) return@retryWhen false
    emit(emptyPreferences())
    delay(RETRY_MILLIS)
    true
}
