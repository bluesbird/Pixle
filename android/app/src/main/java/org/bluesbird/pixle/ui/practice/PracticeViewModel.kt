package org.bluesbird.pixle.ui.practice

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.Game
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.api.PracticeKind
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PracticeGameStorage
import org.bluesbird.pixle.game.key
import org.bluesbird.pixle.ui.GameViewModel

/** Plays practice games, one after the other. The server forgets them after a day and whenever it restarts. */
class PracticeViewModel(
    private val api: PixleApi,
    pendingGuesses: PendingGuessStorage,
    private val savedGame: PracticeGameStorage,
) : GameViewModel(api, pendingGuesses) {
    private val _isChoosing = MutableStateFlow(false)

    /** Whether no practice game is running, so that the player has to choose a kind. */
    val isChoosing: StateFlow<Boolean> = _isChoosing.asStateFlow()

    init {
        load()
    }

    override fun load() {
        viewModelScope.launch {
            val practiceId = savedGame.load()
            if (practiceId == null) _isChoosing.value = true
            else showGame { api.practiceGame(practiceId) }
        }
    }

    /** Starts a new practice game. The running one stays if that fails. */
    fun start(kind: PracticeKind) {
        viewModelScope.launch {
            showGame { api.startPractice(kind).also { savedGame.save(it.key) } }
        }
    }

    override suspend fun onSubmitted(succeeded: Boolean) = leaveExpiredGame()

    private suspend fun showGame(fetchGame: suspend () -> Game) {
        if (loadGame(fetchGame = fetchGame)) _isChoosing.value = false else leaveExpiredGame()
    }

    private suspend fun leaveExpiredGame() {
        if (play.value.error?.code != "practice_not_found") return
        _isChoosing.value = true
        player.drop()
        savedGame.clear()
    }
}
