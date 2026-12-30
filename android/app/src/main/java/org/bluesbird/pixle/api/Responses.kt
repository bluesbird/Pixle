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

/** Who plays after a sign-in comes from `Session`. */
@Serializable
data class SignIn(
    /** Whether the linked identity is new, so that the username was just chosen at random. */
    @SerialName("first_sign_in") val firstSignIn: Boolean,
)

@Serializable
data class Person(val id: String, val name: String)

/** The server sends the target, its portrait and a daily game's score only once the game is finished. */
@Serializable
data class Game(
    /** A daily game's date. For a practice game, only the server's current UTC date. */
    val date: String,
    @SerialName("puzzle_id") val puzzleId: String,
    /** The practice game's ID; null for a daily game. */
    @SerialName("practice_id") val practiceId: String? = null,
    val status: GameStatus,
    @SerialName("guesses_used") val guessesUsed: Int,
    @SerialName("max_guesses") val maxGuesses: Int,
    /** The detail level the player has reached. */
    val level: Level,
    val levels: List<Level>,
    /** A practice game's levels in the pixelated picture style; null for a daily game. */
    @SerialName("pixelated_levels") val pixelatedLevels: List<Level>? = null,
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
data class Leaderboard(
    /** The top 50 by rank, then the player's own row if it ranks below them. */
    val rows: List<LeaderboardRow>,
    /** The signed-in player's rank; null for an anonymous player or without a finished daily game. */
    @SerialName("own_rank") val ownRank: Int?,
)

@Serializable
data class LeaderboardRow(
    val rank: Int,
    val username: String,
    @SerialName("total_score") val totalScore: Int,
    @SerialName("win_streak") val winStreak: Int,
)

@Serializable
data class ErrorResponse(val code: String? = null)
