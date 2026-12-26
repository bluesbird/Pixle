package org.bluesbird.pixle.ui.leaderboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.Leaderboard
import org.bluesbird.pixle.api.LeaderboardRow
import org.bluesbird.pixle.api.PixleApi

data class LeaderboardState(
    /** The last one that loaded; it stays while the next one loads or fails to. */
    val leaderboard: Leaderboard? = null,
    val isLoading: Boolean = false,
    val error: String? = null,
)

class LeaderboardViewModel(private val api: PixleApi) : ViewModel() {
    private val _state = MutableStateFlow(LeaderboardState())
    val state: StateFlow<LeaderboardState> = _state.asStateFlow()

    /** Loads the current leaderboard, unless that is already under way. */
    fun load() {
        if (_state.value.isLoading) return
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                _state.value = LeaderboardState(api.leaderboard())
            } catch (error: ApiError) {
                _state.update { it.copy(isLoading = false, error = error.message) }
            }
        }
    }
}

/** Whether ranks are missing before the row at `index`, which happens only before an own row below the top 50. */
fun hasGapBefore(rows: List<LeaderboardRow>, index: Int): Boolean =
    index > 0 && rows[index].rank > rows[index - 1].rank + 1

/** Tells a player without a rank how to get one; null for a ranked player. */
fun rankHint(signedIn: Boolean, ownRank: Int?): String? = when {
    !signedIn -> "Sign in to put your daily games on the leaderboard."
    ownRank == null -> "Play a daily puzzle to get ranked."
    else -> null
}
