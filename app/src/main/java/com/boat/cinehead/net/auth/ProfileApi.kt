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

/** The logged-in user's details, from GET /users/self. Empty strings when the server has none. */
data class UserProfile(
    val firstName: String,
    val lastName: String,
    val mobile: String,
    val countryCode: String,
    val email: String,
) {
    val fullName: String get() = listOf(firstName, lastName).filter { it.isNotBlank() }.joinToString(" ")
}

/** One FAQ from GET /faq. */
data class Faq(val question: String, val answer: String, val order: Double? = null)

/** GET /appversion/check: [update] = a newer app exists; [force] = this version may no longer be used. */
data class AppUpdate(val update: Boolean, val force: Boolean, val latestVersion: String?, val storeUrl: String?)

/**
 * boAt Unified App user profile ("UnifiedApp-Mobile API Collection", ms-user), Bearer access token:
 *   GET    {base}/users/self                           -> the profile
 *   PATCH  {base}/users/self  {"firstName","lastName"} -> save the name
 *   DELETE {base}/users       {"mobile","countryCode"} (or {"email"}) -> soft-delete the account
 * On HTTP 401 the access token is renewed once with POST {base}/auth/refresh {"refreshToken"}.
 * The reply's field layout isn't documented, so values are looked up by name.
 * Nothing here logs a name, number, email, token or reply body (debug builds log field names only).
 */
