package io.github.andr3w7911.hitokoma.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.ListChoice
import io.github.andr3w7911.hitokoma.data.komga.ListFilter
import io.github.andr3w7911.hitokoma.data.komga.ListOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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

/** What the user picked to look at: the library with this [id], or all of them if it's null. */
data class PickedLibrary(val id: String?)

/** The tabs with a long list. The user can choose how to see each. */
enum class ListTab { Series, Books }

/**
 * Remembers the Komga server between app starts, with its API key encrypted, and which library was picked on it. Also how
 * the user wants to see the long lists.
 */
class ServerStore(
    private val preferences: DataStore<Preferences>,
    private val cipher: SecretCipher,
    scope: CoroutineScope,
) {
    // While it can't be read, the app shows the sign-in screen.
    val saved: StateFlow<SavedServer> = preferences.dataWhenReadable()
        // Not when a library is picked or a list is sorted. If the Keystore failed just then, the app would show the
        // sign-in screen.
        .distinctUntilChanged { old, new -> listOf(URL, API_KEY, KEY_ID).all { old[it] == new[it] } }
        .map { read(it) }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, SavedServer.Loading)

    /** Null if the user hasn't picked one on this server yet. */
    val library: Flow<PickedLibrary?> = preferences.dataWhenReadable()
        .map { stored -> stored[LIBRARY]?.let { PickedLibrary(it.ifEmpty { null }) } }
        .distinctUntilChanged()

    /** How the user wants to see the list in this [tab], whatever the library. */
    fun choice(tab: ListTab): Flow<ListChoice> = preferences.dataWhenReadable()
        .map { stored ->
            ListChoice(
                order = ListOrder.entries.find { it.name == stored[orderOf(tab)] } ?: ListOrder.Title,
                filter = ListFilter.entries.find { it.name == stored[filterOf(tab)] } ?: ListFilter.Everything,
            )
        }
        .distinctUntilChanged()

    val current: KomgaServer? get() = (saved.value as? SavedServer.Found)?.server

    /** Returns once [current] is the new server. Throws if it couldn't be saved, or not in a way that can be read back. */
    suspend fun save(server: KomgaServer) {
        val encrypted = withContext(Dispatchers.IO) {
            cipher.encrypt(server.apiKey).also { check(cipher.decrypt(it) == server.apiKey) { UNREADABLE } }
        }
        preferences.edit {
            if (it[URL] != server.url) it.remove(LIBRARY)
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

    suspend fun pickLibrary(library: PickedLibrary) {
        preferences.edit { it[LIBRARY] = library.id.orEmpty() }
    }

    suspend fun choose(tab: ListTab, choice: ListChoice) {
        preferences.edit {
            it[orderOf(tab)] = choice.order.name
            it[filterOf(tab)] = choice.filter.name
        }
    }

    /** Forgets the server, the library that was picked on it, and how the user wanted to see the lists. */
    suspend fun clear() {
        preferences.edit { it.clear() }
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
        private val LIBRARY = stringPreferencesKey("library_id") // Empty for all of them.
        private fun orderOf(tab: ListTab) = stringPreferencesKey("${tab.name.lowercase()}_order")
        private fun filterOf(tab: ListTab) = stringPreferencesKey("${tab.name.lowercase()}_filter")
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
