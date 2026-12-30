package org.bluesbird.pixle.ui.practice

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PracticeGameStorage
import org.bluesbird.pixle.game.key
import org.bluesbird.pixle.ui.GameViewModel

/**
 * Plays practice games, one after the other. The server forgets them after a day and whenever it restarts; a new one
 * then replaces the expired one.
 */
class PracticeViewModel(
    private val api: PixleApi,
    pendingGuesses: PendingGuessStorage,
    private val savedGame: PracticeGameStorage,
) : GameViewModel(api, pendingGuesses) {
    init {
        load()
    }

    /** Shows the running practice game, or starts the first one. */
    override fun load() {
        viewModelScope.launch {
            val practiceId = savedGame.load()
            if (practiceId == null) startGame()
            else {
                loadGame { api.practiceGame(practiceId) }
                replaceExpiredGame()
            }
        }
    }

    /** Starts a new practice game. The running one stays if that fails. */
    fun start() {
        viewModelScope.launch { startGame() }
    }

    override suspend fun onSubmitted(succeeded: Boolean) = replaceExpiredGame()

    private suspend fun startGame(notice: String? = null) {
        loadGame(notice) { api.startPractice().also { savedGame.save(it.key) } }
    }

    /** Tells the player only if they were looking at the expired game. */
    private suspend fun replaceExpiredGame() {
        if (play.value.error?.code != "practice_not_found") return
        startGame(notice = if (play.value.game == null) null else "Your practice game expired. Here is a new one.")
    }
}
