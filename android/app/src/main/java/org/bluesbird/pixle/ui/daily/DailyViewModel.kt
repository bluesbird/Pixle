package org.bluesbird.pixle.ui.daily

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
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.game.FinishedDailyGameStorage
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.isFinished
import org.bluesbird.pixle.ui.GameViewModel

data class DailyRecordState(val record: DailyRecord? = null, val error: String? = null)

/** Plays today's daily game and keeps the daily record next to it up to date. */
class DailyViewModel(
    private val api: PixleApi,
    pendingGuesses: PendingGuessStorage,
    private val finishedDailyGame: FinishedDailyGameStorage,
    private val clock: Clock = Clock.systemUTC(),
) : GameViewModel(api, pendingGuesses) {
    private val _dailyRecord = MutableStateFlow(DailyRecordState())
    val dailyRecord: StateFlow<DailyRecordState> = _dailyRecord.asStateFlow()

    /** Loads today's daily game unless it is already there. Called whenever a tab comes to the foreground. */
    fun loadIfNewDay() {
        if (play.value.game?.date != LocalDate.now(clock).toString()) load()
    }

    override fun load() {
        viewModelScope.launch { loadDailyGame() }
    }

    fun reloadDailyRecord() {
        viewModelScope.launch { loadDailyRecord() }
    }

    override suspend fun onSubmitted(succeeded: Boolean) {
        if (succeeded) {
            updateFinishedDailyGame()
            if (play.value.game?.isFinished == true) loadDailyRecord()
        } else if (play.value.error?.code == "not_todays_puzzle") {
            loadDailyGame(notice = "A new daily puzzle has started.")
        }
    }

    private suspend fun loadDailyGame(notice: String? = null) {
        if (!loadGame(notice, api::dailyGame)) return
        updateFinishedDailyGame()
        loadDailyRecord()
    }

    private suspend fun updateFinishedDailyGame() {
        play.value.game?.let { finishedDailyGame.update(it) }
    }

    private suspend fun loadDailyRecord() {
        try {
            _dailyRecord.value = DailyRecordState(api.dailyRecord())
        } catch (error: ApiError) {
            _dailyRecord.update { it.copy(error = error.message) }
        }
    }
}
