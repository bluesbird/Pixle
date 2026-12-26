package org.bluesbird.pixle.api

import io.ktor.http.HttpMethod
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.bluesbird.pixle.ANONYMOUS_SESSION
import org.bluesbird.pixle.FakeServer
import org.bluesbird.pixle.TOKEN
import org.bluesbird.pixle.cookie
import org.bluesbird.pixle.error
import org.bluesbird.pixle.json
import org.bluesbird.pixle.sessionCookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PixleApiTest {
    @Test
    fun `keeps the session cookie across restarts`() = runTest {
        val server = FakeServer(this) { request ->
            if (request.cookie() == null) json(ANONYMOUS_SESSION, setCookie = sessionCookie(TOKEN))
            else json("""{"status":"ready","signed_in":true,"username":"Quiet Otter 42"}""")
        }
        assertEquals(Session(signedIn = false, username = null), server.startApp().startSession())
        assertEquals(Session(signedIn = true, username = "Quiet Otter 42"), server.startApp().startSession())
        assertEquals(listOf(null, "pixle_session=$TOKEN"), server.requests.map { it.cookie() })
    }

    @Test
    fun `replaces a refused session cookie with a new player session`() = runTest {
        val newToken = TOKEN.reversed()
        var issued = TOKEN
        val server = FakeServer(this) { request ->
            when (request.cookie()) {
                null -> json(ANONYMOUS_SESSION, setCookie = sessionCookie(issued))
                "pixle_session=$issued" -> json(ANONYMOUS_SESSION)
                else -> error(401, "session_required")
            }
        }
        val api = server.startApp()
        api.startSession()
        issued = newToken
        api.startSession()
        api.startSession()

        assertEquals(
            listOf(null, "pixle_session=$TOKEN", null, "pixle_session=$newToken"),
            server.requests.map { it.cookie() },
        )
    }

    @Test
    fun `tries a new player session only once`() = runTest {
        val server = FakeServer(this) { error(401, "session_required") }
        val api = server.startApp()

        assertEquals("session_required", failureOf { api.startSession() }.code)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `signs out and deletes the account although the answers are empty`() = runTest {
        val server = FakeServer(this) { json("", 204) }
        val api = server.startApp()
        api.signOut()
        api.deleteAccount()

        assertEquals(listOf("/api/sign-out", "/api/me/delete"), server.requests.map { it.url.encodedPath })
        assertTrue(server.requests.all { it.method == HttpMethod.Post })
    }

    @Test
    fun `sends the app version with every request`() = runTest {
        val server = FakeServer(this) { request ->
            json(if (request.method == HttpMethod.Get) "[]" else ANONYMOUS_SESSION)
        }
        val api = server.startApp()
        api.startSession()
        api.people()

        assertEquals(listOf("7", "7"), server.requests.map { it.headers["X-Pixle-App-Version"] })
    }

    @Test
    fun `ignores fields it does not know`() = runTest {
        val server = FakeServer(this) { json("""[{"id":"adele","name":"Adele","born":1988}]""") }

        assertEquals(listOf(Person("adele", "Adele")), server.startApp().people())
    }

    @Test
    fun `tries a read three times when the connection fails`() = runTest {
        var failures = 2
        val server = FakeServer(this) { if (failures-- > 0) throw IOException("reset") else json("[]") }
        val api = server.startApp()

        assertEquals(emptyList<Person>(), api.people())
        assertEquals(3, server.requests.size)

        failures = 3
        assertConnectionLost(failureOf { api.people() })
        assertEquals(6, server.requests.size)
    }

    @Test
    fun `sends a write only once`() = runTest {
        val server = FakeServer(this) { throw IOException("reset") }
        val api = server.startApp()

        assertConnectionLost(failureOf { api.startSession() })
        assertEquals(1, server.requests.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `gives up on an answer that takes longer than 20 seconds`() = runTest {
        val server = FakeServer(this) { awaitCancellation() }
        val api = server.startApp()

        assertConnectionLost(failureOf { api.startSession() })
        assertEquals(20_000L, currentTime)
    }

    @Test
    fun `does not retry a read that the server answered with an error`() = runTest {
        val server = FakeServer(this) { error(503, "database_unavailable") }
        val api = server.startApp()

        val failure = failureOf { api.people() }
        assertEquals(503, failure.status)
        assertEquals("database_unavailable", failure.code)
        assertTrue(failure.message.contains("temporarily unavailable"))
        assertEquals(1, server.requests.size)
    }

    @Test
    fun `reports answers that do not come from the API`() = runTest {
        var status = 502
        val server = FakeServer(this) { json("<html>Bad gateway</html>", status) }
        val api = server.startApp()

        val badGateway = failureOf { api.people() }
        assertNull(badGateway.code)
        assertTrue(badGateway.message.contains("temporarily unavailable"))

        status = 200
        assertTrue(failureOf { api.people() }.message.contains("unexpected data"))
    }

    @Test
    fun `remembers that the server refused this version`() = runTest {
        var outdated = false
        val server = FakeServer(this) {
            if (outdated) error(426, "app_outdated") else error(503, "database_unavailable")
        }
        val api = server.startApp()
        failureOf { api.people() }
        assertFalse(api.isOutdated.value)

        outdated = true
        failureOf { api.people() }
        assertTrue(api.isOutdated.value)
    }

    private fun assertConnectionLost(failure: ApiError) {
        assertEquals(0, failure.status)
        assertTrue(failure.message.contains("Connection interrupted"))
    }

    private suspend fun failureOf(call: suspend () -> Unit): ApiError {
        try {
            call()
        } catch (error: ApiError) {
            return error
        }
        throw AssertionError("Expected an ApiError")
    }
}
