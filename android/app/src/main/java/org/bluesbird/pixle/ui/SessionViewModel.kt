package org.bluesbird.pixle.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.api.Session

sealed interface SessionState {
    data object Loading : SessionState
    data class Ready(val session: Session) : SessionState
    data class Failed(val message: String) : SessionState
}

/** Starts the player session, which every tab needs before it can load anything. */
class SessionViewModel(private val api: PixleApi) : ViewModel() {
    private val _state = MutableStateFlow<SessionState>(SessionState.Loading)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    init {
        start()
    }

    fun start() {
        _state.value = SessionState.Loading
        viewModelScope.launch {
            _state.value = try {
                SessionState.Ready(api.startSession())
            } catch (error: ApiError) {
                SessionState.Failed(error.message)
            }
        }
    }
}
