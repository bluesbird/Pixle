package org.bluesbird.pixle

import android.app.Application
import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import io.ktor.client.engine.okhttp.OkHttp
import org.bluesbird.pixle.api.PixleApi
import org.bluesbird.pixle.api.SessionCookieStorage

/** Holds only the session cookie. `backup_rules.xml` and `data_extraction_rules.xml` exclude its file by this name. */
private val Context.sessionStore by preferencesDataStore(
    name = "session",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

/** Creates the objects that live as long as the app. */
class PixleApp : Application() {
    val api by lazy {
        PixleApi(
            engine = OkHttp.create(),
            baseUrl = BuildConfig.BASE_URL,
            appVersion = BuildConfig.VERSION_CODE,
            sessionCookie = SessionCookieStorage(sessionStore, BuildConfig.BASE_URL),
        )
    }
}
