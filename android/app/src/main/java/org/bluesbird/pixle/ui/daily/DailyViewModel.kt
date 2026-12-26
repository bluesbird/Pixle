package org.bluesbird.pixle.ui.daily

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.bluesbird.pixle.api.ApiError
import org.bluesbird.pixle.api.DailyRecord
import org.bluesbird.pixle.api.Person
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.game.GamePlayer
import org.bluesbird.pixle.game.GameState
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.isFinished

data class DailyRecordState(val record: DailyRecord? = null, val error: String? = null)

/** Plays today's daily game and keeps the daily record next to it up to date. */
class DailyViewModel(
    private val api: PixleApi,
    pendingGuesses: PendingGuessStorage,
    private val clock: Clock = Clock.systemUTC(),
) : ViewModel() {
    private val player = GamePlayer(api, pendingGuesses)
    private val _people = MutableStateFlow(emptyList<Person>())
    private val _dailyRecord = MutableStateFlow(DailyRecordState())

    val play: StateFlow<GameState> = player.state
    val people: StateFlow<List<Person>> = _people.asStateFlow()
    val dailyRecord: StateFlow<DailyRecordState> = _dailyRecord.asStateFlow()

    /** The text in the guess field. */
    val query = TextFieldState()

    /** Loads today's daily game unless it is already there. Called whenever the screen comes to the foreground. */
    fun loadIfNewDay() {
        if (play.value.game?.date != LocalDate.now(clock).toString()) load()
    }

    fun load() {
        viewModelScope.launch { loadGame() }
    }

    fun guess() = submit { player.guess(query.text.trim().toString()) }

    fun skip() = submit(player::skip)

    fun retry() = submit(player::retry)

    fun clearError() = player.clearError()

    fun reloadDailyRecord() {
        viewModelScope.launch { loadDailyRecord() }
    }

    private fun submit(action: suspend () -> Boolean) {
        viewModelScope.launch {
            val succeeded = action()
            if (succeeded) {
                query.clearText()
                if (play.value.game?.isFinished == true) loadDailyRecord()
            } else if (play.value.error?.code == "not_todays_puzzle") {
                loadGame(notice = "A new daily puzzle has started.")
            }
        }
    }

    private suspend fun loadGame(notice: String? = null) {
        val previousDate = play.value.game?.date
        val succeeded = player.load(notice) {
            _people.value = api.people()
            api.dailyGame()
        }
        if (!succeeded) return
        if (play.value.game?.date != previousDate) query.clearText()
        play.value.pending?.name?.let(query::setTextAndPlaceCursorAtEnd)
        loadDailyRecord()
    }

    private suspend fun loadDailyRecord() {
        try {
            _dailyRecord.value = DailyRecordState(api.dailyRecord())
        } catch (error: ApiError) {
            _dailyRecord.update { it.copy(error = error.message) }
        }
    }
}
