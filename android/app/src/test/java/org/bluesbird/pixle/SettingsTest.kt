package org.bluesbird.pixle

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.bluesbird.pixle.game.PictureStyle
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

    @Test
    fun `shows practice games pixelated until the player switches, and keeps the choice after a restart`() = runTest {
        val dataStore = InMemoryDataStore()
        assertEquals(PictureStyle.PIXELATED, Settings(dataStore).pictureStyle.first())

        for (style in listOf(PictureStyle.MOSAIC, PictureStyle.PIXELATED)) {
            Settings(dataStore).setPictureStyle(style)
            assertEquals(style, Settings(dataStore).pictureStyle.first())
        }
    }

    @Test
    fun `the daily reminder is off and set to nine until the player changes it`() = runTest {
        assertEquals(ReminderSetting(false, LocalTime.of(9, 0)), Settings(InMemoryDataStore()).reminder.first())
    }

    @Test
    fun `keeps the daily reminder after a restart, and its time while it is off`() = runTest {
        val dataStore = InMemoryDataStore()
        Settings(dataStore).setReminder(ReminderSetting(true, LocalTime.of(18, 45)))
        val restored = Settings(dataStore).reminder.first()
        assertEquals(ReminderSetting(true, LocalTime.of(18, 45)), restored)

        Settings(dataStore).setReminder(restored.copy(isOn = false))
        assertEquals(ReminderSetting(false, LocalTime.of(18, 45)), Settings(dataStore).reminder.first())
    }
}
