package com.boat.cinehead.ui.remote

import com.boat.cinehead.util.SafeLog
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boat.cinehead.net.AppSettingsStore
import com.boat.cinehead.net.CineAgentErrorCodes
import com.boat.cinehead.net.CommandResult
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.net.FocusedTextField
import com.boat.cinehead.net.ProjectorConnectionManager
import com.boat.cinehead.net.ToolDispatcher
import com.boat.cinehead.net.VolumeInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class ChatMessage(val text: String, val isUser: Boolean)

/** What Keyboard Mode should currently show, or null to hide it. Keyboard Mode only ever opens
 *  after the phone's Search button opened a search screen on the projector - a field focused
 *  on its own (a login or password box) never brings it up.
 *  - [FieldFocused]: once open, CineAgent reports a real focused search field (Hotstar's
 *    EditText, ...). "Send" goes to SEND_TEXT (accessibility ACTION_SET_TEXT).
 *  - [SearchQuery]: once open, the app's search has no field the projector can report as
 *    focused (YouTube TV). "Send" types with SEND_TEXT or re-fires OPEN_SEARCH with the query,
 *    which CineAgent turns into the search_query= deep link. */
sealed class KeyboardMode {
    data class FieldFocused(val field: FocusedTextField) : KeyboardMode()
    data object SearchQuery : KeyboardMode()
}

data class AppPackageSettings(
    val netflix: String,
    val youtube: String,
    val primeVideo: String,
    val hotstar: String,
)

private const val TAG = "RemoteViewModel"
private const val TIMING_TAG = com.boat.cinehead.net.ble.BleTransport.TIMING_TAG
private val VOLUME_REFRESH_TOOLS = setOf("volume_up", "volume_down", "set_volume", "mute", "unmute")

// Retry window covers the projector waking from screensaver before its power dialog renders;
// the disconnect delay is the fixed tail wait after a successful command. Best case (dialog
// was already up) totals ~15s, worst case (retries exhaust the window) ~20s.
private const val POWER_RETRY_WINDOW_MS = 5_000L
private const val POWER_RETRY_INTERVAL_MS = 1_000L
private const val POWER_OFF_DISCONNECT_DELAY_MS = 15_000L
/** How long after the projector's power menu opens a link drop still counts as "powered off". */
private const val POWER_MENU_WAIT_MS = 60_000L

// GET_DEVICE_INFO used to be a single attempt on every (re)connect - fine most of the time,
// but a quick app relaunch (kill + reopen within a second or two, e.g. from recents) forces a
// brand new TCP connect right as this runs, and that first attempt can lose the race (timeout,
// or the connection isn't fully settled yet) and silently fall back to showing USB with no
// retry and no visible error. Retried a few times, short-interval, before giving up - still
// bounded, so a genuinely unreachable projector doesn't hang the Remote screen.
private const val DEVICE_CAPABILITIES_MAX_ATTEMPTS = 3
private const val DEVICE_CAPABILITIES_RETRY_INTERVAL_MS = 700L

// After the Search button opens YouTube TV's (empty) search screen, how long to let the
// projector render it before the phone brings up Keyboard Mode for the query. Matches the
// flow confirmed live: fire OPEN_SEARCH -> ~2s -> Keyboard Mode -> type -> Send re-fires
// OPEN_SEARCH{query}.
private const val SEARCH_KEYBOARD_OPEN_DELAY_MS = 2_000L

/** Maps CommandRouter's canonical platform/app names (SEARCH and OPEN_APP results) to the existing
 *  launch_X tools ToolDispatcher already supports. */
private val PLATFORM_LAUNCH_TOOLS = mapOf(
    "YOUTUBE" to "launch_youtube",
    "JIO_HOTSTAR" to "launch_hotstar",
    "NETFLIX" to "launch_netflix",
    "AMAZON_PRIME_VIDEO" to "launch_prime_video",
)

/** How long to wait after launching an OTT app (Netflix, YouTube, Prime Video, Hotstar) before
 *  firing the search. 13 Nov 2026: raised from 3 s to 8 s (6 s first, still too short at times) - on the E1 a cold Netflix was still on
 *  its splash screen at 3 s, so the search was refused ("No foreground application detected"). */
private const val SEARCH_APP_LAUNCH_WAIT_MS = 8000L

