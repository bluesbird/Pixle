package org.bluesbird.pixle.game

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import org.bluesbird.pixle.api.Game

private val FINISHED_DAILY_DATE = stringPreferencesKey("finished_daily_date")

/** Keeps the date of the daily game that the app last saw, if it was finished. The daily reminder needs it. */
class FinishedDailyGameStorage(private val dataStore: DataStore<Preferences>) {
    /** Takes the daily game just seen. An unfinished one removes the saved date, which can be another player's. */
    suspend fun update(game: Game) {
        dataStore.edit {
            if (game.isFinished) it[FINISHED_DAILY_DATE] = game.date else it.remove(FINISHED_DAILY_DATE)
        }
    }

    /** Whether the daily game of the UTC date at `now` is finished, as far as the app has seen. */
    suspend fun isTodayFinished(now: Instant): Boolean =
        dataStore.data.first()[FINISHED_DAILY_DATE] == now.atOffset(ZoneOffset.UTC).toLocalDate().toString()
}
