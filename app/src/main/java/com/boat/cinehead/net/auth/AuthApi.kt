package com.boat.cinehead.net.auth

import com.boat.cinehead.BuildConfig
import com.boat.cinehead.util.SafeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * A logged-in boAt account, from the email OTP check. The tokens are secret: stored encrypted,
 * never logged. [userId] is null when the server doesn't send one.
 */
data class AccountSession(
    val accessToken: String,
    val refreshToken: String?,
    val userId: Long?,
    val existingUser: Boolean?,
)

sealed class AuthResult<out T> {
    data class Ok<T>(val value: T) : AuthResult<T>()
    data class Error(val message: String) : AuthResult<Nothing>()
}

/**
 * boAt Unified App login (20 Nov 2026, "UnifiedApp-Mobile API Collection"):
 *   India (+91): POST {base}/auth/otp           {"mobile","countryCode"}        -> SMS OTP
 *                POST {base}/auth/login/mobile  {"mobile","countryCode","otp"}  -> tokens
 *   Others:      POST {base}/auth/email/otp     {"email"}                       -> emailed OTP
 *                POST {base}/auth/email/verify  {"email","otp"}                 -> tokens
 *   (the server allows mobile login for +91 only)
 * base = https://dev-unified-api.boat-lifestyle.com/v1 (test server). No API key.
 * Every reply: {"statusCode":..,"data":..,"message":"..","fieldErrors":[..],"error":bool,"type":".."}.
 * The token's place inside "data" isn't documented yet, so it is looked up by name.
 * Nothing here logs the email, the OTP, a token or a reply body (debug builds log the reply's
 * field names and types only).
 */
class AuthApi(
    private val baseUrl: String = BuildConfig.AUTH_BASE_URL,
) {
    val isConfigured: Boolean get() = baseUrl.startsWith("https://")

    /** Asks the server to email a 4-digit OTP to [email]. */
    suspend fun requestOtp(email: String): AuthResult<Unit> =
        sent(post("/auth/email/otp", JSONObject().put("email", email)))

    /** India only (+91): asks the server to text a 4-digit OTP to [mobile] (10 digits). */
    suspend fun requestMobileOtp(mobile: String, countryCode: String = INDIA_CODE): AuthResult<Unit> =
        sent(post("/auth/otp", JSONObject().put("mobile", mobile).put("countryCode", countryCode)))

    /** Checks the SMS OTP; on success returns the account (logs in, or registers a new user). */
    suspend fun verifyMobileOtp(mobile: String, otp: String, countryCode: String = INDIA_CODE): AuthResult<AccountSession> =
        session(post("/auth/login/mobile", JSONObject().put("mobile", mobile).put("countryCode", countryCode).put("otp", otp)))

    private fun sent(reply: Reply): AuthResult<Unit> {
        if (reply is Reply.Failed) return AuthResult.Error(reply.message)
        reply as Reply.Ok
        return if (reply.code in 200..299 && reply.json?.optBoolean("error", false) != true) {
            AuthResult.Ok(Unit)
        } else {
            AuthResult.Error(errorText(reply.json) ?: "Couldn't send the OTP. Please try again.")
        }
    }

    /** Checks the OTP the user typed; on success returns the account. */
    suspend fun verifyOtp(email: String, otp: String): AuthResult<AccountSession> =
        session(post("/auth/email/verify", JSONObject().put("email", email).put("otp", otp)))

    private fun session(reply: Reply): AuthResult<AccountSession> {
        if (reply is Reply.Failed) return AuthResult.Error(reply.message)
        reply as Reply.Ok
        val json = reply.json
        val ok = reply.code in 200..299 && json?.optBoolean("error", false) != true
        val accessToken = findString(json, ACCESS_KEYS)
        return if (ok && accessToken != null) {
            AuthResult.Ok(
                AccountSession(
                    accessToken = accessToken,
                    refreshToken = findString(json, REFRESH_KEYS),
                    userId = findString(json, USER_ID_KEYS)?.toLongOrNull(),
                    existingUser = findString(json, EXISTING_KEYS)?.toBooleanStrictOrNull(),
                )
            )
        } else if (ok) {
            SafeLog.d(TAG, "verify OK but no access token found in the reply")
            AuthResult.Error("Login worked, but the server's reply was not understood. Please try again.")
        } else {
            AuthResult.Error(errorText(json) ?: "That OTP isn't right. Check it and try again.")
        }
    }

    private sealed class Reply {
        data class Ok(val code: Int, val json: JSONObject?) : Reply()
        data class Failed(val message: String) : Reply()
    }

    private suspend fun post(path: String, body: JSONObject): Reply = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Reply.Failed("Login isn't set up in this build of the app.")
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                doOutput = true
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            SafeLog.d(TAG, "$path -> HTTP $code")
            if (code >= 500) {
                return@withContext Reply.Failed("The login server has a problem right now. Please try again later.")
            }
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(text) }.getOrNull()
            SafeLog.d(TAG, "$path reply " + (json?.let { shape(it) } ?: "not JSON (${text.length} chars)"))
            if (code == 429) {
                return@withContext Reply.Failed(
                    errorText(json) ?: "Too many attempts. Please wait a few minutes and try again."
                )
            }
            Reply.Ok(code, json)
        } catch (e: IOException) {
            SafeLog.d(TAG, "$path -> ${e.javaClass.simpleName}")
            Reply.Failed("No internet connection. Check your connection and try again.")
        } finally {
            conn?.disconnect()
        }
    }

    /** First non-empty value for any of [keys], searching the reply (and "data") a few levels deep. */
    private fun findString(node: Any?, keys: Set<String>, depth: Int = 0): String? {
        if (depth > 4) return null
        when (node) {
            is JSONObject -> {
                for (k in node.keys()) {
                    val v = node.opt(k)
                    if (k in keys && v != null && v != JSONObject.NULL && v !is JSONObject && v !is JSONArray) {
                        v.toString().takeIf { it.isNotBlank() && it != "null" }?.let { return it }
                    }
                }
                for (k in node.keys()) findString(node.opt(k), keys, depth + 1)?.let { return it }
            }
            is JSONArray -> if (node.length() == 1) return findString(node.opt(0), keys, depth + 1)
        }
        return null
    }

    private fun shape(o: JSONObject): String = o.keys().asSequence().joinToString(prefix = "{", postfix = "}") { k ->
        when (val v = o.opt(k)) {
            is JSONObject -> "$k=" + shape(v)
            is JSONArray -> "$k=array(${v.length()})"
            is String -> if (k in SAFE_TO_LOG) "$k=\"${v.take(80)}\"" else "$k=string(${v.length})"
            else -> "$k=${v?.javaClass?.simpleName}"
        }
    }

    /** The server's message, or its first field error. */
    private fun errorText(json: JSONObject?): String? {
        json ?: return null
        json.optJSONArray("fieldErrors")?.optString(0)?.takeIf { it.isNotBlank() }?.let { return it }
        return json.optString("message").takeIf { it.isNotBlank() && it != "null" }
    }

    companion object {
        private const val TAG = "CineAuth"
        private const val TIMEOUT_MS = 15_000
        const val INDIA_CODE = "+91"
        private val ACCESS_KEYS = setOf("accessToken", "access_token", "token")
        private val REFRESH_KEYS = setOf("refreshToken", "refresh_token")
        private val USER_ID_KEYS = setOf("userId", "user_id", "id")
        private val EXISTING_KEYS = setOf("usersExist", "isExistingUser")
        private val SAFE_TO_LOG = setOf("message", "type", "status")
    }
}
