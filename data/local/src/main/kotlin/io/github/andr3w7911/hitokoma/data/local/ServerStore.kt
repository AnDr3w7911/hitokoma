package io.github.andr3w7911.hitokoma.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.core.IOException
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

sealed interface SavedServer {
    /** Not read from storage yet. */
    data object Loading : SavedServer
    data object None : SavedServer
    data class Found(val server: KomgaServer) : SavedServer
}

/** Remembers the Komga server between app starts, with its API key encrypted. */
class ServerStore(
    private val preferences: DataStore<Preferences>,
    private val cipher: SecretCipher,
    scope: CoroutineScope,
) {
    val saved: StateFlow<SavedServer> = preferences.data
        .retryWhen { cause, _ ->
            if (cause !is IOException) return@retryWhen false
            // Shows the sign-in screen meanwhile. Giving up here would leave it there even after signing in.
            emit(emptyPreferences())
            delay(RETRY_MILLIS)
            true
        }
        .map { read(it) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, SavedServer.Loading)

    val current: KomgaServer? get() = (saved.value as? SavedServer.Found)?.server

    /** Returns once [current] is the new server. Throws if it couldn't be saved, or not in a way that can be read back. */
    suspend fun save(server: KomgaServer) {
        val encrypted = withContext(Dispatchers.IO) {
            cipher.encrypt(server.apiKey).also { check(cipher.decrypt(it) == server.apiKey) { UNREADABLE } }
        }
        preferences.edit {
            it[URL] = server.url
            it[API_KEY] = encrypted
            val keyId = server.keyId
            if (keyId != null) it[KEY_ID] = keyId else it.remove(KEY_ID)
        }
        if (withTimeoutOrNull(READ_BACK_MILLIS) { saved.first { it == SavedServer.Found(server) } } == null) {
            clear() // The app's next start could still read it, after the user was told it isn't saved.
            error(UNREADABLE)
        }
    }

    suspend fun clear() {
        preferences.edit {
            it.remove(URL)
            it.remove(API_KEY)
            it.remove(KEY_ID)
        }
    }

    private suspend fun read(stored: Preferences): SavedServer {
        val url = stored[URL] ?: return SavedServer.None
        val encrypted = stored[API_KEY] ?: return SavedServer.None
        // The Keystore can fail for a moment, and nothing else would try again before the app's next start.
        repeat(DECRYPT_TRIES) { attempt ->
            if (attempt > 0) delay(DECRYPT_RETRY_MILLIS)
            cipher.decrypt(encrypted)?.let { return SavedServer.Found(KomgaServer(url, it, stored[KEY_ID])) }
        }
        return SavedServer.None
    }

    companion object {
        private val URL = stringPreferencesKey("server_url")
        private val API_KEY = stringPreferencesKey("server_api_key")
        private val KEY_ID = stringPreferencesKey("server_key_id") // Missing for a key the user made.
        private const val RETRY_MILLIS = 2_000L
        private const val DECRYPT_TRIES = 3
        private const val DECRYPT_RETRY_MILLIS = 300L
        private const val READ_BACK_MILLIS = 5_000L
        private const val UNREADABLE = "Can't read back the saved API key"

        /** Keeps the server in [file], and starts over if that gets damaged. */
        fun open(cipher: SecretCipher, scope: CoroutineScope, file: () -> File) = ServerStore(
            preferences = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope,
                produceFile = file,
            ),
            cipher = cipher,
            scope = scope,
        )
    }
}
