package org.bluesbird.pixle

import io.ktor.client.engine.mock.MockRequestHandleScope

/** One player's practice games. */
class FakePractice : FakeGames() {
    /** The server's current UTC date, which every practice game is answered with. */
    var date = "2026-10-28"

    private val games = mutableMapOf<String, FakeGame>()
    private val pixelatedIds = mutableSetOf<String>()
    private var started = 0

    override val unknownGame = 404 to "practice_not_found"

    /** Forgets every practice game, as the server does when it restarts. */
    fun expire() = games.clear()

    override fun findGame(id: String) = games[id]

    override fun gameJson(id: String): String {
        val isPixelated = id in pixelatedIds
        val puzzleId = if (isPixelated) "practice-${id.take(16)}" else PUZZLE_ID
        return games.getValue(id).json(
            """"date":"$date","puzzle_id":"$puzzleId","mode":"practice","practice_id":"$id"""",
            images = if (isPixelated) "/api/practice/$id" else PUZZLE_PATH,
        )
    }

    override fun MockRequestHandleScope.answerOther(path: String) = when (val name = path.substringAfterLast("/")) {
        "pixelated", "mosaic" -> json(gameJson(start(isPixelated = name == "pixelated")))
        in games -> json(gameJson(name))
        else -> error(unknownGame.first, unknownGame.second)
    }

    private fun start(isPixelated: Boolean): String {
        started++
        val id = "$started".padEnd(32, 'a')
        games[id] = FakeGame()
        if (isPixelated) pixelatedIds += id
        return id
    }
}
