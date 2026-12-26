package org.bluesbird.pixle.game

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first

private val PRACTICE_ID = stringPreferencesKey("practice_id")

/** Keeps the ID of the running practice game across restarts. */
class PracticeGameStorage(private val dataStore: DataStore<Preferences>) {
    suspend fun load(): String? = dataStore.data.first()[PRACTICE_ID]

    suspend fun save(practiceId: String) {
        dataStore.edit { it[PRACTICE_ID] = practiceId }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(PRACTICE_ID) }
    }
}
