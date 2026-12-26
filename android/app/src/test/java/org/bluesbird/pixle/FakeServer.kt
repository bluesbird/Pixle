package org.bluesbird.pixle

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.api.SessionCookieStorage

const val TOKEN = "Ab3-_56789012345678901234567890123456789012"
const val ANONYMOUS_SESSION = """{"status":"ready","signed_in":false,"username":null}"""
private const val BASE_URL = "http://localhost:5173"

/** Answers the app's requests with `handler` and remembers them. */
class FakeServer(
    scope: TestScope,
    handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
) {
    /** Every request, also those that `handler` fails; the engine's own history leaves them out. */
    val requests = mutableListOf<HttpRequestData>()

    /** What the app has saved for its player session. */
    val sessionStore = InMemoryDataStore()
    private val engine = MockEngine(MockEngineConfig().apply {
        dispatcher = StandardTestDispatcher(scope.testScheduler)
        addHandler { request ->
            requests += request
            handler(request)
        }
    })

    /** Starts the app, or starts it again with the cookie it stored before. */
    fun startApp() = PixleApi(engine, BASE_URL, appVersion = 7, SessionCookieStorage(sessionStore, BASE_URL))
}

class InMemoryDataStore : DataStore<Preferences> {
    override val data = MutableStateFlow(emptyPreferences())

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences) =
        transform(data.value).also { data.value = it }
}

fun MockRequestHandleScope.json(body: String, status: Int = 200, setCookie: String? = null) = respond(
    body, HttpStatusCode.fromValue(status),
    if (setCookie == null) headersOf() else headersOf(HttpHeaders.SetCookie, setCookie),
)

fun MockRequestHandleScope.error(status: Int, code: String) = json("""{"detail":"Details","code":"$code"}""", status)

fun sessionCookie(token: String) = "pixle_session=$token; HttpOnly; Max-Age=31536000; Path=/api; SameSite=lax"

fun HttpRequestData.cookie() = headers[HttpHeaders.Cookie]
