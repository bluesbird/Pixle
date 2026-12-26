package org.bluesbird.pixle.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.ui.SessionViewModel

/** The username after a first sign-in, the form to change it, or the question whether to delete the account. */
enum class AccountDialog { WELCOME, RENAME, DELETE }

data class AccountState(
    val dialog: AccountDialog? = null,
    /** Whether an action is running. */
    val isBusy: Boolean = false,
    val error: String? = null,
)

/** Signs in and out and changes the account, one action at a time: while one runs, others are ignored. */
class AccountViewModel(private val api: PixleApi, private val sessionViewModel: SessionViewModel) : ViewModel() {
    private val _state = MutableStateFlow(AccountState())
    val state: StateFlow<AccountState> = _state.asStateFlow()

    /** `getIdToken` asks Google for an ID token with a nonce, and returns null if the player cancelled. */
    fun signIn(getIdToken: suspend (nonce: String) -> String?) = act {
        val idToken = getIdToken(api.signInNonce()) ?: return@act
        sessionViewModel.changePlayer {
            if (api.signIn(idToken).firstSignIn) openDialog(AccountDialog.WELCOME)
        }
    }

    fun signOut() = act { sessionViewModel.changePlayer(api::signOut) }

    fun deleteAccount() = act {
        closeDialog()
        sessionViewModel.changePlayer(api::deleteAccount)
    }

    /** If the server refuses the username, the dialog stays open and says why. */
    fun changeUsername(username: String) = act {
        sessionViewModel.updateSession(api.changeUsername(username))
        closeDialog()
    }

    fun openDialog(dialog: AccountDialog) = _state.update { it.copy(dialog = dialog, error = null) }

    fun closeDialog() = _state.update { it.copy(dialog = null, error = null) }

    private fun act(action: suspend () -> Unit) {
        if (_state.value.isBusy) return
        _state.update { it.copy(isBusy = true, error = null) }
        viewModelScope.launch {
            try {
                action()
            } catch (error: ApiError) {
                _state.update { it.copy(error = error.message) }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }
}
