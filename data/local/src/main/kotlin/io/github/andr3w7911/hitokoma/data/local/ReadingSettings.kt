package io.github.andr3w7911.hitokoma.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** How the user likes to read, for all books. */
class ReadingSettings(private val preferences: DataStore<Preferences>, private val scope: CoroutineScope) {
    private val chosen = MutableStateFlow<Boolean?>(null)

    /** True if pages are shown panel by panel. */
    val isGuided: StateFlow<Boolean> = preferences.dataWhenReadable()
        .map { it[GUIDED] ?: false }
        .combine(chosen) { saved, chosen -> chosen ?: saved }
        .stateIn(scope, SharingStarted.Eagerly, false)

    /** Takes effect at once. The job is done when it's also saved. */
    fun setGuided(on: Boolean): Job {
        chosen.value = on
        return scope.launch {
            try {
                // Not just `on`, because this may run after a newer choice was saved.
                preferences.edit { it[GUIDED] = chosen.value ?: on }
            } catch (_: IOException) {
                // The phone may be full. Then it only lasts until the app closes.
            }
        }
    }

    companion object {
        private val GUIDED = booleanPreferencesKey("guided")

        /** Keeps the settings in [file], and starts over if that gets damaged. */
        fun open(scope: CoroutineScope, file: () -> File) = ReadingSettings(
            preferences = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope,
                produceFile = file,
            ),
            scope = scope,
        )
    }
}
