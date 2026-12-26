package org.bluesbird.pixle

import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.content.TextContent
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val SIGN_IN_PATH = "/api/sign-in/google/token"
private const val SIGN_OUT_PATH = "/api/sign-out"
private const val RENAME_PATH = "/api/me/username"
private const val DELETE_PATH = "/api/me/delete"
private val ACCOUNT_PATHS = setOf(SIGN_IN_PATH, SIGN_OUT_PATH, RENAME_PATH, DELETE_PATH)

/** The ID token Google issues for one of its accounts. */
fun fakeIdToken(googleAccount: String, nonce: String) = "$googleAccount $nonce"

/** Several players with their games, and the player sessions that decide who a request plays as. */
class FakePlayers {
    /** Whether the connection fails before a request reaches the server. */
    var isOffline = false

    /** Whether guesses, sign-ins, sign-outs and account changes reach the server, but its answers get lost. */
    var losesAnswers = false

    /** The status and code of the error that answers every sign-in, sign-out and account change. */
    var refusal: Pair<Int, String>? = null

    /** How long a guess is on its way to the server. */
    var guessDelayMs = 0L

    private val playerSessions = mutableMapOf<String, FakePlayerSession>()
    private val playersByGoogleAccount = mutableMapOf<String, FakePlayer>()
    private var tokens = 0

    suspend fun answer(scope: MockRequestHandleScope, request: HttpRequestData): HttpResponseData = with(scope) {
        if (isOffline) throw IOException("offline")
        val path = request.url.encodedPath
        if (path.endsWith("/guesses")) delay(guessDelayMs)

        val token = request.cookie()?.removePrefix("pixle_session=")
        if (path == "/api/session" && token == null) {
            return json(ANONYMOUS_SESSION, setCookie = sessionCookie(save(FakePlayerSession())))
        }
        val session = playerSessions[token] ?: return error(401, "session_required")
        val answer = when {
            path == "/api/session" -> json(sessionJson(session))
            path in ACCOUNT_PATHS -> refusal?.let { error(it.first, it.second) } ?: answerAccount(request, session)
            path.startsWith("/api/practice/") -> session.player.practice.answer(scope, request)
            else -> session.player.daily.answer(scope, request)
        }
        if (losesAnswers && (path in ACCOUNT_PATHS || path.endsWith("/guesses"))) throw IOException("reset")
        return answer
    }

    private fun MockRequestHandleScope.answerAccount(
        request: HttpRequestData,
        session: FakePlayerSession,
    ): HttpResponseData {
        when (request.url.encodedPath) {
            SIGN_IN_PATH -> return signIn(request, session)
            RENAME_PATH -> {
                val username = request.input("username")
                if (username.length < 3) return error(422, "username_invalid")
                session.player.username = username
                return json(sessionJson(session))
            }
            DELETE_PATH -> playersByGoogleAccount.values.remove(session.player)
        }
        session.signedIn = null
        return json("", 204)
    }

    private fun MockRequestHandleScope.signIn(request: HttpRequestData, session: FakePlayerSession): HttpResponseData {
        val oldToken = playerSessions.entries.first { it.value === session }.key
        val (googleAccount, nonce) = request.input("id_token").split(" ")
        if (nonce != sha256(oldToken)) return error(400, "sign_in_failed")

        val known = playersByGoogleAccount[googleAccount]
        if (known == null) {
            session.anonymous.username = "Quiet Otter 42"
            playersByGoogleAccount[googleAccount] = session.anonymous
            session.signedIn = session.anonymous
            session.anonymous = FakePlayer()
        } else {
            session.signedIn = known
        }
        playerSessions.remove(oldToken)
        val body = sessionJson(session).dropLast(1) + ""","first_sign_in":${known == null}}"""
        return json(body, setCookie = sessionCookie(save(session)))
    }

    /** Saves the player session under a new token. The first one is `TOKEN`. */
    private fun save(session: FakePlayerSession): String {
        val token = ('A' + tokens++) + TOKEN.drop(1)
        playerSessions[token] = session
        return token
    }

    private fun sessionJson(session: FakePlayerSession): String {
        val username = session.signedIn?.username ?: return ANONYMOUS_SESSION
        return """{"status":"ready","signed_in":true,"username":"$username"}"""
    }
}

private class FakePlayer {
    val daily = FakeDailyGame("2026-10-28")
    val practice = FakePractice()
    var username: String? = null
}

private class FakePlayerSession {
    var anonymous = FakePlayer()
    var signedIn: FakePlayer? = null
    val player get() = signedIn ?: anonymous
}

private fun HttpRequestData.input(name: String) =
    Json.parseToJsonElement((body as TextContent).text).jsonObject.getValue(name).jsonPrimitive.content

private fun sha256(value: String) =
    MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
