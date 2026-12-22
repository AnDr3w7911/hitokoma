package io.github.andr3w7911.hitokoma.data.komga

import java.io.IOException

/** Everything that can go wrong with a request to Komga. */
sealed class KomgaException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No answer: no network, wrong address, a timeout or a certificate problem. */
    class Unreachable(cause: IOException) : KomgaException("Can't reach the server", cause)

    /** The server is on the local network, which this app isn't allowed to use yet. */
    class LocalNetworkBlocked(cause: LocalNetworkException) : KomgaException("Not allowed to use the local network", cause)

    /** The server doesn't accept the API key. */
    class KeyRejected : KomgaException("The server rejected the API key")

    /** The server doesn't accept the email or password. */
    class LoginRejected : KomgaException("The server rejected the email or password")

    /** The key or login works, but its user isn't allowed to do this. */
    class NotAllowed : KomgaException("The user isn't allowed to do this")

    /** The library, series or book isn't there any more. */
    class NotFound : KomgaException("Not found")

    /** Something answered, but not the way Komga does. */
    class UnexpectedAnswer(cause: Throwable? = null) : KomgaException("The answer isn't from Komga", cause)

    class ServerError(val status: Int) : KomgaException("The server failed with status $status")
}

/** For the HTTP engine to throw when a request failed because Android keeps the app off the local network. */
class LocalNetworkException(cause: IOException) : IOException(cause)
