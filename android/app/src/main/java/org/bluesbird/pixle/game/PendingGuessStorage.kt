package org.bluesbird.pixle.game

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val PENDING_GUESS = stringPreferencesKey("pending_guess")

/** A guess that the server has not confirmed yet. `name` is null for a skip. */
@Serializable
data class PendingGuess(val date: String, val name: String?, val requestId: String)

/** Keeps the pending guess across restarts, so that a retry sends the same request ID. */
class PendingGuessStorage(private val dataStore: DataStore<Preferences>) {
    suspend fun load(): PendingGuess? {
        val saved = dataStore.data.first()[PENDING_GUESS] ?: return null
        return try {
            Json.decodeFromString<PendingGuess>(saved)
        } catch (_: SerializationException) {
            null // Saved in the format of another app version.
        }
    }

    suspend fun save(guess: PendingGuess) {
        dataStore.edit { it[PENDING_GUESS] = Json.encodeToString(guess) }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(PENDING_GUESS) }
    }
}