class RemoteViewModel(
    private val connectionManager: ProjectorConnectionManager,
    private val appSettingsStore: AppSettingsStore
) : ViewModel() {

    val connectionState: StateFlow<ConnectionState> = connectionManager.state

    fun projectorName(): String? = connectionManager.connectedDeviceName

    /** The only thing that opens Keyboard Mode: set by [runSearch] after CineAgent opens an
     *  in-app search screen, so the user can type from the phone instead of the projector's
     *  on-screen keyboard. Cleared only on Back or on disconnect - sending a search keeps it open. */
    private val _searchKeyboardVisible = MutableStateFlow(false)

    /** From the last OPEN_SEARCH response: true when the app exposes no typeable field and
     *  needs the query as a search_query= deep link (YouTube TV); false when we should type
     *  into its focused field via SEND_TEXT (Hotstar, and anything else). */
    private var lastSearchAcceptsQuery = false

    /** The single source RemoteScreen observes to decide whether - and which kind of -
     *  Keyboard Mode to show. Hidden unless the phone's Search opened it; while open, a
     *  genuinely focused field wins over the plain search entry, so an app that exposes a
     *  focusable search box gets the SEND_TEXT path. */
    val keyboardMode: StateFlow<KeyboardMode?> =
        combine(connectionManager.focusedTextField, _searchKeyboardVisible) { field, searchVisible ->
            when {
                !searchVisible -> null
                field != null -> KeyboardMode.FieldFocused(field)
                else -> KeyboardMode.SearchQuery
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _isSendingText = MutableStateFlow(false)
    val isSendingText: StateFlow<Boolean> = _isSendingText

    private val toolDispatcher = ToolDispatcher(appSettingsStore) { connectionManager.executor }

    private val _volume = MutableStateFlow<VolumeInfo?>(null)
    val volume: StateFlow<VolumeInfo?> = _volume

    /** CineAgent has no GET_MUTE_STATE query, so this is tracked locally from the mute/unmute
     *  button itself (toggled on each press) - the mute button uses this to decide which of
     *  CineAgent's two commands to send, instead of always sending MUTE. */
    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted

    /** True from the moment Power is pressed until the post-power-off disconnect fires -
     *  the projector itself takes a few seconds to click through its power dialog and shut
     *  down, so the screen needs to show that as in-progress rather than looking frozen. */
    /** Until when (elapsedRealtime) the projector's own power menu counts as open after a POWER
     *  key from the signed CineAgent - a link drop before then means it was switched off. */
    private var powerMenuOpenUntil = 0L
    private val _isPoweringOff = MutableStateFlow(false)
    val isPoweringOff: StateFlow<Boolean> = _isPoweringOff

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages

    private val _isSending = MutableStateFlow(false)
    val isSending: StateFlow<Boolean> = _isSending

    /** Some projector models (F1, F1 Pro) don't support USB as a source at all, so the remote
     *  hides that button rather than offering a control that always fails - refreshed from
     *  CineAgent's GET_DEVICE_INFO on every (re)connect, retried a few times before giving up
     *  (see [refreshDeviceCapabilities]). Defaults to true (shown) and stays true only if every
     *  attempt fails or the field is missing (e.g. an older CineAgent build on the projector
     *  that predates this field) - never hides USB on a guess. */
    /** Whether the projector is on Wi-Fi (CineAgent's WIFI_STATUS); null until known. */
    private val _projectorOnWifi = MutableStateFlow<Boolean?>(null)
    val projectorOnWifi: StateFlow<Boolean?> = _projectorOnWifi

    /** Offer Wi-Fi setup once per remote session, the first time the projector is found offline. */
    private val _showWifiPrompt = MutableStateFlow(false)
    val showWifiPrompt: StateFlow<Boolean> = _showWifiPrompt
    private var wifiPromptOffered = false

    /** Re-reads the projector's Wi-Fi state, e.g. on connect and when back from Wi-Fi setup. */
    fun refreshProjectorWifi() {
        viewModelScope.launch {
            val response = connectionManager.executor?.query("WIFI_STATUS") ?: return@launch
            if (response.optString("status") != "SUCCESS") return@launch
            val onWifi = response.optBoolean("connected")
            _projectorOnWifi.value = onWifi
            if (!onWifi && !wifiPromptOffered) {
                wifiPromptOffered = true
                _showWifiPrompt.value = true
            }
        }
    }

    fun dismissWifiPrompt() {
        _showWifiPrompt.value = false
    }

    private val _usbSupported = MutableStateFlow(true)
    val usbSupported: StateFlow<Boolean> = _usbSupported

    /** F1 / F1 Pro map Menu to a recents action their launcher has no surface for, so it does
     *  nothing there - CineAgent reports this via GET_DEVICE_INFO's `menuSupported` and the
     *  remote hides the Menu button, exactly like [_usbSupported]. Defaults to true (shown) and
     *  only goes false on an explicit `menuSupported=false` from a CineAgent build new enough to
     *  send the field - an older build that omits it leaves Menu visible. */
    private val _menuSupported = MutableStateFlow(true)
    val menuSupported: StateFlow<Boolean> = _menuSupported

    /** The projector's own mouse mode (signed CineAgent on firmware with the IR mouse, e.g. E1).
     *  Unlike Menu/USB this defaults to false (hidden): only a CineAgent that sends
     *  `mouseSupported=true` can do it, older builds don't know the command. */
    private val _mouseSupported = MutableStateFlow(false)
    val mouseSupported: StateFlow<Boolean> = _mouseSupported

    /** Projector's mouse mode on/off (1 Dec 2026): from GET_DEVICE_INFO's mouseOn on connect, kept
     *  live by CineAgent's MOUSE_MODE_CHANGED push, so the IR remote's mouse key shows here too. */
    private val _mouseOn = MutableStateFlow(false)
    val mouseOn: StateFlow<Boolean> = _mouseOn

    /** Whether the connected projector runs CineAgent signed with its own platform key (E1:
     *  key codes, direct Wi-Fi) or the normal way (accessibility, Wi-Fi Helper), as CineAgent
     *  detects on the projector and reports in GET_DEVICE_INFO at connect. CineAgent chooses the
     *  method for each command itself; the phone uses this only to adapt what it shows. Older
     *  CineAgent builds don't send it - false. */
    private val _projectorSigned = MutableStateFlow(false)
    val projectorSigned: StateFlow<Boolean> = _projectorSigned

    /** What the Play/Pause button shows: true = playing (Pause icon). Read from the projector
     *  on connect (GET_PLAYBACK_STATE) and kept live by its PLAYBACK_CHANGED push, so the IR
     *  remote or the app pausing by itself shows here too. A tap flips it at once; the push
     *  then confirms or corrects it. */
    private val PLAY_STATE_CONFIRM_MS = 1_500L
    private val _isPlaying = MutableStateFlow(true)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    /** Next / Previous greyed out when the app on the projector can't do them (27 Nov 2026,
     *  e.g. Prime Video: no next, previous or seek). From PLAYBACK_CHANGED and, on connect,
     *  GET_PLAYBACK_STATE; enabled when the projector doesn't say. */
    private val _canNext = MutableStateFlow(true)
    val canNext: StateFlow<Boolean> = _canNext
    private val _canPrevious = MutableStateFlow(true)
    val canPrevious: StateFlow<Boolean> = _canPrevious

    /** False when the app on the projector takes no seek (Prime Video): Fast forward / Rewind
     *  then work like the IR remote's Right / Left, and holding them holds the key (KEY_HOLD)
     *  so the app speeds its scrubbing up (1x, 2x, 3x...) like a held IR key. */
    private val _canSeek = MutableStateFlow(true)
    val canSeek: StateFlow<Boolean> = _canSeek

    /** Lens focus buttons (F+ / F- next to Quick Launch), shown when the projector says
     *  focusSupported (E1, signed CineAgent). */
    private val _focusSupported = MutableStateFlow(false)
    val focusSupported: StateFlow<Boolean> = _focusSupported

    /** F+ / F- pressed (true) or let go (false): the projector holds the IR focus key meanwhile,
     *  so the motor turns as long as the finger is down; a tap is a short IR-like step. */
    fun holdFocusKey(plus: Boolean, down: Boolean) = holdKey(if (plus) "FOCUS_PLUS" else "FOCUS_MINUS", down)

    /** Fast forward / Rewind held down (true) or let go (false), in an app without seek. */
    fun holdSeekKey(forward: Boolean, down: Boolean) = holdKey(if (forward) "DPAD_RIGHT" else "DPAD_LEFT", down)

    /** 10 Dec 2026: a D-pad arrow held down (true) or let go (false) - the projector holds the
     *  key like the IR remote (a game keeps moving); a tap still goes through pressButton. */
    fun holdDpadKey(key: String, down: Boolean) = holdKey(key, down)

    /** 10 Dec 2026: OK held down (true) or let go (false) - the projector holds OK like the IR
     *  remote, so the app on screen sees a long press. A projector app from before this change
     *  answers "Unsupported key": then one ordinary OK is sent instead, nothing is shown. */
    fun holdOkKey(down: Boolean) = holdKey("DPAD_CENTER", down) { message ->
        if (message.contains("Unsupported key")) { pressButton("ok", "OK"); true } else false
    }

    private fun holdKey(key: String, down: Boolean, onStartFailed: (message: String) -> Boolean = { false }) {
        Log.i(TIMING_TAG, "HOLD key=$key ${if (down) "start" else "stop"}")
        viewModelScope.launch {
            val executor = connectionManager.executor ?: return@launch
            val result = executor.sendCommand("KEY_HOLD", mapOf("key" to key, "action" to if (down) "start" else "stop"))
            if (!result.success && down && onStartFailed(result.message)) return@launch
            // A tap that a newer one replaced is no error to show (same rule as the buttons).
            if (!result.success && down && result.errorCode != CineAgentErrorCodes.COMMAND_DROPPED) {
                _statusMessage.value = result.message
            }
        }
    }

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage

    /** Popup shown when CommandRouter can't map a chat/voice command to a supported action. */
    private val _actionPopup = MutableStateFlow<String?>(null)
    val actionPopup: StateFlow<String?> = _actionPopup

    init {
        viewModelScope.launch {
            connectionState.collect { state ->
                // The projector's power menu was open and the link ended: the connection
                // manager has already ended it quietly (see expectPowerOff) - just say so.
                if (state is ConnectionState.Disconnected && SystemClock.elapsedRealtime() < powerMenuOpenUntil) {
                    powerMenuOpenUntil = 0L
                    SafeLog.d(TAG, "link ended while the projector's power menu was open - powered off")
                    _searchKeyboardVisible.value = false
                    _statusMessage.value = "Projector powered off"
                }
                if (state is ConnectionState.Connected) {
                    SafeLog.d(TAG, "connectionState -> Connected(${state.deviceName}); refreshing volume + capabilities")
                    refreshVolume()
                    // No GET_MUTE_STATE in CineAgent's protocol - a 0% reading on connect is
                    // taken as "already muted" so the first press unmutes rather than re-muting.
                    _isMuted.value = _volume.value?.current == 0
                    refreshDeviceCapabilities()
                    refreshPlaybackState()
                    refreshProjectorWifi()
                }
            }
        }
        viewModelScope.launch {
            // Volume changed on the projector itself (physical remote): show the new level, and
            // the mute icon by the same 0% rule as on connect.
            connectionManager.playbackChanged.collect { info ->
                SafeLog.d(TAG, "PLAYBACK_CHANGED $info")
                _isPlaying.value = info.playing
                _canNext.value = info.canNext
                _canPrevious.value = info.canPrevious
                _canSeek.value = info.canSeek
            }
        }
        viewModelScope.launch {
            // Mouse mode turned on/off on the projector - by our button or the IR remote's key.
            connectionManager.mouseModeChanged.collect { on ->
                SafeLog.d(TAG, "MOUSE_MODE_CHANGED on=$on")
                _mouseOn.value = on
            }
        }
        viewModelScope.launch {
            // Volume changed on the projector (IR remote): shown at once, every step (live sync).
            connectionManager.volumeChanged.collect { info -> showVolume(info) }
        }
    }

    /** Returns the send job, so a held button (D-pad / volume) can wait for each reply before
     *  repeating - keeps the projector in step with the finger, no queue pile-up. */
    fun pressButton(toolName: String, label: String): Job {
        val tappedAt = SystemClock.elapsedRealtime()
        Log.i(TIMING_TAG, "TAP button=\"$label\" tool=$toolName")
        if (toolName == "power") {
            _isPoweringOff.value = true
            return viewModelScope.launch { powerOff() }
        }
        if (toolName == "search") {
            return viewModelScope.launch { runSearch() }
        }
        if (toolName == "mouse") {
            // Flip at once; CineAgent's MOUSE_MODE_CHANGED then confirms (or corrects) it.
            _mouseOn.value = !_mouseOn.value
        }
        if (toolName == "media_play_pause") {
            _isPlaying.value = !_isPlaying.value
            // If the app ignored the press no PLAYBACK_CHANGED comes - read the real state back.
            viewModelScope.launch {
                delay(PLAY_STATE_CONFIRM_MS)
                refreshPlaybackState()
            }
        }
        return viewModelScope.launch {
            // The remote's single Mute button toggles CineAgent's separate MUTE/UNMUTE
            // commands - without this, repeated presses just re-sent MUTE and the projector
            // never unmuted. The state flips here, at the tap (this runs on the main thread
            // before the first suspension), not after the reply: flipping on the reply let a
            // quick double tap read the old state twice and send MUTE, MUTE - the button
            // showed unmuted while the projector stayed muted.
            val muting = !_isMuted.value
            val effectiveTool = if (toolName == "mute") {
                _isMuted.value = muting
                if (muting) "mute" else "unmute"
            } else {
                toolName
            }
            // 17 Dec 2026: after a voice "mute" (volume set to 0, see volumeBeforeVoiceMute) the
            // projector is not muted, so its UNMUTE has nothing to restore - the button puts the
            // saved level back instead, like voice "unmute" does.
            val saved = volumeBeforeVoiceMute
            val result = if (effectiveTool == "unmute" && saved != null) {
                runTool("set_volume", mapOf("percent" to saved), "button \"$label\"", tappedAt)
                    .also { if (it.success) volumeBeforeVoiceMute = null }
            } else {
                runTool(effectiveTool, emptyMap(), "button \"$label\"", tappedAt)
            }
            // Failed (or dropped) - put the button back, unless a later tap already moved it.
            if (toolName == "mute" && !result.success && _isMuted.value == muting) {
                _isMuted.value = !muting
            }
        }
    }

    /**
     * CineAgent's POWER command opens the projector's Lockdown/Power off/Restart dialog and
     * clicks "Power off" itself, but only gets one attempt at finding that on-screen text. If
     * the projector was asleep, waking the display before the dialog can even render takes
     * over a second on its own, and CineAgent's single attempt can fire before it's there -
     * failing with "Power off option not found on screen". Rather than teach CineAgent to
     * poll, retry the whole command from here until it succeeds or [POWER_RETRY_WINDOW_MS]
     * runs out, all while the "Powering off…" overlay is already covering the screen.
     */
    private suspend fun powerOff() {
        val executor = connectionManager.executor
        if (executor == null || !executor.isConnected) {
            _isPoweringOff.value = false
            _statusMessage.value = "Not connected to a projector"
            return
        }

        val deadline = System.currentTimeMillis() + POWER_RETRY_WINDOW_MS
        var result = toolDispatcher.dispatch("power")
        while (!result.success && System.currentTimeMillis() < deadline) {
            delay(POWER_RETRY_INTERVAL_MS)
            result = toolDispatcher.dispatch("power")
        }

        if (!result.success) {
            _isPoweringOff.value = false
            _statusMessage.value = "Failed: ${result.message}"
            return
        }
        // Signed CineAgent (27 Nov 2026) presses the projector's real Power key, like the IR
        // remote: the projector shows its own Power off / Restart menu and waits for OK. Stay
        // connected so the D-pad/OK can answer it; the link drops by itself once it powers off.
        if (result.data?.optBoolean("powerMenu", false) == true) {
            powerMenuOpenUntil = SystemClock.elapsedRealtime() + POWER_MENU_WAIT_MS
            connectionManager.expectPowerOff(POWER_MENU_WAIT_MS)
            _isPoweringOff.value = false
            _statusMessage.value = "Press OK to power off the projector"
            return
        }
        delay(POWER_OFF_DISCONNECT_DELAY_MS)
        // Not the user's Disconnect: keep Key #2 so the phone reconnects without discovering
        // again once the projector is switched back on.
        connectionManager.disconnect()
        _isPoweringOff.value = false
        _searchKeyboardVisible.value = false
    }

    /** [source]/[startedAt]: what triggered the action and when (tap, or the recognised voice
     *  text), for the CineTiming line logged once the projector's reply is in. */
    private suspend fun runTool(
        toolName: String,
        args: Map<String, Any?>,
        source: String = "app",
        startedAt: Long = SystemClock.elapsedRealtime()
    ): CommandResult {
        val result = toolDispatcher.dispatch(toolName, args)
        Log.i(
            TIMING_TAG,
            "ACTION source=$source tool=$toolName ok=${result.success} " +
                "elapsed=${SystemClock.elapsedRealtime() - startedAt}"
        )
        // A dropped tap was replaced by a newer one on purpose - nothing to tell the user.
        if (!result.success && result.errorCode != CineAgentErrorCodes.COMMAND_DROPPED) {
            _statusMessage.value = result.message
        }
        if (toolName in VOLUME_REFRESH_TOOLS && result.success) showVolumeFromReply(result)
        return result
    }

    /**
     * Search button. Sends OPEN_SEARCH with no query - CineAgent opens whichever app is
     * foreground on the projector to its own search screen. If that app is one where the
     * phone has to supply the query itself (YouTube TV: CineAgent replies `acceptsQuery=true`),
     * wait for its search screen to render, then raise Keyboard Mode - [sendSearchQuery]
     * re-fires OPEN_SEARCH with whatever the user types. Every other app just gets its search
     * screen opened, exactly as before.
     */
    private suspend fun runSearch() {
        val executor = connectionManager.executor ?: run {
            _statusMessage.value = "Not connected to a projector"
            return
        }
        val response = executor.query("OPEN_SEARCH")
        val status = response?.optString("status").orEmpty()
        if (status != "SUCCESS" && status != "OK") {
            _statusMessage.value = response?.optString("message")?.ifBlank { null } ?: "Search is not available here"
            return
        }
        lastSearchAcceptsQuery = response?.optBoolean("acceptsQuery", false) == true

        // CineAgent opened *some* in-app search screen - in any app, not gated on acceptsQuery.
        // Bring up Keyboard Mode from the phone so the user can type here instead of on the
        // projector's on-screen keyboard. [keyboardMode] picks the FieldFocused variant if the
        // search box reports focus by then, SearchQuery otherwise.
        delay(SEARCH_KEYBOARD_OPEN_DELAY_MS)
        _searchKeyboardVisible.value = true
    }

    /** Keyboard Mode "Send" for the timer-driven [KeyboardMode.SearchQuery] variant. When the
     *  last OPEN_SEARCH flagged acceptsQuery (YouTube TV) it re-fires OPEN_SEARCH with the
     *  query, which CineAgent turns into a search_query= deep link. Otherwise (Hotstar, ...)
     *  it types straight into the focused field with SEND_TEXT, falling back to the deep-link
     *  form if that's rejected. Keyboard Mode stays open afterwards. */
    fun sendSearchQuery(text: String) {
        val query = text.trim()
        if (query.isBlank()) return
        viewModelScope.launch {
            _isSendingText.value = true
            val executor = connectionManager.executor
            var result = if (lastSearchAcceptsQuery) null
                         else executor?.sendCommand("SEND_TEXT", mapOf("text" to query))
            if (result?.success != true) {
                result = executor?.sendCommand("OPEN_SEARCH", mapOf("query" to query))
            }
            if (result?.success != true) {
                _statusMessage.value = "Search failed: ${result?.message ?: "not connected"}"
            }
            _isSendingText.value = false
            // Deliberately stays in Keyboard Mode so the user can refine or send another search
            // (voice or typed) - it only closes via Back (cancelSearchKeyboard) or disconnect.
        }
    }

    /** Back out of Keyboard Mode (either variant) without sending anything. */
    fun cancelSearchKeyboard() {
        _searchKeyboardVisible.value = false
    }

    /**
     * 4 Dec 2026 (user): live sync with ONE command per tap. CineAgent's ack to a volume command
     * carries the new level (current/maximum), so the screen updates from that reply at once -
     * every step, no GET_VOLUME. Older CineAgent (ack without a level): one GET_VOLUME instead.
     */
    private suspend fun showVolumeFromReply(result: CommandResult) {
        val reply = result.data
        if (reply != null && reply.has("current")) {
            showVolume(VolumeInfo(current = reply.optInt("current"), max = reply.optInt("maximum", 100)))
        } else {
            refreshVolume()
        }
    }

    private fun showVolume(info: VolumeInfo) {
        _volume.value = info
        _isMuted.value = info.current == 0
        if (info.current > 0) volumeBeforeVoiceMute = null
    }

    private suspend fun refreshVolume() {
        val executor = connectionManager.executor ?: return
        val info = executor.getVolume()
        if (info != null) {
            _volume.value = info
            if (info.current > 0) volumeBeforeVoiceMute = null
        }
    }

    /**
     * Router v5 (30 Nov 2026): voice "mute" / "turn off sound" comes as SET_VOLUME 0, not MUTE,
     * so the projector is never muted and CineAgent's UNMUTE has nothing to restore (phone test:
     * volume 7 -> "mute" -> 0 -> "unmute" stayed 0). The handoff leaves the previous volume to the
     * host app: it is kept here (percent) and set back on UNMUTE. Cleared once the volume goes
     * above 0 any other way, so a later "unmute" never jumps back to an old level.
     */
    @Volatile private var volumeBeforeVoiceMute: Int? = null

    /** Current projector volume in percent (fresh read, else the last known), or null. */
    private suspend fun currentVolumePercent(): Int? {
        val info = connectionManager.executor?.getVolume() ?: _volume.value ?: return null
        if (info.max <= 0) return null
        return (info.current * 100.0 / info.max).roundToInt()
    }

    /** The Play/Pause icon on connect: PAUSED/STOPPED shows Play; anything else (playing,
     *  buffering, no session) keeps the Pause icon as before. */
    private suspend fun refreshPlaybackState() {
        val response = connectionManager.executor?.query("GET_PLAYBACK_STATE") ?: return
        if (response.optString("status") != "SUCCESS") {
            // Nothing playing (home screen...): nothing to grey out.
            _canNext.value = true
            _canPrevious.value = true
            _canSeek.value = true
            return
        }
        val state = response.optString("state")
        // UNKNOWN: an app without a media session (ETV Win) - its state can't be read, so the
        // icon keeps following the taps.
        if (state != "UNKNOWN") _isPlaying.value = state != "PAUSED" && state != "STOPPED"
        _canNext.value = response.optBoolean("canNext", true)
        _canPrevious.value = response.optBoolean("canPrevious", true)
        _canSeek.value = response.optBoolean("canSeek", true)
    }

    private suspend fun refreshDeviceCapabilities() {
        repeat(DEVICE_CAPABILITIES_MAX_ATTEMPTS) { attempt ->
            val executor = connectionManager.executor
            if (executor == null) {
                Log.w(TAG, "refreshDeviceCapabilities attempt ${attempt + 1}: no executor (not connected), aborting")
                return
            }
            val response = executor.query("GET_DEVICE_INFO")
            SafeLog.d(TAG, "refreshDeviceCapabilities attempt ${attempt + 1}/$DEVICE_CAPABILITIES_MAX_ATTEMPTS: ${SafeLog.reply(response)}")
            if (response != null && response.optString("status") == "SUCCESS") {
                val usbSupported = response.optBoolean("usbSupported", true)
                val menuSupported = response.optBoolean("menuSupported", true)
                SafeLog.d(TAG, "refreshDeviceCapabilities: usbSupported=$usbSupported (field present=${response.has("usbSupported")}), menuSupported=$menuSupported (field present=${response.has("menuSupported")})")
                _usbSupported.value = usbSupported
                _menuSupported.value = menuSupported
                _mouseSupported.value = response.optBoolean("mouseSupported", false)
                if (response.has("mouseOn")) _mouseOn.value = response.optBoolean("mouseOn")
                _focusSupported.value = response.optBoolean("focusSupported", false)
                _projectorSigned.value = response.optBoolean("platformSigned", false)
                Log.i(TAG, "Projector build: ${if (_projectorSigned.value) "signed" else "normal"}")
                connectionManager.setEqualizerType(
                    response.optString("equalizer", ProjectorConnectionManager.EQUALIZER_NXP)
                )
                return
            }
            if (attempt < DEVICE_CAPABILITIES_MAX_ATTEMPTS - 1) {
                delay(DEVICE_CAPABILITIES_RETRY_INTERVAL_MS)
            } else {
                Log.w(TAG, "refreshDeviceCapabilities: all $DEVICE_CAPABILITIES_MAX_ATTEMPTS attempts failed, leaving usbSupported=${_usbSupported.value}")
            }
        }
    }

    /**
     * Called when user clicks Send (text) or finishes speaking (mic). Routes free-text chat/voice input entirely on-device via CommandRouter - no network
     * call, no server, no GCP dependency. See router/CommandRouter.java for the classifier
     * itself.
     */
    fun sendChat(text: String, otherGuesses: List<String> = emptyList()) {
        if (text.isBlank()) return
        val receivedAt = SystemClock.elapsedRealtime()
        // Never log what the user said (privacy): only its length, for the timing report.
        Log.i(TIMING_TAG, "VOICE len=${text.length} otherGuesses=${otherGuesses.size}")
        val source = "voice"
        viewModelScope.launch {
            // Add user message to chat immediately
            // 10 Dec 2026: shown as understood ("volume 220" from speech -> "volume to 20").
            _chatMessages.value = _chatMessages.value + ChatMessage(com.boat.cinehead.router.CommandRouter.displayText(text), isUser = true)
            _isSending.value = true

            var result = com.boat.cinehead.router.CommandRouter.route(text)
            // Step 4 (1 Dec 2026): the best guess isn't a command we know ("open natural") -
            // try speech recognition's other guesses ("open netflix") before giving up.
            if (result.id == 0) {
                for (guess in otherGuesses) {
                    val r = com.boat.cinehead.router.CommandRouter.route(guess)
                    if (r.id != 0) {
                        Log.i(TAG, "command understood from another speech guess")
                        result = r
                        break
                    }
                }
            }
            when (result.id) {
                1 -> {
                    val percent = result.value
                    if (percent != null) {
                        if (percent == 0) {
                            // Voice mute: remember the level for "unmute" (see volumeBeforeVoiceMute).
                            val before = currentVolumePercent()
                            if (before != null && before > 0) volumeBeforeVoiceMute = before
                        }
                        runTool("set_volume", mapOf("percent" to percent), source, receivedAt)
                    } else {
                        _actionPopup.value = "Tool is not supported and Please use remote for your action"
                    }
                }
                2 -> runTool("open_bluetooth_settings", emptyMap(), source, receivedAt)
                3 -> runTool("open_settings", emptyMap(), source, receivedAt)
                4 -> runTool("open_wifi_settings", emptyMap(), source, receivedAt)
                5 -> {
                    // e.g. "search paw patrol in netflix" / "hotstar search tangle" - the
                    // router extracts both the platform and the query. Launch that app first
                    // (reusing the existing launch_X tools QuickLaunchRow already uses), give
                    // it a moment to come up, then fire the search with the query. If the
                    // platform wasn't one of the four we can launch, best-effort fall back to
                    // just searching whatever's already on screen.
                    // 2 Dec 2026: title correction list (TitleMatcher) removed - the query is sent
                    // as heard. Backup: backup\2026-12-02_title-correction-removed.
                    val query = result.query.orEmpty()
                    // Show the words sent to the projector only when they differ from the search
                    // words in the user's own chat line (another speech guess was used because
                    // the first one was not understood).
                    val shownQuery = com.boat.cinehead.router.CommandRouter.route(text).query
                    if (!query.trim().equals(shownQuery?.trim(), ignoreCase = true)) {
                        _chatMessages.value = _chatMessages.value + ChatMessage("Searching: $query", isUser = false)
                    }
                    val launchTool = PLATFORM_LAUNCH_TOOLS[result.platform]
                    if (launchTool != null) {
                        runTool(launchTool, emptyMap(), source, receivedAt)
                        delay(SEARCH_APP_LAUNCH_WAIT_MS)
                    }
                    runTool("search", mapOf("query" to query), source, receivedAt)
                }
                6 -> {
                    // e.g. "open netflix" - reuses the same launch_X tools as QuickLaunchRow.
                    val launchTool = PLATFORM_LAUNCH_TOOLS[result.app]
                    if (launchTool != null) {
                        runTool(launchTool, emptyMap(), source, receivedAt)
                    } else {
                        _actionPopup.value = "Tool is not supported and Please use remote for your action"
                    }
                }
                7 -> {
                    // Router v5 (30 Nov 2026): "unmute" / "turn on sound". CineAgent's UNMUTE
                    // restores the volume the projector had before muting (the router gives no
                    // value). Keep the Mute button's state in step, as the button itself does.
                    val saved = volumeBeforeVoiceMute
                    val wasMuted = _isMuted.value
                    _isMuted.value = false
                    val unmuted = if (saved != null) {
                        // Muted by voice (volume set to 0): put the old level back.
                        runTool("set_volume", mapOf("percent" to saved), source, receivedAt)
                    } else {
                        // Muted with the Mute button: CineAgent's UNMUTE restores the level.
                        runTool("unmute", emptyMap(), source, receivedAt)
                    }
                    if (unmuted.success) volumeBeforeVoiceMute = null
                    else if (!_isMuted.value) _isMuted.value = wasMuted
                }
                else -> _actionPopup.value = "Tool is not supported and Please use remote for your action"
            }

            _isSending.value = false
        }
    }


    /** Keyboard Mode Screen "Send" - goes straight to CineAgent's SEND_TEXT (accessibility
     *  ACTION_SET_TEXT on whatever field is still focused), not through the CommandRouter path
     *  [sendChat] uses - that's a different feature that happens to share a similar text+mic
     *  input card. */
    fun sendKeyboardText(text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _isSendingText.value = true
            val result = connectionManager.executor?.sendCommand("SEND_TEXT", mapOf("text" to text))
            if (result?.success != true) {
                _statusMessage.value = "Failed to send text: ${result?.message ?: "not connected"}"
            }
            _isSendingText.value = false
        }
    }

    fun consumeStatusMessage() { _statusMessage.value = null }
    fun consumeActionPopup() { _actionPopup.value = null }

    fun getAppPackageSettings() = AppPackageSettings(
        netflix = appSettingsStore.netflixPackage,
        youtube = appSettingsStore.youtubePackage,
        primeVideo = appSettingsStore.primeVideoPackage,
        hotstar = appSettingsStore.hotstarPackage,
    )

    fun saveAppPackageSettings(settings: AppPackageSettings) {
        appSettingsStore.netflixPackage = settings.netflix
        appSettingsStore.youtubePackage = settings.youtube
        appSettingsStore.primeVideoPackage = settings.primeVideo
        appSettingsStore.hotstarPackage = settings.hotstar
    }

    /** The Disconnect button: ends the session, so CineAgent and this phone both erase Key #2. */
    /** The "Update required" popup's OK: leaves the Remote screen (see ProjectorConnectionManager). */
    fun acknowledgeUpdateRequired() = connectionManager.acknowledgeUpdateRequired()

    fun disconnect() {
        connectionManager.endSession()
        _isPoweringOff.value = false
        _searchKeyboardVisible.value = false
    }
}
