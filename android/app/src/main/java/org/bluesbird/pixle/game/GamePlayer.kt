package org.bluesbird.pixle.game

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.api.errorText

/** Statuses after which a pending guess can never succeed. */
private val FINAL_FAILURES = setOf(401, 404, 409, 422)

data class GameState(
    val game: Game? = null,
    /** The guess being sent, or one without a final answer that can be retried. */
    val pending: PendingGuess? = null,
    /** Whether a call to the API is running. */
    val isBusy: Boolean = false,
    val error: ApiError? = null,
    val notice: String? = null,
)

/**
 * Plays one game against the API, one call at a time: while a call runs, others are ignored. Every call returns whether
 * it succeeded; if it failed, `state` says why.
 */
class GamePlayer(private val api: PixleApi, private val pendingGuesses: PendingGuessStorage) {
    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state.asStateFlow()

    /**
     * Shows the game that `loadGame` returns. A saved guess is offered for retry if it belongs to that game and the
     * game is not finished; otherwise it is dropped, and `notice` is shown.
     */
    suspend fun load(notice: String? = null, loadGame: suspend () -> Game) = call {
        val game = loadGame()
        val pending = pendingGuesses.load()?.takeIf { it.gameKey == game.key && !game.isFinished }
        if (pending == null) pendingGuesses.clear()
        _state.update {
            it.copy(
                game = game,
                pending = pending,
                notice = if (pending == null) notice
                else "A submission is awaiting confirmation. Retry it safely below.",
            )
        }
    }

    suspend fun guess(name: String): Boolean {
        val game = _state.value.game ?: return false
        return call {
            if (hasGuessed(game.guesses, name)) {
                throw ApiError(409, errorText(409, "already_guessed"), "already_guessed")
            }
            send(game, PendingGuess(game.key, name, newRequestId()))
        }
    }

    suspend fun skip(): Boolean {
        val game = _state.value.game ?: return false
        return call { send(game, PendingGuess(game.key, name = null, newRequestId())) }
    }

    /** Sends the pending guess again with its original request ID. */
    suspend fun retry(): Boolean {
        val game = _state.value.game ?: return false
        val pending = _state.value.pending ?: return false
        return call { send(game, pending) }
    }

    /** Forgets a game that the server no longer knows, and its pending guess. Keeps `error`, which tells the player. */
    suspend fun drop() {
        _state.update { GameState(error = it.error) }
        pendingGuesses.clear()
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private fun newRequestId() = UUID.randomUUID().toString()

    /** Saves the guess, sends it, and drops it once the server has given a final answer. */
    private suspend fun send(game: Game, guess: PendingGuess) {
        pendingGuesses.save(guess)
        _state.update { it.copy(pending = guess) }
        val updatedGame = try {
            if (guess.name == null) api.skip(game, guess.requestId)
            else api.guess(game, guess.name, guess.requestId)
        } catch (error: ApiError) {
            if (error.status in FINAL_FAILURES) {
                pendingGuesses.clear()
                _state.update { it.copy(pending = null) }
            }
            throw error
        }
        pendingGuesses.clear()
        _state.update { it.copy(game = updatedGame, pending = null) }
    }

    private suspend fun call(action: suspend () -> Unit): Boolean {
        if (_state.value.isBusy) return false
        _state.update { it.copy(isBusy = true, error = null, notice = null) }
        try {
            action()
            return true
        } catch (error: ApiError) {
            _state.update { it.copy(error = error) }
            return false
        } finally {
            _state.update { it.copy(isBusy = false) }
        }
    }
}
