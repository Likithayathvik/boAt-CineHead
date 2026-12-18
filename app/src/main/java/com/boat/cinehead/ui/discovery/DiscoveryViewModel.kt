package com.boat.cinehead.ui.discovery

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.net.LastConnectedProjector
import com.boat.cinehead.net.LastConnectedStore
import com.boat.cinehead.net.ProjectorConnectionManager
import com.boat.cinehead.net.ble.BleProjector
import com.boat.cinehead.net.ble.BleProjectorScanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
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

    init {
        // Bluetooth switched on/off while this screen is open (e.g. from quick settings).
        viewModelScope.launch {
            connectionManager.bluetoothEnabled.drop(1).collect { refreshReadiness() }
        }
        // An automatic connect to the saved projector that didn't work: show what's around instead.
        viewModelScope.launch {
            var previous = connectionManager.state.value
            connectionManager.state.collect { state ->
                if (previous is ConnectionState.Connecting && state !is ConnectionState.Connected &&
                    state !is ConnectionState.Connecting && _devices.value.isEmpty()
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
            _devices.value = emptyList()
            return
        }
        if (previous != BluetoothReadiness.READY) {
            // Permissions just granted or Bluetooth just turned on: try the saved projector too.
            connectionManager.autoConnectIfIdle()
        }
        if (previous != BluetoothReadiness.READY || _devices.value.isEmpty()) {
            if (connectionManager.state.value !is ConnectionState.Connecting) scan()
        }
    }

    fun scan() {
        if (_isScanning.value || _readiness.value != BluetoothReadiness.READY) return
        _devices.value = emptyList()
        _isScanning.value = true
        viewModelScope.launch {
            // One scan window; if nothing turns up, the UI shows a manual Refresh prompt rather
            // than scanning forever.
            scanner.scan { found ->
                // 4 Dec 2026: update a projector in its place - removing and re-adding it at the
                // end on every advertisement made two projectors swap places (list flicker).
                _devices.update { current ->
                    val index = current.indexOfFirst { it.deviceId == found.deviceId }
                    if (index < 0) current + found
                    else if (current[index] == found) current
                    else current.toMutableList().also { it[index] = found }
                }
            }
            _isScanning.value = false
        }
    }

    // The connection manager saves the projector and its Key #2 itself on success; these just
    // refresh what the screen shows from the store afterwards.
    fun connect(projector: BleProjector) {
        viewModelScope.launch {
            connectionManager.connect(projector.deviceId, projector.name, projector.device)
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
}
