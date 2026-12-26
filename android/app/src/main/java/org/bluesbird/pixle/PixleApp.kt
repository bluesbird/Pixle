package org.bluesbird.pixle

import android.app.Application
import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.network.ktor3.KtorNetworkFetcherFactory
import io.ktor.client.engine.okhttp.OkHttp
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.api.SessionCookieStorage
import org.bluesbird.pixle.game.FinishedDailyGameStorage
import org.bluesbird.pixle.game.PendingGuessStorage
import org.bluesbird.pixle.game.PracticeGameStorage
import org.bluesbird.pixle.reminder.DailyReminder

/**
 * Holds what belongs to the player session: its cookie, the running practice game's ID, the pending guesses, and the
 * date of the daily game last seen, if it was finished.
 * `backup_rules.xml` and `data_extraction_rules.xml` exclude its file by this name.
 */
private val Context.sessionStore by preferencesDataStore(
    name = "session",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

private val Context.settingsStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Creates the objects that live as long as the app. */
class PixleApp : Application(), SingletonImageLoader.Factory {
    val api by lazy {
        PixleApi(
            engine = OkHttp.create(),
            baseUrl = BuildConfig.BASE_URL,
            appVersion = BuildConfig.VERSION_CODE,
            sessionCookie = SessionCookieStorage(sessionStore, BuildConfig.BASE_URL),
        )
    }
    val pendingDailyGuess by lazy { PendingGuessStorage(sessionStore, "pending_guess") }
    val pendingPracticeGuess by lazy { PendingGuessStorage(sessionStore, "pending_practice_guess") }
    val practiceGame by lazy { PracticeGameStorage(sessionStore) }
    val finishedDailyGame by lazy { FinishedDailyGameStorage(sessionStore) }
    val settings by lazy { Settings(settingsStore) }
    val dailyReminder by lazy { DailyReminder(this, settings, finishedDailyGame) }

    @OptIn(ExperimentalCoilApi::class)
    override fun newImageLoader(context: PlatformContext) = ImageLoader.Builder(context)
        .components { add(KtorNetworkFetcherFactory(api.client)) }
        .build()
}
