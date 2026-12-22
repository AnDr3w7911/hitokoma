package io.github.andr3w7911.hitokoma.data.komga

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.http.HttpHeaders
import io.ktor.http.Url

internal const val API_KEY_HEADER = "X-API-Key"

/**
 * The HTTP client for both the API and page images. It adds the API key to requests for the current [server], and to
 * nothing else.
 *
 * Requests that don't say what they accept are for images. They have to ask for one: when "anything" is accepted, Komga
 * sends the pages of a PDF book as PDF files.
 */
fun komgaHttpClient(engine: HttpClientEngine, server: () -> KomgaServer?): HttpClient = HttpClient(engine) {
    // Komga's API never redirects. Following one could send the key or password to another host.
    followRedirects = false
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        socketTimeoutMillis = 30_000
    }
    install(
        createClientPlugin("KomgaApiKey") {
            onRequest { request, _ ->
                val current = server()
                if (current != null && API_KEY_HEADER !in request.headers && request.url.build().isOn(current)) {
                    request.headers.append(API_KEY_HEADER, current.apiKey)
                }
                if (HttpHeaders.Accept !in request.headers) request.headers.append(HttpHeaders.Accept, "image/*")
            }
        },
    )
}

private fun Url.isOn(server: KomgaServer): Boolean {
    val base = Url(server.url)
    return protocol == base.protocol && host == base.host && port == base.port &&
        encodedPath.startsWith("${base.encodedPath.trimEnd('/')}/")
}
