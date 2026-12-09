package app.doublepan.data

import android.content.Context
import java.util.UUID

class SessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(): Session {
        val userId = prefs.getString(KEY_USER, null)
        return Session(
            baseUrl = prefs.getString(KEY_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL,
            token = prefs.getString(KEY_TOKEN, null),
            userId = userId,
            deviceId = deviceId(userId),
            since = prefs.getString(KEY_SINCE, null),
        )
    }

    fun saveBaseUrl(url: String) {
        prefs.edit().putString(KEY_URL, url).commit()
    }

    fun saveAuth(userId: String, token: String) {
        prefs.edit()
            .putString(KEY_USER, userId)
            .putString(KEY_TOKEN, token)
            .remove(KEY_SINCE)
            .commit()
    }

    fun saveSince(since: String) {
        prefs.edit().putString(KEY_SINCE, since).commit()
    }

    fun clearAuth() {
        prefs.edit().remove(KEY_TOKEN).remove(KEY_USER).remove(KEY_SINCE).commit()
    }

    private fun deviceId(userId: String?): String {
        val key = if (userId.isNullOrBlank()) KEY_DEVICE else "$KEY_DEVICE.$userId"
        val existing = prefs.getString(key, null)
        if (!existing.isNullOrBlank()) {
            return existing
        }
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(key, created).commit()
        return created
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://10.0.2.2:8080"

        private const val PREFS = "doublepan"
        private const val KEY_URL = "base_url"
        private const val KEY_TOKEN = "token"
        private const val KEY_USER = "user_id"
        private const val KEY_DEVICE = "device_id"
        private const val KEY_SINCE = "since"
    }
}
