package org.bluesbird.pixle

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsTest {
    @Test
    fun `shows how to play only on the first start`() = runTest {
        val dataStore = InMemoryDataStore()

        assertTrue(Settings(dataStore).markHowToSeen())
        assertFalse(Settings(dataStore).markHowToSeen())
    }

    @Test
    fun `follows the system theme until the player chooses one`() = runTest {
        val dataStore = InMemoryDataStore()
        assertEquals(ThemeChoice.SYSTEM, Settings(dataStore).theme.first())

        for (choice in listOf(ThemeChoice.DARK, ThemeChoice.LIGHT, ThemeChoice.SYSTEM)) {
            Settings(dataStore).setTheme(choice)
            assertEquals(choice, Settings(dataStore).theme.first())
        }
    }

    @Test
    fun `follows the system theme when the saved one is unknown`() = runTest {
        val dataStore = InMemoryDataStore()
        dataStore.edit { it[stringPreferencesKey("theme")] = "SEPIA" }

        assertEquals(ThemeChoice.SYSTEM, Settings(dataStore).theme.first())
    }
}
