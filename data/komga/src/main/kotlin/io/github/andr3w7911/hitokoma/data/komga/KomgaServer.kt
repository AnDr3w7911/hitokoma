package io.github.andr3w7911.hitokoma.data.komga

import java.net.URI
import java.net.URISyntaxException

/** A Komga server and the API key to use with it. [url] has no trailing slash. */
data class KomgaServer(val url: String, val apiKey: String) {
    /** Leaves out the key, so it can't end up in a log. */
    override fun toString() = "KomgaServer(url=$url)"
}

sealed interface ServerAddress {
    data class Valid(val url: String) : ServerAddress
    data object Missing : ServerAddress
    data object NotHttps : ServerAddress
    data object Invalid : ServerAddress
}

/** `https://`, however it was typed: `https:`, `https//`, `https;//`, or twice over. */
private val typedScheme = Regex("""^(?:(https?)(?:[:;]?[/\\]+|[:;](?!\d)))+""", RegexOption.IGNORE_CASE)

/**
 * Reads a server address as a person would type or paste it. HTTPS is assumed and required, because every request carries
 * the API key. The one exception is this device itself, for development with `adb reverse`, and only if [allowsHttp] says
 * that Android lets this build use plain HTTP for that host.
 */
fun parseServerAddress(input: String, allowsHttp: (host: String) -> Boolean): ServerAddress {
    // Keyboards add spaces, and copied text can bring invisible characters. An address has neither.
    val typed = input.filterNot { it.isWhitespace() || it.isISOControl() || it.category == CharCategory.FORMAT }
    if (typed.isEmpty()) return ServerAddress.Missing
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

/** Java leaves [URI.host] empty for names with an underscore, which home networks do use. Android doesn't. */
private val underscoreHost = Regex("""([\w-]*[A-Za-z_-][\w-]*(?:\.[\w-]+)*)(?::(\d{1,5}))?""")

private fun URI.hostAndPort(): Pair<String, Int?>? {
    if (userInfo != null) return null
    host?.let { return it.lowercase() to port.takeIf { number -> number != -1 } }
    val match = underscoreHost.matchEntire(rawAuthority.orEmpty())?.takeIf { '_' in it.value } ?: return null
    return match.groupValues[1].lowercase() to match.groupValues[2].toIntOrNull()
}
