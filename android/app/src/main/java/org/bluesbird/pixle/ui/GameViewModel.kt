package org.bluesbird.pixle.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.api.Person
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.game.GamePlayer
import org.bluesbird.pixle.game.GameState
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.key

/** Plays one game and holds its guess field: what the Daily and Practice tabs share. */
abstract class GameViewModel(private val api: PixleApi, pendingGuesses: PendingGuessStorage) : ViewModel() {
    protected val player = GamePlayer(api, pendingGuesses)
    private val _people = MutableStateFlow(emptyList<Person>())

    val play: StateFlow<GameState> = player.state
    val people: StateFlow<List<Person>> = _people.asStateFlow()

    /** The text in the guess field. */
    val query = TextFieldState()

    abstract fun load()

    fun guess() = submit { player.guess(query.text.trim().toString()) }

    fun skip() = submit(player::skip)

    fun retry() = submit(player::retry)

    fun clearError() = player.clearError()

    private fun submit(action: suspend () -> Boolean) {
        viewModelScope.launch {
            val succeeded = action()
            if (succeeded) query.clearText()
            onSubmitted(succeeded)
        }
    }

    /** Runs after every guess, skip and retry. If it did not succeed, `play` says why. */
    protected abstract suspend fun onSubmitted(succeeded: Boolean)

    /** Shows the game that `fetchGame` returns, together with the current people. Returns whether it succeeded. */
    protected suspend fun loadGame(notice: String? = null, fetchGame: suspend () -> Game): Boolean {
        val previousKey = play.value.game?.key
        val succeeded = player.load(notice) {
            _people.value = api.people()
            fetchGame()
        }
        if (!succeeded) return false
        if (play.value.game?.key != previousKey) query.clearText()
        play.value.pending?.name?.let(query::setTextAndPlaceCursorAtEnd)
        return true
    }
}
