package com.boat.cinehead.ui.discovery

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.net.LastConnectedProjector
import com.boat.cinehead.net.LastConnectedStore
import com.boat.cinehead.net.ProjectorConnectionManager
import com.boat.cinehead.net.ble.BleProjector
import com.boat.cinehead.net.ble.BleProjectorScanner
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What stands between the user and the projector list. */
enum class BluetoothReadiness { READY, NEEDS_PERMISSION, OFF, UNSUPPORTED }

class DiscoveryViewModel(
    private val appContext: Context,
    private val connectionManager: ProjectorConnectionManager,
    private val lastConnectedStore: LastConnectedStore
) : ViewModel() {

    private val scanner: BleProjectorScanner = connectionManager.scanner

    private val _devices = MutableStateFlow<List<BleProjector>>(emptyList())
    val devices: StateFlow<List<BleProjector>> = _devices

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning

    private val _lastConnected = MutableStateFlow(lastConnectedStore.lastConnected)
    val lastConnected: StateFlow<LastConnectedProjector?> = _lastConnected

    private val _readiness = MutableStateFlow(BluetoothReadiness.READY)
    val readiness: StateFlow<BluetoothReadiness> = _readiness

    val connectionState: StateFlow<ConnectionState> = connectionManager.state

    /** The "Connecting" is the silent reconnect to the saved projector, not a tap on Connect. */
    val autoConnecting: StateFlow<Boolean> = connectionManager.autoConnecting

    /** Projector id -> when it was last heard (elapsedRealtime). */
    private val lastSeen = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** The Discover screen is on screen (app in front, Projectors tab open). */
    private var visible = false
    private var searchJob: Job? = null

    init {
        // Debug builds: every change of what the list shows, to prove projectors don't come and go.
        if (com.boat.cinehead.BuildConfig.DEBUG) viewModelScope.launch {
            var shown: List<String>? = null
            _devices.collect { list ->
                val ids = list.map { it.deviceId }
                if (ids != shown) android.util.Log.d("DiscoveryList", "List now: $ids")
                shown = ids
            }
        }
        // The list: only advertisements received now, from any scan. Never from saved history.
        viewModelScope.launch {
            scanner.heard.collect { found ->
                lastSeen[found.deviceId] = SystemClock.elapsedRealtime()
                _devices.update { current -> merge(current, found, { it.deviceId }, { it.device.address }) }
            }
        }
        // Bluetooth switched on/off while this screen is open (e.g. from quick settings).
        viewModelScope.launch {
            connectionManager.bluetoothEnabled.drop(1).collect { refreshReadiness() }
        }
        // An automatic connect to the saved projector that didn't work: show what's around instead.
        viewModelScope.launch {
            var previous = connectionManager.state.value
            connectionManager.state.collect { state ->
                val idle = state !is ConnectionState.Connected && state !is ConnectionState.Connecting &&
                    state !is ConnectionState.Reconnecting
                if (visible && idle &&
                    ((previous is ConnectionState.Connecting && _devices.value.isEmpty()) ||
                        // Disconnected or link lost: the list is from before the connection.
                        previous is ConnectionState.Connected || previous is ConnectionState.Reconnecting)
                ) {
                    scan()
                }
                previous = state
            }
        }
    }

    /**
     * Re-checks permissions and the adapter; called when the screen appears and after the user
     * answered the permission or "turn on Bluetooth" prompt. Scans once things are ready.
     * MainActivity.onResume() may already be reconnecting to the saved projector
     * (ConnectionState.Connecting) - a scan on top of that would only compete with it.
     */
    fun refreshReadiness() {
        connectionManager.refreshBluetoothState()
        val previous = _readiness.value
        val now = when {
            !scanner.isBluetoothSupported -> BluetoothReadiness.UNSUPPORTED
            !BleProjectorScanner.hasPermissions(appContext) -> BluetoothReadiness.NEEDS_PERMISSION
            !scanner.isBluetoothEnabled -> BluetoothReadiness.OFF
            else -> BluetoothReadiness.READY
        }
        _readiness.value = now
        if (now != BluetoothReadiness.READY) {
            searchJob?.cancel()
            _devices.value = emptyList()
            return
        }
        if (previous != BluetoothReadiness.READY) {
            // Permissions just granted or Bluetooth just turned on: try the saved projector too.
            connectionManager.autoConnectIfIdle()
        }
        val listIsOld = (lastSeen.values.maxOrNull() ?: 0L) < SystemClock.elapsedRealtime() - FRESH_MS
        if (previous != BluetoothReadiness.READY || _devices.value.isEmpty() || listIsOld) {
            if (connectionManager.state.value !is ConnectionState.Connecting) scan()
        }
    }


    /** Called when the Discover screen appears / goes away: searching never runs in the background. */
    fun setVisible(nowVisible: Boolean) {
        visible = nowVisible
        if (nowVisible) {
            // Coming back later: what was heard long ago is not current any more.
            val oldest = SystemClock.elapsedRealtime() - REFRESH_LIMIT_MS
            _devices.update { list -> list.filter { (lastSeen[it.deviceId] ?: 0L) >= oldest } }
            refreshReadiness()
        } else {
            searchJob?.cancel()
        }
    }

    /**
     * Searches until a projector is heard, for up to [SEARCH_LIMIT_MS].
     *
     * 23 Dec 2026: this used to be one 4 s scan, and it emptied the list first. Some phones (Pixel
     * 9a, OPPO) regularly hear nothing at all during a whole scan with the projector on and next
     * to them, so the screen stayed on "No projector connected" until the user scanned by hand,
     * and "Scan again" could make a found projector disappear. Now a silent scan is followed by
     * another one, and a found projector stays in its place while the search checks whether it is
     * still there. It is taken off the list only when a whole search ([REFRESH_LIMIT_MS] and at
     * least [MIN_SILENT_SCANS] scans) didn't hear it once: then it is really off or away. Nothing
     * is listed from storage - only projectors heard since the app was opened.
     */
    fun scan() {
        if (searchJob?.isActive == true || _readiness.value != BluetoothReadiness.READY) return
        _isScanning.value = true
        val job = viewModelScope.launch {
            val searchStart = SystemClock.elapsedRealtime()
            val giveUpAt = searchStart +
                if (_devices.value.isEmpty()) SEARCH_LIMIT_MS else REFRESH_LIMIT_MS
            fun heard(): Set<String> = lastSeen.filterValues { it >= searchStart }.keys
            var scans = 0
            while (true) {
                // A connect in progress has the radio; once connected there is nothing to look for.
                val state = connectionManager.state.first {
                    it !is ConnectionState.Connecting && it !is ConnectionState.Reconnecting
                }
                if (state is ConnectionState.Connected) break
                scanner.awaitScanSlot()
                val window = launch { scanner.scan(SEARCH_WINDOW_MS) {} }
                delay(BleProjectorScanner.SCAN_WINDOW_MS)
                if (allHeard(_devices.value.map { it.deviceId }, heard())) {
                    window.cancelAndJoin()
                    break
                }
                window.join()
                scans++
                if (allHeard(_devices.value.map { it.deviceId }, heard())) break
                if (SystemClock.elapsedRealtime() >= giveUpAt) {
                    if (scans >= MIN_SILENT_SCANS) {
                        val now = heard()
                        _devices.update { list -> list.filter { it.deviceId in now } }
                    }
                    break
                }
                delay(SEARCH_PAUSE_MS)
            }
        }
        searchJob = job
        job.invokeOnCompletion { if (searchJob === job) _isScanning.value = false }
    }

    // The connection manager saves the projector and its Key #2 itself on success; these just
    // refresh what the screen shows from the store afterwards.
    fun connect(projector: BleProjector) {
        searchJob?.cancel() // the connect needs the radio
        viewModelScope.launch {
            val heardAt = lastSeen[projector.deviceId] ?: 0L
            connectionManager.connect(projector.deviceId, projector.name, projector.device)
            // Listed a while ago: its Bluetooth address may have changed since, so look for it again.
            if (connectionManager.state.value is ConnectionState.Error &&
                SystemClock.elapsedRealtime() - heardAt > FRESH_MS
            ) {
                connectionManager.connect(projector.deviceId, projector.name, device = null)
            }
            _lastConnected.value = lastConnectedStore.lastConnected
            // Shown only for a connect the user asked for - a failed silent auto-reconnect on
            // app start just leaves the list on screen.
            (connectionManager.state.value as? ConnectionState.Error)?.let { _connectError.value = it.message }
        }
    }

    private val _connectError = MutableStateFlow<String?>(null)
    val connectError: StateFlow<String?> = _connectError

    fun dismissConnectError() {
        _connectError.value = null
    }

    fun dismissBusy() = connectionManager.dismissBusy()

    fun forgetLastConnected() {
        connectionManager.cancelAutoConnect()
        lastConnectedStore.forget()
        _lastConnected.value = null
    }

    companion object {
        /** One scan; with 4 starts per 30 s the phone listens most of the time. */
        private const val SEARCH_WINDOW_MS = 6_500L
        private const val SEARCH_PAUSE_MS = 300L
        /** After this long without hearing any projector the screen offers "Scan for projectors". */
        private const val SEARCH_LIMIT_MS = 120_000L
        /** With projectors listed ("Scan again"): how long to keep trying to hear all of them. */
        private const val REFRESH_LIMIT_MS = 60_000L
        private const val MIN_SILENT_SCANS = 5
        /** Opening the screen scans again when nothing was heard for this long. */
        private const val FRESH_MS = 30_000L

        /** The search is done: at least one projector listed, and every listed one heard. */
        fun allHeard(listed: List<String>, heard: Set<String>): Boolean = listed.isNotEmpty() && heard.containsAll(listed)

        /** [list] with [found] added, or updated in its place (4 Dec 2026: re-adding at the end made
         *  two projectors swap places). Same Bluetooth address with a new ID = the same projector
         *  after CineAgent was reinstalled, so it replaces the old entry. Never removes others. */
        fun <T> merge(list: List<T>, found: T, idOf: (T) -> String, addressOf: (T) -> String?): List<T> {
            var index = list.indexOfFirst { idOf(it) == idOf(found) }
            if (index < 0) index = list.indexOfFirst { addressOf(it) != null && addressOf(it) == addressOf(found) }
            return when {
                index < 0 -> list + found
                list[index] == found -> list
                else -> list.toMutableList().also { it[index] = found }
            }
        }
    }
}
