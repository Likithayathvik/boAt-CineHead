package com.boat.cinehead.net

/**
 * Maps tool names - from the on-screen remote buttons and CommandRouter's chat/voice results -
 * onto CineAgent commands, via [RemoteExecutor] so the mapping stays identical whether
 * triggered by touch or by voice/chat.
 */
class ToolDispatcher(
    private val appSettings: AppSettingsStore,
    private val executorProvider: () -> RemoteExecutor?
) {

    suspend fun dispatch(toolName: String, args: Map<String, Any?> = emptyMap()): CommandResult {
        val executor = executorProvider() ?: return CommandResult(false, "Not connected to a projector")
        return when (toolName) {
            "volume_up" -> executor.sendCommand("VOLUME_UP")
            "volume_down" -> executor.sendCommand("VOLUME_DOWN")
            "set_volume" -> setVolume(executor, (args["percent"] as? Number)?.toInt())
            "mute" -> executor.sendCommand("MUTE")
            "unmute" -> executor.sendCommand("UNMUTE")
            "home" -> executor.sendCommand("HOME")
            "back" -> executor.sendCommand("BACK")
            "menu" -> executor.sendCommand("MENU")
            // The projector's own mouse (on/off, same as the IR remote's mouse key); while on,
            // the D-pad moves the cursor and OK clicks.
            "mouse" -> executor.sendCommand("MOUSE_MODE")
            // CineAgent detects which app is in the foreground itself and opens that app's
            // search screen the right way for it - no per-app branching needed here. An
            // optional "query" arg is passed straight through to CineAgent's OPEN_SEARCH -
            // it's only actually used by the YouTube TV and Prime Video branches today (see
            // CommandHandler.handleOpenSearch()); other apps just open the blank search
            // screen regardless of a supplied query. See understanding.docx for why each
            // app needs a different mechanism under the hood (some support it, some
            // genuinely don't - e.g. Hotstar returns UNSUPPORTED_COMMAND, surfaced via
            // CommandResult like any other failure).
            "search" -> executor.sendCommand(
                "OPEN_SEARCH",
                mapOf("query" to ((args["query"] as? String)?.trim().orEmpty()))
            )
            "up" -> executor.sendCommand("DPAD_UP")
            "down" -> executor.sendCommand("DPAD_DOWN")
            "left" -> executor.sendCommand("DPAD_LEFT")
            "right" -> executor.sendCommand("DPAD_RIGHT")
            "ok" -> executor.sendCommand("DPAD_CENTER")
            "power" -> executor.sendCommand("POWER")
            "switch_to_hdmi" -> executor.sendCommand("SELECT_SOURCE", mapOf("source" to "HDMI"))
            "switch_to_usb" -> executor.sendCommand("SELECT_SOURCE", mapOf("source" to "USB"))
            "launch_netflix" -> launchByName(executor, "Netflix", appSettings.netflixPackage, NETFLIX_NAMES)
            "launch_youtube" -> launchByName(executor, "YouTube", appSettings.youtubePackage, YOUTUBE_NAMES)
            "launch_prime_video" -> launchByName(executor, "Prime Video", appSettings.primeVideoPackage, PRIME_VIDEO_NAMES)
            "launch_hotstar" -> launchByName(executor, "Hotstar", appSettings.hotstarPackage, HOTSTAR_NAMES)
            "media_play_pause" -> executor.sendCommand("PLAY_PAUSE")
            "media_next" -> executor.sendCommand("NEXT")
            "media_previous" -> executor.sendCommand("PREVIOUS")
            "media_rewind" -> seekRelative(executor, -SEEK_STEP_MS)
            "media_fast_forward" -> seekRelative(executor, SEEK_STEP_MS)
            "open_settings" -> executor.sendCommand("OPEN_SETTINGS")
            "open_wifi_settings" -> executor.sendCommand("OPEN_WIFI")
            "open_bluetooth_settings" -> executor.sendCommand("OPEN_BLUETOOTH")
            else -> CommandResult(false, "Unknown tool: $toolName")
        }
    }

    /** CineAgent has no relative seek, only SEEK_TO an absolute position - reads the
     *  current position via GET_PLAYBACK_STATE first, then seeks +/- [deltaMs] from there. */
    private suspend fun seekRelative(executor: RemoteExecutor, deltaMs: Long): CommandResult {
        // 25 Nov 2026: one SEEK_BY per press - CineAgent jumps from the position now and adds up
        // quick repeated presses. A CineAgent from before then answers 1002 (unknown command):
        // fall back to reading the position and sending SEEK_TO, as before.
        val result = executor.sendCommand("SEEK_BY", mapOf("delta" to deltaMs))
        if (result.errorCode != UNKNOWN_COMMAND) return result
        val state = executor.query("GET_PLAYBACK_STATE")
            ?: return CommandResult(false, "Could not read the current playback position")
        if (state.optString("status") != "SUCCESS") {
            return CommandResult(false, state.optString("message", "No active media session"))
        }
        val targetPosition = (state.optLong("position", 0L) + deltaMs).coerceAtLeast(0L)
        return executor.sendCommand("SEEK_TO", mapOf("position" to targetPosition))
    }

    /** The projector's apps (name, package) from GET_APPS, kept for the connection it came from. */
    private var installedApps: List<Pair<String, String>>? = null
    private var installedAppsFrom: RemoteExecutor? = null

    private suspend fun installedApps(executor: RemoteExecutor, refresh: Boolean = false): List<Pair<String, String>> {
        if (!refresh && installedAppsFrom === executor) installedApps?.let { return it }
        val reply = executor.query("GET_APPS")
        val list = reply?.optJSONArray("apps")?.let { apps ->
            (0 until apps.length()).mapNotNull { i ->
                val app = apps.optJSONObject(i) ?: return@mapNotNull null
                val name = app.optString("name")
                val pkg = app.optString("package")
                if (name.isBlank() || pkg.isBlank()) null else name to pkg
            }
        } ?: return emptyList()
        installedApps = list
        installedAppsFrom = executor
        return list
    }

    /**
     * 25 Nov 2026: apps are opened by NAME, so no package is hardcoded - the same app ships under
     * different packages on different projectors / ODMs (Netflix: com.netflix.mediaclient on the
     * E1, com.netflix.ninja on the F1). The projector's own app list (GET_APPS, read once per
     * connection) gives the package for that name on that projector:
     *  1. a package typed in Settings (optional, empty by default) is tried first;
     *  2. an app whose name is exactly one of [names] (E1: "Netflix", "YouTube", "Prime Video");
     *  3. else an app whose name contains one of them, shortest name first ("Hotstar" ->
     *     "JioHotstar") - never one that is a different app of the same brand ("YouTube Music",
     *     "YouTube Kids") unless that word was asked for.
     * If OPEN_APP then says "not installed", the list is read again once and the lookup retried.
     */
    private suspend fun launchByName(
        executor: RemoteExecutor,
        friendlyName: String,
        overridePackage: String,
        names: List<String>
    ): CommandResult {
        if (overridePackage.isNotBlank()) {
            val result = executor.sendCommand("OPEN_APP", mapOf("package" to overridePackage))
            if (result.success) return CommandResult(true, "$friendlyName launched ($overridePackage)")
            if (result.errorCode != CineAgentErrorCodes.APP_NOT_INSTALLED) return result
        }
        for (refresh in listOf(false, true)) {
            val pkg = findApp(installedApps(executor, refresh), names) ?: continue
            val result = executor.sendCommand("OPEN_APP", mapOf("package" to pkg))
            if (result.success) return CommandResult(true, "$friendlyName launched ($pkg)")
            if (result.errorCode != CineAgentErrorCodes.APP_NOT_INSTALLED) return result
        }
        return CommandResult(false, "$friendlyName is not installed on this projector", CineAgentErrorCodes.APP_NOT_INSTALLED)
    }

    private fun findApp(apps: List<Pair<String, String>>, names: List<String>): String? {
        val wanted = names.map(::normalise)
        apps.firstOrNull { (name, _) -> normalise(name) in wanted }?.let { return it.second }
        return apps
            .filter { (name, _) ->
                val n = normalise(name)
                wanted.any { w -> w in n && OTHER_APP_WORDS.none { it in n && it !in w } }
            }
            .minByOrNull { it.first.length }?.second
    }

    private fun normalise(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Takes a 0-100 percentage - CineAgent's SET_VOLUME already operates directly in
     * percent, so unlike the old ADB path there's no per-device max-index conversion needed.
     */
    private suspend fun setVolume(executor: RemoteExecutor, percent: Int?): CommandResult {
        if (percent == null) return CommandResult(false, "set_volume requires a 'percent' argument (0-100)")
        val clampedPercent = percent.coerceIn(0, 100)
        val result = executor.setVolumeIndex(clampedPercent)
        // data kept: the reply carries the new level (live sync, 4 Dec 2026).
        return if (result.success) CommandResult(true, "Volume set to $clampedPercent%", data = result.data) else result
    }

    companion object {
        /** How far media_rewind/media_fast_forward move the playback position per tap. */
        private const val SEEK_STEP_MS = 10_000L
        /** CineAgent's "unknown command" error: that build has no SEEK_BY. */
        private const val UNKNOWN_COMMAND = 1002

        // App names (as shown on the projector) per Quick Launch button - names, not packages.
        // E1 (25 Nov 2026): "Netflix", "YouTube", "Prime Video", "JioHotstar".
        private val NETFLIX_NAMES = listOf("Netflix")
        private val YOUTUBE_NAMES = listOf("YouTube", "YouTube for Android TV")
        private val PRIME_VIDEO_NAMES = listOf("Prime Video", "Amazon Prime Video")
        private val HOTSTAR_NAMES = listOf("JioHotstar", "Hotstar", "Disney+ Hotstar")
        /** Words that make a same-brand name a different app (E1 has "YouTube Music", "Amazon Music"). */
        private val OTHER_APP_WORDS = listOf("music", "kids")
    }
}
