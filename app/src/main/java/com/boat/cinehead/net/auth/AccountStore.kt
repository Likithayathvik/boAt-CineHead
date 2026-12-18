package com.boat.cinehead.net.auth

import android.content.Context
import com.boat.cinehead.util.KeyVault

/**
 * The logged-in boAt account. The access and refresh tokens are saved only encrypted ([KeyVault]);
 * of the email only a masked form is kept ("ba•••••@gmail.com"), for the Settings screen, plus the
 * country picked on the login screen. Never logged.
 */
class AccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE)

    val isLoggedIn: Boolean get() = accessToken != null

    val userId: Long? get() = prefs.getLong(KEY_USER_ID, -1L).takeIf { it > 0 }

    /** The decrypted access token, or null. One that can't be decrypted (Keystore key gone) logs the user out. */
    val accessToken: String? get() = read(KEY_ACCESS_TOKEN, logOutIfBad = true)

    val refreshToken: String? get() = read(KEY_REFRESH_TOKEN, logOutIfBad = false)

    /** "ba•••••@gmail.com" or "+91 ••••••1234", or null when not logged in. */
    val maskedLogin: String? get() = prefs.getString(KEY_MASKED_EMAIL, null)

    /** ISO country code chosen on the login screen (e.g. "IN"), or null. */
    val country: String? get() = prefs.getString(KEY_COUNTRY, null)

    /** Saves the account; [loginId] is the email or the +91 mobile number (only a masked form is kept).
     *  False if a token couldn't be encrypted (then nothing is saved). */
    fun save(session: AccountSession, loginId: String, country: String): Boolean {
        val access = KeyVault.encrypt(session.accessToken) ?: return false
        val refresh = session.refreshToken?.let { KeyVault.encrypt(it) ?: return false }
        prefs.edit()
            .clear()
            .putString(KEY_ACCESS_TOKEN, access)
            .putString(KEY_REFRESH_TOKEN, refresh)
            .putString(KEY_MASKED_EMAIL, if ('@' in loginId) maskEmail(loginId) else maskMobile(loginId))
            .putString(KEY_COUNTRY, country)
            .apply {
                session.userId?.let { putLong(KEY_USER_ID, it) }
                session.existingUser?.let { putBoolean(KEY_EXISTING_USER, it) }
            }
            .apply()
        return true
    }

    /** After POST /auth/refresh: keeps the new tokens (the refresh token only if the server sent one). */
    fun updateTokens(accessToken: String, refreshToken: String?): Boolean {
        val access = KeyVault.encrypt(accessToken) ?: return false
        val refresh = refreshToken?.let { KeyVault.encrypt(it) ?: return false }
        prefs.edit()
            .putString(KEY_ACCESS_TOKEN, access)
            .apply { if (refresh != null) putString(KEY_REFRESH_TOKEN, refresh) }
            .apply()
        return true
    }

    fun logOut() {
        prefs.edit().clear().apply()
    }

    private fun read(key: String, logOutIfBad: Boolean): String? {
        val stored = prefs.getString(key, null) ?: return null
        return KeyVault.decrypt(stored) ?: run { if (logOutIfBad) logOut(); null }
    }

    companion object {
        private const val KEY_USER_ID = "user_id"
        private const val KEY_ACCESS_TOKEN = "access_token"
        private const val KEY_REFRESH_TOKEN = "refresh_token"
        private const val KEY_MASKED_EMAIL = "email_masked"
        private const val KEY_COUNTRY = "country"
        private const val KEY_EXISTING_USER = "existing_user"

        /** "9876543210" -> "+91 ••••••3210". */
        fun maskMobile(mobile: String): String = "+91 ••••••" + mobile.takeLast(4)

        /** "name@gmail.com" -> "na•••••@gmail.com". */
        fun maskEmail(email: String): String {
            val at = email.indexOf('@')
            if (at <= 0) return "•••••"
            return email.take(minOf(2, at)) + "•••••" + email.substring(at)
        }
    }
}
