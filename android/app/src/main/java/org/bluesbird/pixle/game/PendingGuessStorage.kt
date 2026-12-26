package org.bluesbird.pixle.game

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A guess that the server has not confirmed yet. `gameKey` is its game's `key`; `name` is null for a skip. */
@Serializable
data class PendingGuess(val gameKey: String, val name: String?, val requestId: String)

/**
 * Keeps the pending guess across restarts, so that a retry sends the same request ID. The daily and the practice game
 * are saved under a `key` of their own, so that loading one never drops the other's guess.
 */
class PendingGuessStorage(private val dataStore: DataStore<Preferences>, key: String) {
    private val pendingGuess = stringPreferencesKey(key)

    suspend fun load(): PendingGuess? {
        val saved = dataStore.data.first()[pendingGuess] ?: return null
        return try {
            Json.decodeFromString<PendingGuess>(saved)
        } catch (_: SerializationException) {
            null // Saved in the format of another app version.
        }
    }

    suspend fun save(guess: PendingGuess) {
        dataStore.edit { it[pendingGuess] = Json.encodeToString(guess) }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(pendingGuess) }
    }
}
