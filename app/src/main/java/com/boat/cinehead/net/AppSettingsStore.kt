package com.boat.cinehead.net

import android.content.Context
import android.content.SharedPreferences

/** Optional package overrides per Quick Launch app (Settings). Empty by default since 25 Nov 2026:
 *  apps are found by name on the projector (ToolDispatcher.launchByName); a package typed here is
 *  only tried first. */
class AppSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    var netflixPackage: String
        get() = prefs.getString("netflix_package", "").orEmpty()
        set(v) = prefs.edit().putString("netflix_package", v).apply()

    var youtubePackage: String
        get() = prefs.getString("youtube_package", "").orEmpty()
        set(v) = prefs.edit().putString("youtube_package", v).apply()

    var primeVideoPackage: String
        get() = prefs.getString("prime_video_package", "").orEmpty()
        set(v) = prefs.edit().putString("prime_video_package", v).apply()

    var hotstarPackage: String
        get() = prefs.getString("hotstar_package", "").orEmpty()
        set(v) = prefs.edit().putString("hotstar_package", v).apply()

    /** Settings > App > Appearance (Figma Dark / Light colour modes). Dark by default. */
    var darkTheme: Boolean
        get() = prefs.getBoolean("dark_theme", true)
        set(v) = prefs.edit().putBoolean("dark_theme", v).apply()
}
