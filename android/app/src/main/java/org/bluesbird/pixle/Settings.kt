package org.bluesbird.pixle

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val HOW_TO_SEEN = booleanPreferencesKey("how_to_seen")
private val THEME = stringPreferencesKey("theme")

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** What the app remembers across restarts, whoever plays. */
class Settings(private val dataStore: DataStore<Preferences>) {
    /** The theme the player chose. An unknown saved value counts as no choice. */
    val theme: Flow<ThemeChoice> = dataStore.data.map { saved ->
        ThemeChoice.entries.find { it.name == saved[THEME] } ?: ThemeChoice.SYSTEM
    }

    suspend fun setTheme(theme: ThemeChoice) {
        dataStore.edit { it[THEME] = theme.name }
    }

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
