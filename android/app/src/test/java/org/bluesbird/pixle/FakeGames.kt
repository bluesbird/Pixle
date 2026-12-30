package org.bluesbird.pixle

import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.content.TextContent
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

const val PUZZLE_ID = "bbde88819742bd384112a358"
const val PUZZLE_PATH = "/puzzles/$PUZZLE_ID"
private const val TARGET = "Albert Einstein"

/** What the fake daily and practice games share: the catalogue, the connection, and how guesses are answered. */
abstract class FakeGames {
    /** The names of everyone who can be guessed. */
    var catalogue = listOf("Adele", "Albert Einstein", "Beyoncé", "Rihanna", "Taylor Swift", "Tom Hanks")

    /** Whether the connection fails before a guess or skip reaches the server. */
    var isOffline = false

    /** Whether the server records the next guess or skip, but its answer gets lost. */
    var losesNextAnswer = false

    /** The request ID of every guess and skip that reached the server. */
    val requestIds = mutableListOf<String>()

    fun answer(scope: MockRequestHandleScope, request: HttpRequestData): HttpResponseData = with(scope) {
        if (isOffline) throw IOException("offline")
        val path = request.url.encodedPath
        when {
            path == "/api/people" ->
                json(catalogue.joinToString(",", "[", "]") { """{"id":"${it.hashCode()}","name":"$it"}""" })
            path.endsWith("/guesses") || path.endsWith("/skip") -> {
                val id = path.split("/")[3]
                val input = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                val refusal = record(
                    id,
                    input["guess"]?.jsonPrimitive?.content,
                    input.getValue("request_id").jsonPrimitive.content,
                )
                if (losesNextAnswer) {
                    losesNextAnswer = false
                    throw IOException("reset")
                }
                if (refusal == null) json(gameJson(id)) else error(refusal.first, refusal.second)
            }
            else -> answerOther(path)
        }
    }

    /** Records a guess, or returns the status and code of the error the server would send. */
    private fun record(id: String, name: String?, requestId: String): Pair<Int, String>? {
        requestIds += requestId
        val game = findGame(id) ?: return unknownGame
        if (name != null && name !in catalogue) return 422 to "unknown_person"
        return game.record(name, requestId)
    }

    /** The game that the path of a guess names, unless it takes no more guesses. */
    protected abstract fun findGame(id: String): FakeGame?

    /** The status and code of the error for a game that `findGame` does not find. */
    protected abstract val unknownGame: Pair<Int, String>

    protected abstract fun gameJson(id: String): String

    protected abstract fun MockRequestHandleScope.answerOther(path: String): HttpResponseData
}

/** `images` is the path of the level's image. */
fun levelJson(level: Int, images: String) =
    """{"level":$level,"grid":8,"width":768,"height":768,"url":"$images/level-0$level.jpg"}"""

/** One game with the guess rules the server applies. The target is Albert Einstein. */
class FakeGame {
    /** The recorded guesses by request ID; a skip has no name. */
    private val guesses = linkedMapOf<String, String?>()

    val isWon get() = TARGET in guesses.values
    val isFinished get() = isWon || guesses.size == 5
    val score get() = if (isWon) (6 - guesses.size) * 100 else 0

    /** Records a guess, or returns the status and code of the error the server would send. */
    fun record(name: String?, requestId: String): Pair<Int, String>? {
        when {
            requestId in guesses -> return null
            isFinished -> return 409 to "game_finished"
            name != null && name in guesses.values -> return 409 to "already_guessed"
        }
        guesses[requestId] = name
        return null
    }

    /** `identity` holds the fields that say which game this is; `images` is the path of its levels. */
    fun json(identity: String, images: String): String {
        val status = if (isWon) "won" else if (isFinished) "lost" else "playing"
        val level = if (isFinished) guesses.size else guesses.size + 1
        val names = guesses.values.withIndex().joinToString(",") { (index, name) ->
            if (name == null) """{"number":${index + 1},"skipped":true,"correct":false}"""
            else """{"number":${index + 1},"skipped":false,"name":"$name","correct":${name == TARGET}}"""
        }
        val result = if (!isFinished) "" else
            ""","target_name":"$TARGET","portrait_url":"/api/people/albert-einstein/portrait""""
        return """{$identity,"status":"$status","guesses_used":${guesses.size},"max_guesses":5,
            "level":${levelJson(level, images)},"levels":[${(1..5).joinToString(",") { levelJson(it, images) }}],
            "guesses":[$names],"credits_url":"$PUZZLE_PATH/credits.md"$result}"""
    }
}
