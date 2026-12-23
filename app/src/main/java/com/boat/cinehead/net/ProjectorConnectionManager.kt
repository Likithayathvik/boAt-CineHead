package com.boat.cinehead.net

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import com.boat.cinehead.net.ble.BleProjectorScanner
import com.boat.cinehead.net.ble.BleTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** CineAgent's PLAYBACK_CHANGED: playing or not, and whether the app on the projector can do
 *  Next / Previous (older CineAgent builds don't say - then both stay enabled). */
data class PlaybackInfo(val playing: Boolean, val canNext: Boolean, val canPrevious: Boolean, val canSeek: Boolean = true)

/** Mirrors CineAgent's TEXT_FIELD_FOCUSED push event (Keyboard Mode Screen): [isPassword]
 *  distinguishes a login/password field from a plain search field so the UI can mask input,
 *  [text] is the field's current contents on the projector, used to pre-fill the phone side. */
data class FocusedTextField(val packageName: String, val isPassword: Boolean, val text: String)

sealed class ConnectionState {
    data object Disconnected : ConnectionState()
    data object Connecting : ConnectionState()
    data class Connected(val deviceName: String) : ConnectionState()
    /** The connection dropped unexpectedly and is being re-established to the same projector;
     *  the Remote screen stays up meanwhile. Becomes [Lost] if that doesn't work. */
    data object Reconnecting : ConnectionState()
    /** Connection dropped unexpectedly while in use (vs. a user-initiated disconnect). */
    data class Lost(val message: String) : ConnectionState()
    data class Error(val message: String) : ConnectionState()
    /** The projector refused this phone because another phone is connected to it
     *  (CineAgent allows one at a time). Shown as a popup on the Discovery screen. */
    data class Busy(val deviceName: String) : ConnectionState()
}

/**
 * Owns the single active projector connection (over Bluetooth) for the app's lifetime, plus a
 * heartbeat (PING every 5 s) that detects power-off / out of range / CineAgent stopping while the
 * Remote screen is active, and CineAgent's DEVICE_REBOOTING event.
 *
 * Connecting: find the projector by its ID (scan) unless the scan result is handed in, open the
 * encrypted BLE link (see [BleTransport] / SecureChannel), then authenticate with the stored Key #2. With
 * no stored key, or one CineAgent rejects (reinstall, factory reset, an explicit Disconnect), it
 * REGISTERs with Key #1 on the same link to get a new Key #2 and authenticates with that.
 */
class ProjectorConnectionManager(
    private val appContext: Context,
    private val lastConnectedStore: LastConnectedStore,
    private val clientId: String,
    val scanner: BleProjectorScanner
) {

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val state: StateFlow<ConnectionState> = _state

    /** Live Bluetooth on/off state of the phone, for the Discovery screen and reconnects. */
    private val _bluetoothEnabled = MutableStateFlow(scanner.isBluetoothEnabled)
    val bluetoothEnabled: StateFlow<Boolean> = _bluetoothEnabled

    /** Null whenever the projector reports no editable field focused - the Keyboard Mode screen
     *  is shown/hidden purely by observing this, no separate open/close call needed. */
    private val _focusedTextField = MutableStateFlow<FocusedTextField?>(null)
    val focusedTextField: StateFlow<FocusedTextField?> = _focusedTextField

    /** CineAgent's DOLBY_CHANGED push: Dolby Audio was switched on the projector (e.g. from its
     *  own Sound menu with the remote). Carries the new on/off value. */
    private val _dolbyChanged = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val dolbyChanged: SharedFlow<Boolean> = _dolbyChanged

    /** CineAgent's EQUALIZER_CHANGED push (WhaleOS): the sound mode or a band level was changed on
     *  the projector itself (its Sound menu, via the remote). */
    private val _equalizerChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val equalizerChanged: SharedFlow<Unit> = _equalizerChanged

    /** CineAgent's VOLUME_CHANGED push: the projector's volume changed on its own (its physical
     *  remote or volume keys). Carries the new 0-100 level, same scale as GET_VOLUME. */
    private val _volumeChanged = MutableSharedFlow<VolumeInfo>(extraBufferCapacity = 1)
    val volumeChanged: SharedFlow<VolumeInfo> = _volumeChanged

    /** CineAgent's PLAYBACK_CHANGED push (27 Nov 2026): something on the projector started or
     *  stopped playing - from the phone, the IR remote or the app itself - or the playing app
     *  changed what it supports (Next / Previous greyed where it can't do them). */
    private val _playbackChanged = MutableSharedFlow<PlaybackInfo>(extraBufferCapacity = 1)
    val playbackChanged: SharedFlow<PlaybackInfo> = _playbackChanged

    /** CineAgent's MOUSE_MODE_CHANGED push (1 Dec 2026): the projector's mouse mode turned on or
     *  off - from the phone or the IR remote's mouse key. */
    private val _mouseModeChanged = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val mouseModeChanged: SharedFlow<Boolean> = _mouseModeChanged

    /** The connected projector's name (saved on every connect). */
    val connectedDeviceName: String? get() = lastConnectedStore.lastConnected?.deviceName

    /** Which equalizer the connected projector has, from GET_DEVICE_INFO's `equalizer` on every
     *  (re)connect: [EQUALIZER_WHALEOS] (Whale TV: its own sound modes) or [EQUALIZER_NXP] (F1
     *  family and the rest, also when an older CineAgent build omits the field). */
    private val _equalizerType = MutableStateFlow(EQUALIZER_NXP)
    val equalizerType: StateFlow<String> = _equalizerType

    fun setEqualizerType(type: String) {
        _equalizerType.value = type
    }

    var executor: RemoteExecutor? = null
        private set

    private var connection: BleTransport? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null
    private var reconnectJob: Job? = null

    /** Key #2 the current connection authenticated with; sent again with DISCONNECT. */
    private var currentCredentials: SessionCredentials? = null

    private enum class AuthResult { OK, REJECTED, BUSY, LINK_LOST }

    /** The user tapped Disconnect: nothing reconnects by itself until they tap Connect again.
     *  18 Dec 2026: saved in [LastConnectedStore], so it also holds after the app is closed and reopened. */
    private var userDisconnected: Boolean
        get() = lastConnectedStore.userDisconnected
        set(value) {
            lastConnectedStore.userDisconnected = value
        }

    /** Until when (elapsedRealtime) a link drop means "the projector was switched off from its
     *  own power menu" - see [expectPowerOff]. */
    @Volatile
    private var powerOffExpectedUntil = 0L

    /** The projector's own Power off / Restart menu is open (signed CineAgent sent a real POWER
     *  key). If the link drops within [windowMs], the user chose Power off (or Restart) there:
     *  the connection ends quietly as [ConnectionState.Disconnected] instead of the reconnect loop,
     *  like the old power-off path; the next app foreground connects again. */
    fun expectPowerOff(windowMs: Long) {
        powerOffExpectedUntil = SystemClock.elapsedRealtime() + windowMs
    }

    /** A connect to the saved projector that started on its own (app foreground, Bluetooth on). */
    private var autoConnectJob: Job? = null

    /** Listens for the saved projector after its link was lost, see [watchForReturn]. */
    private var returnWatchJob: Job? = null

    /** True while [autoConnectJob] runs. The Discovery screen keeps Connect enabled then, so the
     *  user can pick another projector instead of waiting for the saved one (which may be off). */
    private val _autoConnecting = MutableStateFlow(false)
    val autoConnecting: StateFlow<Boolean> = _autoConnecting

    init {
        ContextCompat.registerReceiver(
            appContext,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    _bluetoothEnabled.value =
                        intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_ON
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            // Exported: a protected system broadcast that may come from the Bluetooth process.
            ContextCompat.RECEIVER_EXPORTED
        )
        // Built in Application.onCreate, i.e. on the main thread, as addObserver requires.
        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) onAppForeground()
        })
        // Bluetooth switched back on while the app is open: reconnect to the saved projector.
        scope.launch {
            _bluetoothEnabled.drop(1).collect { on -> if (on && isForeground()) autoConnectIfIdle() }
        }
    }

    private fun isForeground(): Boolean =
        ProcessLifecycleOwner.get().lifecycle.currentStateFlow.value.isAtLeast(Lifecycle.State.STARTED)

    private suspend fun awaitForeground() {
        ProcessLifecycleOwner.get().lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
    }

    /**
     * The app became visible (cold start, back from another app, screen unlocked):
     *  - connected: check the link straight away - after Android froze the app in the background it
     *    may be dead without the phone having noticed yet;
     *  - already connecting / reconnecting: that carries on (a background reconnect waits for this);
     *  - otherwise: connect to the saved projector, unless the user tapped Disconnect.
     */
    private fun onAppForeground() {
        when (_state.value) {
            is ConnectionState.Connected -> verifyLink()
            ConnectionState.Connecting, ConnectionState.Reconnecting -> {}
            else -> autoConnectIfIdle()
        }
    }

    /** One immediate PING; no answer means the link is gone, so reconnect now instead of waiting
     *  for the heartbeat to miss four times. */
    private fun verifyLink() {
        val monitored = connection ?: return
        val currentExecutor = executor ?: return
        scope.launch {
            val result = currentExecutor.ping()
            if (!result.success && connection === monitored) {
                Log.w(TAG, "Link check on app foreground failed: ${result.message}")
                handleConnectionLost(monitored)
            }
        }
    }

    /**
     * Connects to the saved projector when nothing else is going on: there is one, the user didn't
     * tap Disconnect, and the Bluetooth permissions are granted. Called on app foreground, when
     * Bluetooth turns on, and by the Discovery screen once permissions are granted.
     */
    fun autoConnectIfIdle() {
        when (_state.value) {
            is ConnectionState.Connected, ConnectionState.Connecting, ConnectionState.Reconnecting -> return
            else -> {}
        }
        if (userDisconnected || autoConnectJob?.isActive == true) return
        val saved = lastConnectedStore.lastConnected ?: return
        if (!BleProjectorScanner.hasPermissions(appContext)) return
        autoConnectJob = scope.launch {
            _autoConnecting.value = true
            try {
                connectRetryingUntilBluetoothReady(saved)
            } finally {
                _autoConnecting.value = false
            }
        }
    }

    /** Stops a running automatic connect to the saved projector, e.g. after "Forget last connected". */
    fun cancelAutoConnect() {
        autoConnectJob?.cancel()
    }

    /** Re-reads the adapter state, e.g. after the user answered the "turn on Bluetooth" prompt. */
    fun refreshBluetoothState() {
        _bluetoothEnabled.value = scanner.isBluetoothEnabled
    }

    /**
     * Connects to the projector with [deviceId]. [device] is the scan result when the user picked
     * it from the list; without it (auto-reconnect) the projector is found by scanning first.
     * [userInitiated]: the user tapped Connect - that also re-enables automatic reconnects.
     */
    suspend fun connect(
        deviceId: String,
        deviceName: String,
        device: BluetoothDevice? = null,
        userInitiated: Boolean = true
    ) {
        if (userInitiated) {
            userDisconnected = false
            // Wait for it to finish, so its clean-up can't run after this connect has started.
            autoConnectJob?.cancelAndJoin()
        }
        disconnect()
        _state.value = ConnectionState.Connecting
        val error = try {
            establish(deviceId, deviceName, device)
        } catch (e: CancellationException) {
            // Stopped part-way (auto-reconnect time budget ran out, or the user tapped another
            // projector): without this the state stays Connecting for good and Connect stays greyed.
            if (_state.value == ConnectionState.Connecting) _state.value = ConnectionState.Disconnected
            throw e
        }
        error?.let {
            _state.value = if (it == BUSY) ConnectionState.Busy(deviceName) else ConnectionState.Error(it)
        }
    }

    /** The work behind [connect]: on success the state becomes Connected; on failure it is left
     *  alone and the reason is returned, so [reconnectAfterLoss] can retry without the screen
     *  leaving the Remote view. */
    private suspend fun establish(deviceId: String, deviceName: String, device: BluetoothDevice?): String? {
        if (!BleProjectorScanner.hasPermissions(appContext)) return "Allow Bluetooth access to find the projector"
        if (!scanner.isBluetoothEnabled) return "Turn on Bluetooth to connect to the projector"
        val target = device ?: scanner.find(deviceId, FIND_TIMEOUT_MS)?.device
            ?: return "Projector not found nearby. Check that it is on and close to the phone."

        val transport = BleTransport.connect(appContext, target, DISCOVERY_KEY).getOrElse {
            // Security step 2: "Please update ..." when the protocol versions don't match.
            return if (it is ProtocolMismatchException) it.message!! else "Could not connect to the projector over Bluetooth"
        }
        return try {
            authenticateOrRegister(transport, deviceId, deviceName)
        } catch (e: CancellationException) {
            // Stopped during REGISTER/AUTH: don't leave a half-open link holding the projector.
            if (connection !== transport) transport.close()
            throw e
        }
    }

    private suspend fun authenticateOrRegister(transport: BleTransport, deviceId: String, deviceName: String): String? {
        val name = transport.info.optString("deviceName").ifBlank { deviceName }

        lastConnectedStore.credentialsFor(deviceId)?.let { stored ->
            when (authenticate(transport, stored)) {
                AuthResult.OK -> return finishConnected(transport, deviceId, name, stored)
                AuthResult.BUSY -> {
                    transport.close()
                    return BUSY
                }
                AuthResult.LINK_LOST -> {
                    transport.close()
                    return "Lost the Bluetooth link to the projector"
                }
                AuthResult.REJECTED -> {
                    // Never repeat a failing AUTH (CineAgent blocks a phone after a few).
                    Log.w(TAG, "Stored session rejected by $deviceId - registering again")
                    lastConnectedStore.clearCredentials()
                }
            }
        }

        val fresh = register(transport) ?: run {
            transport.close()
            return "Projector rejected the connection"
        }
        return when (authenticate(transport, fresh)) {
            AuthResult.OK -> finishConnected(transport, deviceId, name, fresh)
            AuthResult.BUSY -> {
                // 18 Dec 2026 (same as iOS 2.0): the new Key #2 is valid - CineAgent checks the key
                // before the one-phone rule and keeps it - so save it. The next Connect, once the
                // other phone has let go, is AUTH only. Throwing it away meant a new REGISTER on every
                // busy try: unused keys piled up on the projector (10 max, pushing out real phones'
                // keys) and its 5-new-keys-a-minute limit could block every phone's REGISTER.
                // This also makes it the saved ("last connected") projector, as on iOS.
                lastConnectedStore.lastConnected = LastConnectedProjector(deviceId, name, fresh)
                transport.close()
                BUSY
            }
            AuthResult.REJECTED -> {
                transport.close()
                "Projector rejected the connection"
            }
            AuthResult.LINK_LOST -> {
                transport.close()
                "Lost the Bluetooth link to the projector"
            }
        }
    }

    /** Key #1 -> a new Key #2 for this phone. */
    private suspend fun register(transport: BleTransport): SessionCredentials? {
        val response = transport.sendCommand("REGISTER", mapOf("key" to DISCOVERY_KEY, "clientId" to clientId))
            ?: return null
        if (response.optString("status") != "SUCCESS") return null
        val sessionId = response.optString("sessionId")
        val sessionKey = response.optString("sessionKey")
        if (sessionId.isBlank() || sessionKey.isBlank()) return null
        return SessionCredentials(sessionId, sessionKey)
    }

    private suspend fun authenticate(transport: BleTransport, credentials: SessionCredentials): AuthResult {
        val response = transport.sendCommand(
            "AUTH",
            mapOf("sessionId" to credentials.sessionId, "sessionKey" to credentials.sessionKey)
        ) ?: return AuthResult.LINK_LOST
        return when {
            response.optString("status") == "SUCCESS" -> AuthResult.OK
            // Key #2 was fine - another phone holds the projector. Keep the key.
            response.optInt("errorCode") == CineAgentErrorCodes.DEVICE_BUSY -> AuthResult.BUSY
            else -> AuthResult.REJECTED
        }
    }

    /** Always null: [establish]'s "no error" result. */
    private fun finishConnected(
        transport: BleTransport,
        deviceId: String,
        deviceName: String,
        credentials: SessionCredentials
    ): String? {
        connection = transport
        executor = CineAgentRemoteExecutor(transport)
        currentCredentials = credentials
        transport.onEvent = { event -> handleEvent(event) }
        // Notices a dropped link at once (projector off, Bluetooth off, out of range) instead of
        // after 4 missed heartbeats.
        transport.onClosed = {
            Log.w(TAG, "Bluetooth link to $deviceName closed")
            handleConnectionLost(transport)
        }
        lastConnectedStore.lastConnected = LastConnectedProjector(deviceId, deviceName, credentials)
        powerOffExpectedUntil = 0L // a new link: an old power menu no longer counts
        _state.value = ConnectionState.Connected(deviceName)
        startMonitor()
        return null
    }

    /**
     * Connects to the saved projector the same way [connect] does, but first waits for the phone's
     * Bluetooth to be on, then retries the connect itself for a while. Started by
     * [autoConnectIfIdle]. The saved entry is re-read on every attempt, since an attempt may have
     * replaced its Key #2.
     */
    private suspend fun connectRetryingUntilBluetoothReady(saved: LastConnectedProjector) {
        if (!awaitBluetoothOn()) return
        withTimeoutOrNull(RECONNECT_BUDGET_MS) {
            while (true) {
                val current = lastConnectedStore.lastConnected ?: saved
                connect(current.deviceId, current.deviceName, userInitiated = false)
                val state = _state.value
                if (state is ConnectionState.Connected || state is ConnectionState.Busy) return@withTimeoutOrNull
                // Missing permission: retrying would only repeat it.
                if (state is ConnectionState.Error && !isRetryable(state.message)) return@withTimeoutOrNull
                delay(RECONNECT_RETRY_DELAY_MS)
            }
        }
    }

    /** Missing permission or a protocol version mismatch: retrying would only repeat it. */
    private fun isRetryable(error: String): Boolean =
        !error.startsWith("Allow Bluetooth") && !ProtocolVersion.isUpdateMessage(error)

    /** Suspends until the phone's Bluetooth is on; false if it stays off for [BLUETOOTH_WAIT_TIMEOUT_MS]. */
    private suspend fun awaitBluetoothOn(): Boolean {
        refreshBluetoothState()
        if (_bluetoothEnabled.value) return true
        return withTimeoutOrNull(BLUETOOTH_WAIT_TIMEOUT_MS) { _bluetoothEnabled.first { it } } == true
    }

    private fun handleEvent(event: JSONObject) {
        when (event.optString("event")) {
            "DEVICE_REBOOTING" -> {
                Log.w(TAG, "CineAgent event: DEVICE_REBOOTING")
                // A reboot takes far longer than a reconnect attempt - go straight to Lost.
                connection?.let { handleConnectionLost(it, reconnect = false) }
            }
            "UPDATE_REQUIRED" -> {
                // 15 Dec 2026: the projector found a force update for CineAgent that isn't
                // installed yet. Stop here (no reconnect) and let the Remote screen say so.
                Log.w(TAG, "CineAgent event: UPDATE_REQUIRED")
                closeForUpdate()
            }
            "TEXT_FIELD_FOCUSED" -> {
                _focusedTextField.value = FocusedTextField(
                    packageName = event.optString("package"),
                    isPassword = event.optBoolean("isPassword"),
                    text = event.optString("text")
                )
            }
            "TEXT_FIELD_BLURRED" -> {
                _focusedTextField.value = null
            }
            "DOLBY_CHANGED" -> {
                _dolbyChanged.tryEmit(event.optBoolean("enabled"))
            }
            "EQUALIZER_CHANGED" -> {
                _equalizerChanged.tryEmit(Unit)
            }
            "VOLUME_CHANGED" -> {
                _volumeChanged.tryEmit(VolumeInfo(current = event.optInt("current"), max = event.optInt("maximum", 100)))
            }
            "MOUSE_MODE_CHANGED" -> {
                _mouseModeChanged.tryEmit(event.optBoolean("on"))
            }
            "PLAYBACK_CHANGED" -> {
                _playbackChanged.tryEmit(
                    PlaybackInfo(
                        playing = event.optBoolean("playing"),
                        canNext = event.optBoolean("canNext", true),
                        canPrevious = event.optBoolean("canPrevious", true),
                        canSeek = event.optBoolean("canSeek", true)
                    )
                )
            }
        }
    }

    private fun startMonitor() {
        monitorJob?.cancel()
        val monitored = connection ?: return
        monitorJob = scope.launch {
            var missed = 0
            while (isActive) {
                val currentExecutor = executor ?: break
                val result = currentExecutor.ping()
                when {
                    // Link actually gone - real loss, give up right away.
                    !currentExecutor.isConnected -> {
                        Log.w(TAG, "Heartbeat: link closed")
                        handleConnectionLost(monitored)
                        break
                    }
                    result.success -> missed = 0
                    else -> {
                        missed++
                        Log.w(TAG, "Heartbeat miss $missed/$MAX_MISSED_HEARTBEATS: ${result.message}")
                        if (missed >= MAX_MISSED_HEARTBEATS) {
                            handleConnectionLost(monitored)
                            break
                        }
                    }
                }
                delay(HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    /** Tears down [lost] if it is still the active connection (the link callback, the heartbeat
     *  and DEVICE_REBOOTING can all report the same loss), then either reconnects quietly or, with
     *  [reconnect] false or no saved projector, reports [ConnectionState.Lost]. */
    @Synchronized
    private fun handleConnectionLost(lost: BleTransport, reconnect: Boolean = true) {
        if (connection !== lost) return
        monitorJob?.cancel()
        monitorJob = null
        executor?.disconnect()
        executor = null
        connection = null
        currentCredentials = null
        _focusedTextField.value = null
        if (SystemClock.elapsedRealtime() < powerOffExpectedUntil) {
            powerOffExpectedUntil = 0L
            reconnectJob?.cancel()
            reconnectJob = null
            Log.i(TAG, "Link lost after the projector's power menu - switched off, not reconnecting")
            _state.value = ConnectionState.Disconnected
            watchForReturn() // "Restart" in that menu
            return
        }
        val saved = lastConnectedStore.lastConnected
        if (reconnect && saved != null) {
            _state.value = ConnectionState.Reconnecting
            reconnectJob?.cancel()
            reconnectJob = scope.launch { reconnectAfterLoss(saved) }
        } else {
            reportLost()
        }
    }

    /**
     * Brings the dropped link back without leaving the Remote screen.
     *  - App in the background: starts at once, for up to [BACKGROUND_RECONNECT_BUDGET_MS], so the
     *    remote is usually ready again before the user returns (BLE isn't cut in the background the
     *    way Wi-Fi sockets were; if Android freezes the app this simply pauses). If that doesn't
     *    work, it stays "reconnecting" and tries again the moment the app is visible.
     *  - App visible: waits for the phone's Bluetooth to be on, then retries for
     *    [RECONNECT_BUDGET_MS]; after that, [ConnectionState.Lost] (the Discovery screen).
     */
    private suspend fun reconnectAfterLoss(saved: LastConnectedProjector) {
        if (!isForeground()) {
            if (_bluetoothEnabled.value && attemptReconnect(saved, BACKGROUND_RECONNECT_BUDGET_MS)) return
            Log.i(TAG, "Background reconnect didn't succeed - trying again when the app is visible")
            awaitForeground()
        }
        if (!awaitBluetoothOn()) {
            if (_state.value is ConnectionState.Reconnecting) reportLost()
            return
        }
        if (!attemptReconnect(saved, RECONNECT_BUDGET_MS) && _state.value is ConnectionState.Reconnecting) reportLost()
    }

    /** Retries [establish] until it works or [budgetMs] has passed. True when finished: connected,
     *  or another phone has the projector (reported as Busy - retrying won't help). */
    private suspend fun attemptReconnect(saved: LastConnectedProjector, budgetMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + budgetMs
        while (System.currentTimeMillis() < deadline) {
            val current = lastConnectedStore.lastConnected ?: saved
            val error = establish(current.deviceId, current.deviceName, device = null) ?: return true
            if (error == BUSY) {
                _state.value = ConnectionState.Busy(current.deviceName)
                return true
            }
            // Security step 2: only an app update fixes a version mismatch - stop and say so.
            if (ProtocolVersion.isUpdateMessage(error)) {
                _state.value = ConnectionState.Error(error)
                return true
            }
            Log.w(TAG, "Reconnect attempt failed: $error")
            delay(RECONNECT_RETRY_DELAY_MS)
        }
        return false
    }

    /** CineAgent's UPDATE_REQUIRED: closes the link without reconnecting and reports the update
     *  message, which the Remote screen shows as "Update required" (see [acknowledgeUpdateRequired]). */
    @Synchronized
    private fun closeForUpdate() {
        connection?.onEvent = null
        connection?.onClosed = null
        // Same teardown as disconnect(), but straight to the update message: passing through
        // Disconnected would make the Remote screen leave before its popup shows.
        reconnectJob?.cancel()
        reconnectJob = null
        monitorJob?.cancel()
        monitorJob = null
        executor?.disconnect()
        executor = null
        connection = null
        currentCredentials = null
        _focusedTextField.value = null
        _state.value = ConnectionState.Error(ProtocolVersion.UPDATE_PROJECTOR_MESSAGE)
    }

    /** The "Update required" popup was closed: back to the projector list. */
    fun acknowledgeUpdateRequired() {
        val current = _state.value
        if (current is ConnectionState.Error && ProtocolVersion.isUpdateMessage(current.message)) {
            _state.value = ConnectionState.Disconnected
        }
    }

    /** The Busy popup was dismissed. */
    fun dismissBusy() {
        if (_state.value is ConnectionState.Busy) _state.value = ConnectionState.Disconnected
    }

    private fun reportLost() {
        // The next app foreground (or Bluetooth turning on) tries the saved projector again.
        _state.value = ConnectionState.Lost("Connection to projector lost.")
        watchForReturn()
    }

    /**
     * 23 Dec 2026: a projector restart takes longer (E1: ~2 min) than the reconnect tries
     * ([RECONNECT_BUDGET_MS]), and the phone then stayed disconnected with the projector back in the
     * list. While the app is visible, keep listening for the saved projector for up to
     * [RETURN_WATCH_MS] and connect once it is heard. Ends when connected (also to another
     * projector), after the user's Disconnect / Forget, or when only an update would help.
     */
    private fun watchForReturn() {
        returnWatchJob?.cancel()
        returnWatchJob = scope.launch {
            val giveUpAt = SystemClock.elapsedRealtime() + RETURN_WATCH_MS
            Log.i(TAG, "Watching for the projector to come back")
            while (SystemClock.elapsedRealtime() < giveUpAt) {
                awaitForeground()
                val now = _state.first { it !is ConnectionState.Connecting && it !is ConnectionState.Reconnecting }
                if (now is ConnectionState.Connected || now is ConnectionState.Busy || userDisconnected) return@launch
                if (now is ConnectionState.Error && !isRetryable(now.message)) return@launch
                val saved = lastConnectedStore.lastConnected ?: return@launch
                if (BleProjectorScanner.hasPermissions(appContext) && scanner.isBluetoothEnabled) {
                    scanner.awaitScanSlot()
                    if (scanner.find(saved.deviceId, FIND_TIMEOUT_MS) != null) {
                        Log.i(TAG, "The projector is back - connecting")
                        autoConnectIfIdle()
                        autoConnectJob?.join()
                        continue
                    }
                }
                delay(RECONNECT_RETRY_DELAY_MS)
            }
            Log.i(TAG, "The projector didn't come back - stopped watching")
        }
    }

    /** Closes the link locally (no "lost" message shown). The session (Key #2) and the Bluetooth
     *  link keys are made fresh per connection, so a later reconnect needs nothing - used before every
     *  new connect and after Power off. */
    fun disconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
        monitorJob?.cancel()
        monitorJob = null
        executor?.disconnect()
        executor = null
        connection = null
        currentCredentials = null
        _focusedTextField.value = null
        _state.value = ConnectionState.Disconnected
    }

    /**
     * The user's explicit Disconnect: tells CineAgent to erase this phone's Key #2 (DISCONNECT),
     * then forgets it here too; the projector's name and ID stay saved. Nothing reconnects by itself
     * until the user taps Connect again. The UI is detached at once and the message is sent in the
     * background on the old link, so navigating away or connecting again straight after can neither cancel it nor be
     * closed by it.
     */
    fun endSession() {
        userDisconnected = true
        autoConnectJob?.cancel()
        val oldConnection = connection
        val oldExecutor = executor
        val credentials = currentCredentials
        oldConnection?.onEvent = null
        oldConnection?.onClosed = null
        reconnectJob?.cancel()
        reconnectJob = null
        // Detach without closing: the old link still has to carry DISCONNECT.
        monitorJob?.cancel()
        monitorJob = null
        executor = null
        connection = null
        currentCredentials = null
        _focusedTextField.value = null
        _state.value = ConnectionState.Disconnected
        lastConnectedStore.clearCredentials()
        if (oldExecutor == null || credentials == null) {
            oldExecutor?.disconnect()
            return
        }
        scope.launch {
            withTimeoutOrNull(DISCONNECT_TIMEOUT_MS) {
                oldExecutor.query(
                    "DISCONNECT",
                    mapOf("sessionId" to credentials.sessionId, "sessionKey" to credentials.sessionKey)
                )
            }
            oldExecutor.disconnect()
        }
    }

    companion object {
        const val EQUALIZER_NXP = "nxp"
        const val EQUALIZER_WHALEOS = "whaleos"
        private const val TAG = "ProjectorConnectionManager"
        /** [establish]'s result when the projector answered DEVICE_BUSY. */
        private const val BUSY = "busy"

        /** Key #1: the shared key CineAgent checks before issuing a session. Never logged. */
        private const val DISCOVERY_KEY = "r31Co46Aej8cr28ePod46ienCe"

        private const val HEARTBEAT_INTERVAL_MS = 5_000L
        /** Consecutive failed PINGs (link still up) tolerated before declaring the connection lost. */
        private const val MAX_MISSED_HEARTBEATS = 4
        /** How long a reconnect scans for the saved projector before giving up on that attempt. */
        private const val FIND_TIMEOUT_MS = 8_000L
        /** How long to wait for the user to turn Bluetooth back on before showing "lost". */
        private const val BLUETOOTH_WAIT_TIMEOUT_MS = 120_000L
        /** Once Bluetooth is on, how long to keep retrying the connect itself (a few scans). */
        private const val RECONNECT_BUDGET_MS = 30_000L
        /** How long to keep listening for a lost projector while the app is visible (a restart: ~2 min). */
        private const val RETURN_WATCH_MS = 300_000L
        /** Retrying in the background: long enough to cover a projector reboot. */
        private const val BACKGROUND_RECONNECT_BUDGET_MS = 90_000L
        private const val RECONNECT_RETRY_DELAY_MS = 1500L
        /** How long Disconnect waits for CineAgent to confirm Key #2 was erased. */
        private const val DISCONNECT_TIMEOUT_MS = 2000L
    }
}
