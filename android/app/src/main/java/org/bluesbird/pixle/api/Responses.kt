package org.bluesbird.pixle.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// What the API answers; see backend/app/schemas.py.

@Serializable
data class Session(
    @SerialName("signed_in") val signedIn: Boolean,
    /** The signed-in player's username; null while not signed in. */
    val username: String?,
)

@Serializable
data class Person(val id: String, val name: String)

/** The server sends the target, its portrait and the score only once the game is finished. */
@Serializable
data class Game(
    val date: String,
    val status: GameStatus,
    @SerialName("guesses_used") val guessesUsed: Int,
    @SerialName("max_guesses") val maxGuesses: Int,
    /** The detail level the player has reached. */
    val level: Level,
    val levels: List<Level>,
    val guesses: List<Guess>,
    @SerialName("credits_url") val creditsUrl: String,
    @SerialName("portrait_url") val portraitUrl: String? = null,
    val score: Int? = null,
    @SerialName("target_name") val targetName: String? = null,
)

@Serializable
enum class GameStatus {
    @SerialName("playing") PLAYING,
    @SerialName("won") WON,
    @SerialName("lost") LOST,
}

@Serializable
data class Level(val level: Int, val url: String)

@Serializable
data class Guess(
    val number: Int,
    /** The guessed person's name; null for a skip. */
    val name: String? = null,
    val correct: Boolean,
)

@Serializable
data class DailyRecord(
    val played: Int,
    val won: Int,
    @SerialName("total_score") val totalScore: Int,
    @SerialName("win_streak") val winStreak: Int,
)

@Serializable
data class ErrorResponse(val code: String? = null)
