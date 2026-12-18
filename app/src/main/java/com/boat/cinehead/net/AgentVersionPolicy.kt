package com.boat.cinehead.net

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * 16 Dec 2026: the phone's own CineAgent force-update check.
 *
 * CineAgent blocks phones itself once it has read the force update from Firebase, but a projector
 * that stays offline (or was factory reset and is offline) never reads it. The phone usually has
 * internet, so CineHead reads the same Firebase entry, keeps minVersion, and refuses a projector
 * whose CineAgent is older ("Please update CineAgent on the projector to connect").
 *
 * Safe by design (no false blocks):
 *  - nothing saved yet (never read Firebase) -> allow
 *  - Firebase not reachable -> keep using the last saved value
 *  - projector sends no "agentVersion" (CineAgent 1.4 and older) -> treated as [LEGACY_AGENT_VERSION]
 */
object AgentVersionPolicy {

    private const val TAG = "CineUpdate"

    /** Same entry CineAgent reads (Firebase console: Realtime Database > Data > cineagent). */
    const val VERSION_URL =
        "https://ai-projector-remote-default-rtdb.asia-southeast1.firebasedatabase.app/cineagent.json"

    /** CineAgents before this check (1.4 and older) don't send their version. */
    const val LEGACY_AGENT_VERSION = "1.4"

    private const val PREFS = "cineagent_version_policy"
    private const val KEY_MIN = "minVersion"
    private const val TIMEOUT_MS = 8_000

    private val running = AtomicBoolean(false)

    /** Reads minVersion in the background and saves it. Called at app start and before connecting. */
    fun refresh(context: Context) {
        if (!running.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        thread(name = "cineagent-min-version") {
            try {
                val min = fetchMinVersion() ?: return@thread
                appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MIN, min).apply()
                Log.i(TAG, "CineAgent minVersion from Firebase: '$min'")
            } finally {
                running.set(false)
            }
        }
    }

    fun savedMinVersion(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MIN, null)

    /** True when the projector's CineAgent is older than the saved minVersion. */
    fun isProjectorTooOld(context: Context, agentVersion: String?): Boolean {
        val min = savedMinVersion(context)?.takeIf { it.isNotBlank() } ?: return false
        val agent = agentVersion?.trim()?.takeIf { it.isNotEmpty() } ?: LEGACY_AGENT_VERSION
        val tooOld = compareVersions(min, agent) > 0
        Log.i(TAG, "Projector CineAgent $agent (sent: ${agentVersion ?: "none"}), minVersion $min -> ${if (tooOld) "REFUSE" else "ok"}")
        return tooOld
    }

    private fun fetchMinVersion(): String? = try {
        val conn = (URL(VERSION_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
        }
        try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "minVersion: HTTP ${conn.responseCode}")
                null
            } else {
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                // Number or text in the console both work ("1.5" or 1.5); missing -> "" (allow all).
                (json.optJSONObject("cineagent") ?: json).optString("minVersion", "").trim()
            }
        } finally {
            conn.disconnect()
        }
    } catch (e: Exception) {
        Log.w(TAG, "minVersion not read: ${e.message}")
        null
    }

    /** Same rule as CineAgent: numeric per dot part, "1.10" > "1.9", "1.4" == "1.4.0". */
    fun compareVersions(a: String, b: String): Int {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = pa.getOrElse(i) { 0 } - pb.getOrElse(i) { 0 }
            if (diff != 0) return diff
        }
        return 0
    }
}
