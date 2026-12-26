package org.bluesbird.pixle.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.isSuccess
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private const val TIMEOUT_MS = 20_000L

/** A failed API call. `status` is 0 when no answer arrived; `message` can be shown to the player. */
class ApiError(val status: Int, override val message: String, val code: String? = null) : Exception(message)

/** The app's only network code. Writes are sent once; reads retry when the connection fails. */
class PixleApi(
    engine: HttpClientEngine,
    baseUrl: String,
    appVersion: Int,
    private val sessionCookie: SessionCookieStorage,
) {
    // The API can add fields without breaking installed versions.
    private val json = Json { ignoreUnknownKeys = true }
    private val client = HttpClient(engine) {
        install(HttpCookies) { storage = sessionCookie }
        install(HttpTimeout) {
            requestTimeoutMillis = TIMEOUT_MS
            socketTimeoutMillis = TIMEOUT_MS
        }
        defaultRequest {
            url(baseUrl)
            header("X-Pixle-App-Version", appVersion)
        }
    }
    private val _isOutdated = MutableStateFlow(false)

    /** Whether the server has refused this version of the app as too old. */
    val isOutdated: StateFlow<Boolean> = _isOutdated.asStateFlow()

    /** Creates or reuses the player session. If the server refuses the stored cookie, starts a new one, once. */
    suspend fun startSession(): Session = try {
        post("/api/session")
    } catch (error: ApiError) {
        if (error.code != "session_required") throw error
        sessionCookie.clear()
        post("/api/session")
    }

    suspend fun people(): List<Person> = get("/api/people")

    private suspend inline fun <reified T> get(path: String): T = decode(send(HttpMethod.Get, path, maxTries = 3))

    private suspend inline fun <reified T> post(path: String): T = decode(send(HttpMethod.Post, path, maxTries = 1))

    private suspend fun send(method: HttpMethod, path: String, maxTries: Int): String {
        var tries = 1
        while (true) {
            try {
                val response = client.request(path) { this.method = method }
                val body = response.bodyAsText()
                if (!response.status.isSuccess()) throw apiError(response, body)
                return body
            } catch (_: IOException) {
                if (tries == maxTries) throw ApiError(0, CONNECTION_LOST)
                delay(500L * tries)
                tries++
            }
        }
    }

    private fun apiError(response: HttpResponse, body: String): ApiError {
        val code = try {
            json.decodeFromString<ErrorResponse>(body).code
        } catch (_: SerializationException) {
            null
        }
        if (code == "app_outdated") _isOutdated.value = true
        return ApiError(response.status.value, errorText(response.status.value, code), code)
    }

    private inline fun <reified T> decode(body: String): T = try {
        json.decodeFromString(body)
    } catch (_: SerializationException) {
        throw ApiError(502, UNEXPECTED_DATA)
    }
}
