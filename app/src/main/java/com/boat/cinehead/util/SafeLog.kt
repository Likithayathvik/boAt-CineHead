package com.boat.cinehead.util

import android.util.Log
import com.boat.cinehead.BuildConfig
import org.json.JSONObject

/**
 * Security step 4: the one place for log lines that could grow private data.
 * Rule for every log line in this app: no keys, passwords, Wi-Fi names, typed or spoken text,
 * serial numbers, or the content of a projector reply.
 */
object SafeLog {
    /** Debug detail: written only by debug builds; a release build writes nothing. */
    fun d(tag: String, message: String) {
        if (BuildConfig.DEBUG) Log.d(tag, message)
    }

    /** A projector reply reduced to what is safe to log: its status and error code only. */
    fun reply(response: JSONObject?): String {
        if (response == null) return "reply=none"
        val code = if (response.has("errorCode")) " errorCode=${response.optInt("errorCode")}" else ""
        return "status=${response.optString("status", "?")}$code"
    }
}
