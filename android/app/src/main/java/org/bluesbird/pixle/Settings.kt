package org.bluesbird.pixle

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.bluesbird.pixle.game.PictureStyle

private val HOW_TO_SEEN = booleanPreferencesKey("how_to_seen")
private val PICTURE_STYLE = stringPreferencesKey("picture_style")
private val REMINDER_IS_ON = booleanPreferencesKey("reminder_is_on")
private val REMINDER_TIME = stringPreferencesKey("reminder_time")
private val THEME = stringPreferencesKey("theme")
private val DEFAULT_REMINDER_TIME = LocalTime.of(9, 0)

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

/** The daily reminder comes at `time` in whichever time zone the phone is. */
data class ReminderSetting(val isOn: Boolean, val time: LocalTime)

/** What the app remembers across restarts, whoever plays. */
class Settings(private val dataStore: DataStore<Preferences>) {
    /** The theme the player chose. An unknown saved value counts as no choice. */
    val theme: Flow<ThemeChoice> = dataStore.data.map { saved ->
        ThemeChoice.entries.find { it.name == saved[THEME] } ?: ThemeChoice.SYSTEM
    }

    suspend fun setTheme(theme: ThemeChoice) {
        dataStore.edit { it[THEME] = theme.name }
    }

    /** The picture style practice games were last shown in. */
    val pictureStyle: Flow<PictureStyle> = dataStore.data.map { saved ->
        PictureStyle.entries.find { it.name == saved[PICTURE_STYLE] } ?: PictureStyle.PIXELATED
    }

    suspend fun setPictureStyle(style: PictureStyle) {
        dataStore.edit { it[PICTURE_STYLE] = style.name }
    }

    val reminder: Flow<ReminderSetting> = dataStore.data.map { saved ->
        ReminderSetting(
            isOn = saved[REMINDER_IS_ON] ?: false,
            time = saved[REMINDER_TIME]?.let(LocalTime::parse) ?: DEFAULT_REMINDER_TIME,
        )
    }

    /** Only saves the setting. `DailyReminder.change` also schedules by it. */
    suspend fun setReminder(setting: ReminderSetting) {
        dataStore.edit {
            it[REMINDER_IS_ON] = setting.isOn
            it[REMINDER_TIME] = setting.time.toString()
        }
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
