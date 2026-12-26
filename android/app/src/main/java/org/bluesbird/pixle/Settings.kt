package org.bluesbird.pixle

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit

private val HOW_TO_SEEN = booleanPreferencesKey("how_to_seen")

/** What the app remembers across restarts, whoever plays. */
class Settings(private val dataStore: DataStore<Preferences>) {
    /** Marks "How to play" as seen; returns true the first time. */
    suspend fun markHowToSeen(): Boolean {
        var isFirstTime = false
        dataStore.edit {
            isFirstTime = it[HOW_TO_SEEN] != true
            it[HOW_TO_SEEN] = true
        }
        return isFirstTime
    }
}
