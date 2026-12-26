package org.bluesbird.pixle

import io.ktor.client.engine.mock.MockRequestHandleScope

/** One player's daily game. */
class FakeDailyGame(date: String) : FakeGames() {
    private var game = FakeGame()

    /** The date of today's daily puzzle. A new date starts a new game. */
    var date = date
        set(value) {
            field = value
            game = FakeGame()
        }

    override val unknownGame = 409 to "not_todays_puzzle"

    override fun findGame(id: String) = game.takeIf { id == date }

    override fun gameJson(id: String): String {
        val score = if (game.isFinished) ""","score":${game.score}""" else ""
        return game.json(
            """"date":"$date","puzzle_id":"$PUZZLE_ID","mode":"daily"$score""",
            images = PUZZLE_PATH,
        )
    }

    override fun MockRequestHandleScope.answerOther(path: String) = when (path) {
        "/api/puzzles/daily" -> json(gameJson(date))
        "/api/daily-record" -> json(
            if (!game.isFinished) """{"played":0,"won":0,"total_score":0,"win_streak":0}"""
            else """{"played":1,"won":${if (game.isWon) 1 else 0},"total_score":${game.score},"win_streak":0}"""
        )
        else -> error("Unexpected request: $path")
    }
}
