package org.bluesbird.pixle

import io.ktor.client.engine.mock.MockRequestHandleScope

/** One player's practice games. */
class FakePractice : FakeGames() {
    /** The server's current UTC date, which every practice game is answered with. */
    var date = "2026-10-28"

    private val games = mutableMapOf<String, FakeGame>()
    private var started = 0

    override val unknownGame = 404 to "practice_not_found"

    /** Forgets every practice game, as the server does when it restarts. */
    fun expire() = games.clear()

    override fun findGame(id: String) = games[id]

    override fun gameJson(id: String): String {
        val pixelatedLevels = (1..5).joinToString(",") { levelJson(it, "/api/practice/$id") }
        return games.getValue(id).json(
            """"date":"$date","puzzle_id":"$PUZZLE_ID","mode":"practice","practice_id":"$id",
                "pixelated_levels":[$pixelatedLevels]""",
            images = PUZZLE_PATH,
        )
    }

    override fun MockRequestHandleScope.answerOther(path: String) = when (val name = path.substringAfterLast("/")) {
        "mosaic" -> json(gameJson(start()))
        in games -> json(gameJson(name))
        else -> error(unknownGame.first, unknownGame.second)
    }

    private fun start(): String {
        started++
        val id = "$started".padEnd(32, 'a')
        games[id] = FakeGame()
        return id
    }
}
