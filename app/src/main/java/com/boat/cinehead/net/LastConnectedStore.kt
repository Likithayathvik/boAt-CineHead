package com.boat.cinehead.net

import android.content.Context
import com.boat.cinehead.util.KeyVault

/** Key #2 for one projector, as issued in its REGISTER reply. */
data class SessionCredentials(val sessionId: String, val sessionKey: String)

/** [deviceId] is the 4-byte projector ID from its BLE advertisement (hex): Android rotates a
 *  projector's Bluetooth address, so the address itself can't be remembered. */
data class LastConnectedProjector(
    val deviceId: String,
    val deviceName: String,
    val credentials: SessionCredentials? = null
)

/** Persists the most recently connected projector so the app can auto-reconnect on launch,
 *  together with its session (Key #2) so that reconnect - after Bluetooth drops, an app restart or
 *  a projector reboot - authenticates without registering again. Never logged. */
class LastConnectedStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("last_connected", Context.MODE_PRIVATE)

    init {
        // Saved by a Wi-Fi build (IP address, no projector ID): useless over Bluetooth.
        if (prefs.contains(LEGACY_KEY_IP) && !prefs.contains(KEY_DEVICE_ID)) prefs.edit().clear().apply()
        // Security step 7: a key saved as plain text by an older build is encrypted now.
        val stored = prefs.getString(KEY_SESSION_KEY, null)
        if (stored != null && !KeyVault.isEncrypted(stored)) {
            val encrypted = KeyVault.encrypt(stored)
            if (encrypted != null) prefs.edit().putString(KEY_SESSION_KEY, encrypted).apply() else clearCredentials()
        }
    }

    var lastConnected: LastConnectedProjector?
        get() {
            val deviceId = prefs.getString(KEY_DEVICE_ID, null) ?: return null
            val sessionId = prefs.getString(KEY_SESSION_ID, null)
            val sessionKey = readSessionKey()
            return LastConnectedProjector(
                deviceId = deviceId,
                deviceName = prefs.getString(KEY_DEVICE_NAME, "") ?: "",
                credentials = if (sessionId != null && sessionKey != null) SessionCredentials(sessionId, sessionKey) else null
            )
        }
        set(value) {
            if (value == null) {
                prefs.edit().clear().apply()
            } else {
                // Security step 7: Key #2 is saved only encrypted. If encryption fails, no key is
                // saved and the phone gets a new one from the projector next time.
                val encryptedKey = value.credentials?.sessionKey?.let { KeyVault.encrypt(it) }
                prefs.edit()
                    .putString(KEY_DEVICE_ID, value.deviceId)
                    .putString(KEY_DEVICE_NAME, value.deviceName)
                    .putString(KEY_SESSION_ID, if (encryptedKey != null) value.credentials?.sessionId else null)
                    .putString(KEY_SESSION_KEY, encryptedKey)
                    .apply()
            }
        }

    /** The stored Key #2, but only if it belongs to [deviceId]. */
    fun credentialsFor(deviceId: String): SessionCredentials? =
        lastConnected?.takeIf { it.deviceId == deviceId }?.credentials

    /** Drops only the session (Key #2), keeping the projector's name and ID. */
    fun clearCredentials() {
        prefs.edit().remove(KEY_SESSION_ID).remove(KEY_SESSION_KEY).apply()
    }

    /** The decrypted Key #2, or null. A key that can't be decrypted (e.g. the Keystore key is gone)
     *  is dropped, so the phone falls back to getting a new key, like after a projector reset. */
    private fun readSessionKey(): String? {
        val stored = prefs.getString(KEY_SESSION_KEY, null) ?: return null
        return KeyVault.decrypt(stored) ?: run { clearCredentials(); null }
    }

    /** 18 Dec 2026: the user tapped Disconnect. Saved (not just kept in memory) so that closing and
     *  reopening the app stays on the Projectors screen instead of reconnecting by itself; cleared
     *  when the user taps Connect again. [forget] clears it too. */
    var userDisconnected: Boolean
        get() = prefs.getBoolean(KEY_USER_DISCONNECTED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_USER_DISCONNECTED, value).apply()
        }

    fun forget() {
        lastConnected = null
    }

    companion object {
        private const val KEY_USER_DISCONNECTED = "user_disconnected"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_SESSION_ID = "session_id"
        private const val KEY_SESSION_KEY = "session_key"
        private const val LEGACY_KEY_IP = "ip"
    }
}

/** This phone's identity towards CineAgent: a random id made once per install, sent only inside
 *  the encrypted REGISTER. It is a label, not a secret: CineAgent never uses it to hand out,
 *  replace or delete a key (security NR-04). */
class ClientIdentity(context: Context) {
    val clientId: String

    init {
        val prefs = context.applicationContext.getSharedPreferences("client_identity", Context.MODE_PRIVATE)
        clientId = prefs.getString(KEY_CLIENT_ID, null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_CLIENT_ID, it).apply()
        }
    }

    companion object {
        private const val KEY_CLIENT_ID = "client_id"
    }
}
