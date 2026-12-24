package io.github.andr3w7911.hitokoma.ui.connect

import android.os.Build
import android.security.NetworkSecurityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaLogin
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import io.github.andr3w7911.hitokoma.data.komga.ServerAddress
import io.github.andr3w7911.hitokoma.data.komga.parseServerAddress
import io.github.andr3w7911.hitokoma.data.local.ServerStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ConnectError {
    data object NoAddress : ConnectError
    data object BadAddress : ConnectError
    data object NotHttps : ConnectError
    data object NoLogin : ConnectError
    data object BadKey : ConnectError
    data object KeysNotAllowed : ConnectError
    data object KomgaTooOld : ConnectError
    data object NotSaved : ConnectError

    /** The address has a path, and what answered there isn't Komga's API. */
    data object WrongPath : ConnectError

    data class Komga(val error: KomgaException) : ConnectError
}

class ConnectViewModel(
    private val api: KomgaApi,
    private val store: ServerStore,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    // The address, email and way to sign in outlive the app being closed in the background, while the user is in the
    // browser or their password manager. The password and key mustn't.
    var address by mutableStateOf(savedState[ADDRESS] ?: "")
        private set

    /** True to sign in with a key the user made, false to have the app make one with their email and password. */
    var usesOwnKey by mutableStateOf(savedState[USES_OWN_KEY] ?: false)
        private set
    var email by mutableStateOf(savedState[EMAIL] ?: "")
        private set
    var password by mutableStateOf("")
        private set
    var apiKey by mutableStateOf("")
        private set
    var connecting by mutableStateOf(false)
        private set
    var error by mutableStateOf<ConnectError?>(null)
        private set

    /** How often the user tried to sign in. It tells an [error] from the same one before it. */
    var tries by mutableIntStateOf(0)
        private set

    fun onAddressChange(text: String) {
        address = text.firstLine()
        savedState[ADDRESS] = address
        error = null
    }

    fun onEmailChange(text: String) {
        email = text.firstLine()
        savedState[EMAIL] = email
        error = null
    }

    fun onPasswordChange(text: String) {
        password = text.trimStart('\n', '\r').lineSequence().first() // It may start or end with a space.
        error = null
    }

    fun onKeyChange(text: String) {
        apiKey = text.firstLine()
        error = null
    }

    fun switchMethod() {
        if (connecting) return
        usesOwnKey = !usesOwnKey
        savedState[USES_OWN_KEY] = usesOwnKey
        forgetSecrets()
        error = null
    }

    /** Signs in to Komga and saves the address and API key. Saving opens the libraries. */
    fun connect() {
        if (connecting) return
        tries++
        val url = when (val parsed = parseServerAddress(address, NetworkSecurityPolicy.getInstance()::isCleartextTrafficPermitted)) {
            is ServerAddress.Valid -> parsed.url
            ServerAddress.Missing -> return fail(ConnectError.NoAddress)
            ServerAddress.NotHttps -> return fail(ConnectError.NotHttps)
            ServerAddress.Invalid -> return fail(ConnectError.BadAddress)
        }
        if (usesOwnKey) {
            val key = apiKey.trim()
            // Other characters can't go in a request header.
            if (key.isEmpty() || key.any { it !in '!'..'~' }) return fail(ConnectError.BadKey)
            val server = KomgaServer(url, key)
            connect(url) { check(server) ?: save(server) }
        } else {
            // Copied text can bring invisible characters. A password could have them, but not an email address.
            val address = email.filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }.trim()
            val login = KomgaLogin(address, password)
            if (login.email.isEmpty() || login.password.isEmpty()) return fail(ConnectError.NoLogin)
            connect(url) { makeKey(url, login) }
        }
    }

    private fun connect(url: String, signIn: suspend () -> ConnectError?) {
        connecting = true
        error = null
        viewModelScope.launch {
            val problem = signIn()
            // Komga's own web page answers at an address that was copied from the browser.
            val notKomga = (problem as? ConnectError.Komga)?.error is KomgaException.UnexpectedAnswer
            error = if (notKomga && '/' in url.substringAfter("://")) ConnectError.WrongPath else problem
            if (error == null) forgetSecrets()
            connecting = false
        }
    }

    private fun fail(reason: ConnectError) {
        error = reason
    }

    private fun forgetSecrets() {
        password = ""
        apiKey = ""
    }

    /**
     * Once started, this waits for Komga's answer even if the app is closed. Otherwise a key nobody has could stay
     * behind in Komga. The key is only saved if the app is still open by then: the user may have signed in again, or
     * out, meanwhile.
     */
    private suspend fun makeKey(url: String, login: KomgaLogin): ConnectError? {
        val screen = currentCoroutineContext().job
        return withContext(NonCancellable) {
            val server = try {
                api.createKey(url, login, name = "Hitokoma on ${Build.MODEL}")
            } catch (_: KomgaException.NotAllowed) {
                return@withContext ConnectError.KeysNotAllowed
            } catch (_: KomgaException.NotFound) {
                return@withContext ConnectError.Komga(KomgaException.UnexpectedAnswer())
            } catch (e: KomgaException) {
                return@withContext ConnectError.Komga(e)
            }
            val refusal = check(server)
            val problem = when {
                (refusal as? ConnectError.Komga)?.error is KomgaException.KeyRejected -> ConnectError.KomgaTooOld
                refusal != null -> refusal
                screen.isActive -> save(server)
                else -> ConnectError.NotSaved
            }
            if (problem != null) {
                try {
                    api.removeKey(server, login)
                } catch (_: KomgaException) {
                    // It stays in Komga's list, but nobody has it.
                }
            }
            problem
        }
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
        const val EMAIL = "email"
        const val USES_OWN_KEY = "uses_own_key"
    }
}

/** Pasted text can bring more lines along, which a one-line box would hold without showing. */
private fun String.firstLine() = trimStart().lineSequence().first()
