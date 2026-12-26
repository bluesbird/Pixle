package org.bluesbird.pixle.api

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.ktor.client.plugins.cookies.CookiesStorage
import io.ktor.http.Cookie
import io.ktor.http.CookieEncoding
import io.ktor.http.Url
import java.security.MessageDigest
import kotlinx.coroutines.flow.first

private const val COOKIE = "pixle_session"
private val TOKEN = stringPreferencesKey(COOKIE)

/** Keeps the session cookie across restarts, and sends it only where the server scopes it: to the API's own `/api`. */
class SessionCookieStorage(private val dataStore: DataStore<Preferences>, baseUrl: String) : CookiesStorage {
    private val apiHost = Url(baseUrl).host

    override suspend fun get(requestUrl: Url): List<Cookie> {
        if (!isApi(requestUrl)) return emptyList()
        val token = dataStore.data.first()[TOKEN] ?: return emptyList()
        return listOf(Cookie(COOKIE, token, CookieEncoding.RAW))
    }

    override suspend fun addCookie(requestUrl: Url, cookie: Cookie) {
        if (isApi(requestUrl) && cookie.name == COOKIE) dataStore.edit { it[TOKEN] = cookie.value }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(TOKEN) }
    }

    /** The SHA-256 of the cookie's token in lowercase hex. If there is no cookie, it matches nothing on the server. */
    suspend fun tokenHash(): String {
        val token = dataStore.data.first()[TOKEN].orEmpty()
        return MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).toHexString()
    }

    override fun close() = Unit

    private fun isApi(url: Url) = url.host == apiHost && url.encodedPath.startsWith("/api/")
}