class ProfileApi(
    private val store: AccountStore,
    private val baseUrl: String = BuildConfig.AUTH_BASE_URL,
) {
    suspend fun load(): AuthResult<UserProfile> {
        val r = call("GET", "/users/self", null)
        if (r is Reply.Failed) return AuthResult.Error(r.message)
        r as Reply.Ok
        if (!r.ok) return AuthResult.Error(errorText(r.json) ?: "Couldn't load your profile. Please try again.")
        val json = r.json
        return AuthResult.Ok(
            UserProfile(
                firstName = find(json, FIRST_NAME_KEYS) ?: find(json, FULL_NAME_KEYS).orEmpty(),
                lastName = find(json, LAST_NAME_KEYS).orEmpty(),
                mobile = find(json, MOBILE_KEYS).orEmpty(),
                countryCode = find(json, COUNTRY_CODE_KEYS).orEmpty(),
                email = find(json, EMAIL_KEYS).orEmpty(),
            )
        )
    }

    /** Saves the name; [email] too when given (18 Dec 2026: "email" is in the collection's PATCH body). */
    suspend fun saveName(firstName: String, lastName: String, email: String? = null): AuthResult<Unit> {
        val body = JSONObject().put("firstName", firstName).put("lastName", lastName).put("platform", "android")
        if (email != null) body.put("email", email)
        return done(call("PATCH", "/users/self", body), "Couldn't save your changes. Please try again.")
    }

    /** Soft-deletes the account: by mobile number for phone logins, else by email. */
    suspend fun deleteAccount(profile: UserProfile): AuthResult<Unit> {
        val body = if (profile.mobile.isNotBlank()) {
            JSONObject().put("mobile", profile.mobile).put("countryCode", profile.countryCode.ifBlank { AuthApi.INDIA_CODE })
        } else {
            JSONObject().put("email", profile.email)
        }
        return done(call("DELETE", "/users", body), "Couldn't delete your account. Please try again.")
    }

    /**
     * 18 Dec 2026: FAQs from the Unified App Master service, GET {base}/faq (Bearer token).
     * No example reply in the collection, so the list is the first array of objects in the reply
     * and each item's question / answer are looked up by common names. Inactive items are skipped.
     */
    suspend fun faqs(): AuthResult<List<Faq>> {
        val r = call("GET", "/faq", null)
        if (r is Reply.Failed) return AuthResult.Error(r.message)
        r as Reply.Ok
        if (!r.ok) return AuthResult.Error(errorText(r.json) ?: "Couldn't load the FAQs. Please try again.")
        val items = firstObjectArray(r.json) ?: return AuthResult.Ok(emptyList())
        val list = (0 until items.length()).mapNotNull { i ->
            val o = items.optJSONObject(i) ?: return@mapNotNull null
            if (o.has("isActive") && !o.optBoolean("isActive", true)) return@mapNotNull null
            val q = firstText(o, FAQ_QUESTION_KEYS) ?: return@mapNotNull null
            Faq(q, firstText(o, FAQ_ANSWER_KEYS).orEmpty(), FAQ_ORDER_KEYS.firstNotNullOfOrNull { k -> o.optString(k).toDoubleOrNull() })
        }
        SafeLog.d(TAG, "/faq: ${list.size} FAQs")
        return AuthResult.Ok(list.sortedBy { it.order ?: Double.MAX_VALUE })
    }

    /**
     * 18 Dec 2026: phone app update check, GET {base}/appversion/check?platform=ANDROID&version=<ours>
     * (Bearer token). No example reply in the collection, so the flags are looked up by common
     * names; a newer latest version with no flag counts as an optional update.
     */
    suspend fun checkAppVersion(): AuthResult<AppUpdate> {
        val ours = BuildConfig.VERSION_NAME.substringBefore('-')
        val r = call("GET", "/appversion/check?platform=ANDROID&version=$ours", null)
        if (r is Reply.Failed) return AuthResult.Error(r.message)
        r as Reply.Ok
        if (!r.ok) return AuthResult.Error(errorText(r.json) ?: "Couldn't check for an update.")
        val json = r.json
        val latest = find(json, LATEST_VERSION_KEYS)
        val supported = flag(json, SUPPORTED_KEYS)
        val force = flag(json, FORCE_KEYS) == true || supported == false
        val update = force || flag(json, UPDATE_KEYS) == true ||
            (latest != null && com.boat.cinehead.net.AgentVersionPolicy.compareVersions(ours, latest) < 0)
        SafeLog.d(TAG, "/appversion/check: ours=$ours latest=$latest supported=$supported -> update=$update force=$force")
        return AuthResult.Ok(AppUpdate(update, force, latest, find(json, STORE_URL_KEYS)?.takeIf { it.startsWith("http") || it.startsWith("market:") }))
    }

    /** First array of objects in the reply, searching "data" and a few levels down. */
    private fun firstObjectArray(node: Any?, depth: Int = 0): JSONArray? {
        if (depth > 4) return null
        when (node) {
            is JSONArray -> if (node.length() == 0 || node.optJSONObject(0) != null) return node
            is JSONObject -> for (k in node.keys()) firstObjectArray(node.opt(k), depth + 1)?.let { return it }
        }
        return null
    }

    /** First non-empty text for any of [keys] directly in [o], HTML tags taken out. */
    private fun firstText(o: JSONObject, keys: List<String>): String? = keys.firstNotNullOfOrNull { k ->
        o.optString(k).takeIf { it.isNotBlank() && it != "null" }
    }?.let { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_COMPACT).toString().trim() }?.takeIf { it.isNotEmpty() }

    /** A true/false value for any of [keys] (true/false, "true"/"false", 1/0), or null. */
    private fun flag(json: JSONObject?, keys: Set<String>): Boolean? = when (find(json, keys)?.lowercase()) {
        "true", "1", "yes" -> true
        "false", "0", "no" -> false
        else -> null
    }

    private fun done(r: Reply, fallback: String): AuthResult<Unit> {
        if (r is Reply.Failed) return AuthResult.Error(r.message)
        r as Reply.Ok
        return if (r.ok) AuthResult.Ok(Unit) else AuthResult.Error(errorText(r.json) ?: fallback)
    }

    private sealed class Reply {
        data class Ok(val code: Int, val json: JSONObject?) : Reply() {
            val ok: Boolean get() = code in 200..299 && json?.optBoolean("error", false) != true
        }
        data class Failed(val message: String) : Reply()
    }

    /** Sends with the access token; on 401 renews it once and tries again. */
    private suspend fun call(method: String, path: String, body: JSONObject?): Reply {
        val token = store.accessToken ?: return Reply.Failed(LOGGED_OUT)
        val first = send(method, path, body, token)
        if (first !is Reply.Ok || first.code != 401) return first
        val renewed = refresh() ?: return Reply.Failed(LOGGED_OUT)
        return send(method, path, body, renewed)
    }

    private suspend fun refresh(): String? {
        val refreshToken = store.refreshToken ?: return null
        val r = send("POST", "/auth/refresh", JSONObject().put("refreshToken", refreshToken), null)
        if (r !is Reply.Ok || !r.ok) return null
        val access = find(r.json, ACCESS_KEYS) ?: return null
        return access.takeIf { store.updateTokens(it, find(r.json, REFRESH_KEYS)) }
    }

    private suspend fun send(method: String, path: String, body: JSONObject?, token: String?): Reply =
        withContext(Dispatchers.IO) {
            if (!baseUrl.startsWith("https://")) return@withContext Reply.Failed("Login isn't set up in this build of the app.")
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = method
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    useCaches = false
                    setRequestProperty("Accept", "application/json")
                    if (token != null) setRequestProperty("Authorization", "Bearer $token")
                    if (body != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json")
                    }
                }
                if (body != null) conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                SafeLog.d(TAG, "$method $path -> HTTP $code")
                if (code >= 500) return@withContext Reply.Failed("The server has a problem right now. Please try again later.")
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                SafeLog.d(TAG, "$path reply " + (json?.let { shape(it) } ?: "not JSON (${text.length} chars)"))
                Reply.Ok(code, json)
            } catch (e: IOException) {
                SafeLog.d(TAG, "$method $path -> ${e.javaClass.simpleName}")
                Reply.Failed("No internet connection. Check your connection and try again.")
            } finally {
                conn?.disconnect()
            }
        }

    /** First non-empty value for any of [keys], searching the reply (and "data") a few levels deep. */
    private fun find(node: Any?, keys: Set<String>, depth: Int = 0): String? {
        if (depth > 4) return null
        when (node) {
            is JSONObject -> {
                for (k in node.keys()) {
                    val v = node.opt(k)
                    if (k in keys && v != null && v != JSONObject.NULL && v !is JSONObject && v !is JSONArray) {
                        v.toString().takeIf { it.isNotBlank() && it != "null" }?.let { return it }
                    }
                }
                for (k in node.keys()) find(node.opt(k), keys, depth + 1)?.let { return it }
            }
            is JSONArray -> if (node.length() == 1) return find(node.opt(0), keys, depth + 1)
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

    private fun errorText(json: JSONObject?): String? {
        json ?: return null
        json.optJSONArray("fieldErrors")?.optString(0)?.takeIf { it.isNotBlank() }?.let { return it }
        return json.optString("message").takeIf { it.isNotBlank() && it != "null" }
    }

    companion object {
        private const val TAG = "CineProfile"
        private const val TIMEOUT_MS = 15_000
        const val LOGGED_OUT = "Your login has expired. Please log out and log in again."
        private val FIRST_NAME_KEYS = setOf("firstName", "first_name")
        private val LAST_NAME_KEYS = setOf("lastName", "last_name")
        private val FULL_NAME_KEYS = setOf("name", "fullName", "full_name", "userName")
        private val MOBILE_KEYS = setOf("mobile", "mobileNumber", "mobile_number", "phone")
        private val COUNTRY_CODE_KEYS = setOf("countryCode", "country_code")
        private val EMAIL_KEYS = setOf("email", "emailId", "email_id")
        private val ACCESS_KEYS = setOf("accessToken", "access_token", "token")
        private val REFRESH_KEYS = setOf("refreshToken", "refresh_token")
        private val SAFE_TO_LOG = setOf("message", "type", "status")
        private val FAQ_QUESTION_KEYS = listOf("question", "faqQuestion", "title", "name", "query")
        private val FAQ_ANSWER_KEYS = listOf("answer", "faqAnswer", "description", "content", "reply", "body")
        private val FAQ_ORDER_KEYS = listOf("sequence", "order", "position", "sortOrder", "displayOrder", "priority")
        private val LATEST_VERSION_KEYS = setOf("latestVersion", "latest_version", "currentVersion", "version", "appVersion")
        private val SUPPORTED_KEYS = setOf("isSupported", "supported", "is_supported")
        private val FORCE_KEYS = setOf("isForced", "forceUpdate", "isForceUpdate", "force_update", "isForce", "mandatory", "isMandatory")
        private val UPDATE_KEYS = setOf("updateAvailable", "isUpdateAvailable", "updateRequired", "isUpdateRequired", "needUpdate", "hasUpdate", "update")
        private val STORE_URL_KEYS = setOf("storeUrl", "playStoreUrl", "appUrl", "downloadUrl", "url", "link")
    }
}
