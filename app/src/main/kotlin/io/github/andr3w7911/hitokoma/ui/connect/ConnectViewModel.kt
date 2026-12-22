package io.github.andr3w7911.hitokoma.ui.connect

import android.security.NetworkSecurityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.ServerAddress
import io.github.andr3w7911.hitokoma.data.komga.parseServerAddress
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

sealed interface ConnectError {
    data object NoAddress : ConnectError
    data object BadAddress : ConnectError
    data object NotHttps : ConnectError
    data object BadKey : ConnectError
    data object NotSaved : ConnectError
    data class Komga(val error: KomgaException) : ConnectError
}

class ConnectViewModel(
    private val api: KomgaApi,
    private val store: ServerStore,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    // Outlives the app being closed in the background, while the user makes a key in the browser. The key mustn't.
    var address by mutableStateOf(savedState[ADDRESS] ?: "")
        private set
    var apiKey by mutableStateOf("")
        private set
    var connecting by mutableStateOf(false)
        private set
    var error by mutableStateOf<ConnectError?>(null)
        private set

    fun onAddressChange(text: String) {
        address = text.firstLine()
        savedState[ADDRESS] = address
        error = null
    }

    fun onKeyChange(text: String) {
        apiKey = text.firstLine()
        error = null
    }

    /** Checks the address and key with Komga, then saves them. Saving opens the libraries. */
    fun connect() {
        if (connecting) return
        val url = when (val parsed = parseServerAddress(address, NetworkSecurityPolicy.getInstance()::isCleartextTrafficPermitted)) {
            is ServerAddress.Valid -> parsed.url
            ServerAddress.Missing -> return fail(ConnectError.NoAddress)
            ServerAddress.NotHttps -> return fail(ConnectError.NotHttps)
            ServerAddress.Invalid -> return fail(ConnectError.BadAddress)
        }
        val key = apiKey.trim()
        // Other characters can't go in a request header.
        if (key.isEmpty() || key.any { it !in '!'..'~' }) return fail(ConnectError.BadKey)

        connecting = true
        error = null
        viewModelScope.launch {
            val server = KomgaServer(url, key)
            error = check(server) ?: save(server)
            if (error == null) apiKey = ""
            connecting = false
        }
    }

    private fun fail(reason: ConnectError) {
        error = reason
    }

    private suspend fun check(server: KomgaServer): ConnectError? = try {
        api.signIn(server)
        null
    } catch (_: KomgaException.NotFound) {
        ConnectError.Komga(KomgaException.UnexpectedAnswer())
    } catch (e: KomgaException) {
        ConnectError.Komga(e)
    }

    private suspend fun save(server: KomgaServer): ConnectError? = try {
        store.save(server)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // The Keystore fails in different ways on different phones.
        ConnectError.NotSaved
    }

    private companion object {
        const val ADDRESS = "address"
    }
}

/** Pasted text can bring more lines along, which a one-line box would hold without showing. */
private fun String.firstLine() = trimStart().lineSequence().first()
