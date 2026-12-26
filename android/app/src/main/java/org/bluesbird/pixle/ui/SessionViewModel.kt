package org.bluesbird.pixle.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.api.Session
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PracticeGameStorage

/** Holds the ViewModels of one player's Daily, Practice and Leaderboard tabs. The next player gets new ones. */
class PlayerTabs : ViewModelStoreOwner {
    override val viewModelStore = ViewModelStore()
}

sealed interface SessionState {
    data object Loading : SessionState
    data class Ready(val session: Session, val tabs: PlayerTabs) : SessionState
    data class Failed(val message: String) : SessionState
}

/** Starts the player session, which every tab needs before it can load anything, and changes who plays. */
class SessionViewModel(
    private val api: PixleApi,
    private val pendingDailyGuess: PendingGuessStorage,
    private val pendingPracticeGuess: PendingGuessStorage,
    private val practiceGame: PracticeGameStorage,
) : ViewModel() {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    init {
        start()
    }

    fun start() {
        _state.value = SessionState.Loading
        viewModelScope.launch { loadSession() }
    }

    /**
     * Runs `change`, which signs in or out or deletes the account, so that nothing of one player is shown or retried
     * as another. The server then says who plays: `change` can go through and only its answer get lost. Its error is
     * thrown only if it did not go through.
     */
    suspend fun changePlayer(change: suspend () -> Unit) {
        val previous = _state.value as? SessionState.Ready ?: return
        _state.value = SessionState.Loading
        // Cancels the calls in flight first, so that no guess reaches the server or the storage after the change.
        previous.tabs.viewModelStore.clear()
        pendingDailyGuess.clear()
        pendingPracticeGuess.clear()
        practiceGame.clear()
        val failure = try {
            change()
            null
        } catch (error: ApiError) {
            error
        }
        loadSession()
        val current = _state.value as? SessionState.Ready ?: return
        if (failure != null && current.session.signedIn == previous.session.signedIn) throw failure
    }

    /** Shows the same player's new username. Their tabs stay as they are. */
    fun updateSession(session: Session) = _state.update {
        if (it is SessionState.Ready) it.copy(session = session) else it
    }

    override fun onCleared() {
        (_state.value as? SessionState.Ready)?.tabs?.viewModelStore?.clear()
    }

    private suspend fun loadSession() {
        _state.value = try {
            SessionState.Ready(api.startSession(), PlayerTabs())
        } catch (error: ApiError) {
            SessionState.Failed(error.message)
        }
    }
}
