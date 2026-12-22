package io.github.andr3w7911.hitokoma.data.komga

import java.net.IDN
import java.net.URI
import java.net.URISyntaxException
import java.text.Normalizer

/**
 * A Komga server and the API key to use with it. [url] has no trailing slash. [keyId] is Komga's ID for the key if the app
 * made it, and null if the user did.
 */
data class KomgaServer(val url: String, val apiKey: String, val keyId: String? = null) {
    /** Leaves out the key, so it can't end up in a log. */
    override fun toString() = "KomgaServer(url=$url)"
}

/**
 * What the user signs in to Komga's own web page with. The app only uses it to make an API key, and never saves it.
 *
 * Not a data class, because its text would show the password.
 */
class KomgaLogin(val email: String, val password: String)

sealed interface ServerAddress {
    data class Valid(val url: String) : ServerAddress
    data object Missing : ServerAddress
    data object NotHttps : ServerAddress
    data object Invalid : ServerAddress
}

private const val MAX_ADDRESS_LENGTH = 2_000

/** `https://`, however it was typed: `https:`, `https//`, `https;//`, or twice over. */
private val typedScheme = Regex("""^(?:(https?)(?:[:;]?[/\\]+|[:;](?!\d)))+""", RegexOption.IGNORE_CASE)

/**
 * Reads a server address as a person would type or paste it. HTTPS is assumed and required, because every request carries
 * the API key, or the password when signing in. The one exception is this device itself, for development with
 * `adb reverse`, and only if [allowsHttp] says that Android lets this build use plain HTTP for that host.
 */
fun parseServerAddress(input: String, allowsHttp: (host: String) -> Boolean): ServerAddress {
    // Keyboards add spaces, and copied text can bring invisible characters. An address has neither.
    val typed = input.filterNot { it.isWhitespace() || it.isISOControl() || it.category == CharCategory.FORMAT }
    if (typed.isEmpty()) return ServerAddress.Missing
    if (typed.length > MAX_ADDRESS_LENGTH) return ServerAddress.Invalid // Matching a long text would freeze the app.
    val text = typed.replace(typedScheme) { "${it.groupValues[1].lowercase()}://" }
    val uri = try {
        URI(if ("://" in text) text else "https://$text")
    } catch (_: URISyntaxException) {
        return ServerAddress.Invalid
    }
    val (host, portNumber) = uri.hostAndPort() ?: return ServerAddress.Invalid
    val scheme = uri.scheme?.lowercase() ?: return ServerAddress.Invalid
    if (portNumber != null && portNumber !in 1..65_535 || !host.canBeLookedUp()) return ServerAddress.Invalid
    when (scheme) {
        "https" -> Unit
        "http" -> if (host !in setOf("localhost", "127.0.0.1") || !allowsHttp(host)) return ServerAddress.NotHttps
        else -> return ServerAddress.Invalid
    }
    val port = portNumber?.let { ":$it" }.orEmpty()
    return ServerAddress.Valid("$scheme://$host$port${uri.rawPath.orEmpty().trimEnd('/')}")
}

/** [URI] allows names that are too long and IPv6 addresses with a network interface. OkHttp throws on both. */
private fun String.canBeLookedUp() =
    '%' !in this && length <= 253 && (startsWith('[') || removeSuffix(".").split('.').all { it.length in 1..63 })

/**
 * [URI.host] is empty for names with other than English letters, and in Java, but not on Android, for names with an
 * underscore, which home networks do use.
 */
private val otherHost = Regex("""([\w\P{ASCII}-]*[A-Za-z_\P{ASCII}-][\w\P{ASCII}-]*(?:\.[\w\P{ASCII}-]+)*)(?::(\d{1,5}))?""")

private fun URI.hostAndPort(): Pair<String, Int?>? {
    if (userInfo != null) return null
    host?.let { return it.lowercase() to port.takeIf { number -> number != -1 } }
    val match = otherHost.matchEntire(rawAuthority.orEmpty()) ?: return null
    val name = Normalizer.normalize(match.groupValues[1], Normalizer.Form.NFC).lowercase()
    val port = match.groupValues[2].toIntOrNull()
    if (name.all { it <= '~' }) return if ('_' in name) name to port else null
    // DNS only knows English letters, so "münchen.de" is looked up as "xn--mnchen-3ya.de".
    val ascii = try {
        IDN.toASCII(name)
    } catch (_: IllegalArgumentException) {
        return null
    }
    // Java follows old rules, which turn some names into another site's: "straße.de" into "strasse.de", and "℀" into "a/c".
    // The API key and password mustn't go there.
    return if (IDN.toUnicode(ascii) == name) ascii to port else null
}
