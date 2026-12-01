// AccountHttp.kt

package com.mochyy.mochymusic.importer.account

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

internal object AccountHttp {

    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client by lazy {
        HttpClient(OkHttp) {
            // OkHttp's default is five requests per host: 15 library pages then run in three waves,
            // which is most of a refresh's seconds. Apple's own client caps at six; the sync's own
            // gates (8 for song pages, 6 for playlists) are what decide the real number, so the
            // dispatcher is raised above them and left to do as it is told.
            engine {
                config {
                    dispatcher(
                        okhttp3.Dispatcher().apply {
                            maxRequests = 64
                            maxRequestsPerHost = 20
                        },
                    )
                }
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                requestTimeoutMillis = 30_000
                socketTimeoutMillis = 30_000
            }
            expectSuccess = false
        }
    }

    class Response(val status: Int, val body: String, val retryAfterSeconds: Long?)

    suspend fun get(url: String, headers: Map<String, String>, service: String): Response =
        send("GET", url, headers, null, service)

    suspend fun post(url: String, headers: Map<String, String>, body: String, service: String): Response =
        send("POST", url, headers, body, service)

    /**
     * Any verb, for Apple's write calls: a rating is a `PUT`, a cleared rating a `DELETE`.
     *
     * Same client, same timeouts and the same one exception as the reads, so a write is never a
     * second transport that drifts from them.
     */
    suspend fun send(
        verb: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        service: String,
    ): Response = try {
        val response = client.request(url) {
            method = HttpMethod.parse(verb)
            headers.forEach { (name, value) -> header(name, value) }
            if (body != null) setBody(TextContent(body, ContentType.Application.Json))
        }
        Response(response.status.value, response.bodyAsText(), response.headers["Retry-After"]?.trim()?.toLongOrNull())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw AccountImportException("Couldn't reach $service. Check your connection.")
    }

    fun parse(body: String): JsonObject? = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()

    /**
     * A library read: waits out rate limits, and turns failures into messages a user can act on.
     * Returns null for a 404 when [notFoundAsNull], which some services use for an empty list.
     */
    suspend fun getJson(
        url: String,
        headers: Map<String, String>,
        service: String,
        notFoundAsNull: Boolean = false,
    ): JsonObject? {
        repeat(MAX_ATTEMPTS) { attempt ->
            val response = get(url, headers, service)
            when {
                response.status in 200..299 ->
                    return parse(response.body) ?: throw AccountImportException("$service sent something we couldn't read.")
                response.status == 429 || response.status == 502 || response.status == 503 -> {
                    val waitSeconds = (response.retryAfterSeconds ?: (2L shl attempt)).coerceIn(1, 30)
                    delay(waitSeconds * 1000)
                }
                response.status == 401 ->
                    throw AccountImportException("$service signed you out. Sign in again.", signedOut = true)
                response.status == 404 && notFoundAsNull -> return null
                response.status == 403 ->
                    throw AccountImportException("$service won't share this one (403).")
                else -> throw AccountImportException("$service answered with an error (${response.status}).")
            }
        }
        throw AccountImportException("$service is busy right now. Try again in a minute.")
    }

    private const val MAX_ATTEMPTS = 5
}
