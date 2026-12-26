package org.bluesbird.pixle

import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.content.TextContent
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private const val PUZZLE = "/puzzles/bbde88819742bd384112a358"
private const val TARGET = "Albert Einstein"

/** One player's daily game with the guess rules the server applies. The target is Albert Einstein. */
class FakeDailyGame(date: String) {
    /** The date of today's daily puzzle. A new date starts a new game. */
    var date = date
        set(value) {
            field = value
            guesses.clear()
        }

    /** The names of everyone who can be guessed. */
    var catalogue = listOf("Adele", "Albert Einstein", "Beyoncé", "Rihanna", "Taylor Swift", "Tom Hanks")

    /** Whether the connection fails before a guess or skip reaches the server. */
    var isOffline = false

    /** Whether the server records the next guess or skip, but its answer gets lost. */
    var losesNextAnswer = false

    /** The request ID of every guess and skip that reached the server. */
    val requestIds = mutableListOf<String>()

    /** The recorded guesses by request ID; a skip has no name. */
    val guesses = linkedMapOf<String, String?>()

    fun answer(scope: MockRequestHandleScope, request: HttpRequestData): HttpResponseData = with(scope) {
        if (isOffline) throw IOException("offline")
        when (val path = request.url.encodedPath) {
            "/api/people" -> json(catalogue.joinToString(",", "[", "]") { """{"id":"${it.hashCode()}","name":"$it"}""" })
            "/api/puzzles/daily" -> json(game())
            "/api/daily-record" -> json(
                if (status() == "playing") """{"played":0,"won":0,"total_score":0,"win_streak":0}"""
                else """{"played":1,"won":${if (isWon()) 1 else 0},"total_score":${score()},"win_streak":0}"""
            )
            else -> {
                val input = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
                val refusal = record(
                    path.split("/")[3],
                    input["guess"]?.jsonPrimitive?.content,
                    input.getValue("request_id").jsonPrimitive.content,
                )
                if (losesNextAnswer) {
                    losesNextAnswer = false
                    throw IOException("reset")
                }
                if (refusal == null) json(game()) else error(refusal.first, refusal.second)
            }
        }
    }

    /** Records a guess, or returns the status and code of the error the server would send. */
    private fun record(puzzleDate: String, name: String?, requestId: String): Pair<Int, String>? {
        requestIds += requestId
        when {
            puzzleDate != date -> return 409 to "not_todays_puzzle"
            name != null && name !in catalogue -> return 422 to "unknown_person"
            requestId in guesses -> return null
            status() != "playing" -> return 409 to "game_finished"
            name != null && name in guesses.values -> return 409 to "already_guessed"
        }
        guesses[requestId] = name
        return null
    }

    private fun isWon() = TARGET in guesses.values

    private fun status() = if (isWon()) "won" else if (guesses.size == 5) "lost" else "playing"

    private fun score() = if (isWon()) (6 - guesses.size) * 100 else 0

    private fun game(): String {
        val level = if (status() == "playing") guesses.size + 1 else guesses.size
        val names = guesses.values.withIndex().joinToString(",") { (index, name) ->
            if (name == null) """{"number":${index + 1},"skipped":true,"correct":false}"""
            else """{"number":${index + 1},"skipped":false,"name":"$name","correct":${name == TARGET}}"""
        }
        val result = if (status() == "playing") "" else
            ""","score":${score()},"target_name":"$TARGET","portrait_url":"/api/people/albert-einstein/portrait""""
        return """{"date":"$date","puzzle_id":"bbde88819742bd384112a358","mode":"daily","status":"${status()}",
            "guesses_used":${guesses.size},"max_guesses":5,"level":${levelJson(level)},
            "levels":[${(1..5).joinToString(",", transform = ::levelJson)}],"guesses":[$names],
            "credits_url":"$PUZZLE/credits.md"$result}"""
    }

    private fun levelJson(level: Int) =
        """{"level":$level,"grid":8,"width":768,"height":768,"url":"$PUZZLE/level-0$level.jpg"}"""
}
