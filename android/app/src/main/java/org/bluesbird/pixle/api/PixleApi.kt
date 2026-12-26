package org.bluesbird.pixle.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val TIMEOUT_MS = 20_000L

/** A failed API call. `status` is 0 when no answer arrived; `message` can be shown to the player. */
class ApiError(val status: Int, override val message: String, val code: String? = null) : Exception(message)

/** The kinds of practice games, with their names in the API's paths. */
enum class PracticeKind(val path: String) {
    PIXELATED("pixelated"),
    MOSAIC("mosaic"),
}

/** The app's only network code. Writes are sent once; reads retry when the connection fails. */
class PixleApi(
    engine: HttpClientEngine,
    baseUrl: String,
    appVersion: Int,
    private val sessionCookie: SessionCookieStorage,
) {
    // The API can add fields without breaking installed versions.
    private val json = Json { ignoreUnknownKeys = true }

    /** Also loads the images, because those of practice games need the session cookie. */
    val client = HttpClient(engine) {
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

    /** The nonce that `signIn` needs in the ID token. It ties the token to the current session cookie. */
    suspend fun signInNonce(): String = sessionCookie.tokenHash()

    /** Signs in with an ID token from Google. The server replaces the session cookie. */
    suspend fun signIn(idToken: String): SignIn =
        post("/api/sign-in/google/token", buildJsonObject { put("id_token", idToken) })

    suspend fun signOut() {
        send(HttpMethod.Post, "/api/sign-out", maxTries = 1)
    }

    suspend fun changeUsername(username: String): Session =
        post("/api/me/username", buildJsonObject { put("username", username) })

    suspend fun deleteAccount() {
        send(HttpMethod.Post, "/api/me/delete", maxTries = 1)
    }

    suspend fun people(): List<Person> = get("/api/people")

    suspend fun dailyGame(): Game = get("/api/puzzles/daily")

    suspend fun dailyRecord(): DailyRecord = get("/api/daily-record")

    suspend fun practiceGame(practiceId: String): Game = get("/api/practice/$practiceId")

    suspend fun startPractice(kind: PracticeKind): Game = post("/api/practice/${kind.path}")

    suspend fun leaderboard(): Leaderboard = get("/api/leaderboard")

    suspend fun guess(game: Game, name: String, requestId: String): Game =
        post("${gamePath(game)}/guesses", buildJsonObject {
            put("guess", name)
            put("request_id", requestId)
        })

    suspend fun skip(game: Game, requestId: String): Game =
        post("${gamePath(game)}/skip", buildJsonObject { put("request_id", requestId) })

    private fun gamePath(game: Game) =
        if (game.practiceId == null) "/api/puzzles/${game.date}" else "/api/practice/${game.practiceId}"

    private suspend inline fun <reified T> get(path: String): T = decode(send(HttpMethod.Get, path, maxTries = 3))

    private suspend inline fun <reified T> post(path: String, input: JsonObject? = null): T =
        decode(send(HttpMethod.Post, path, maxTries = 1, input))

    private suspend fun send(method: HttpMethod, path: String, maxTries: Int, input: JsonObject? = null): String {
        var tries = 1
        while (true) {
            try {
                val response = client.request(path) {
                    this.method = method
                    if (input != null) setBody(TextContent(input.toString(), ContentType.Application.Json))
                }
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
