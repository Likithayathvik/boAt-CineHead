package com.boat.cinehead.ui.wifi

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.boat.cinehead.net.ConnectionState
import com.boat.cinehead.net.ProjectorConnectionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject

/** A network the projector can see. [security] is CineAgent's OPEN / WPA / SAE / WEP / ENTERPRISE. */
data class WifiNetwork(val ssid: String, val security: String, val signal: Int) {
    val isSecured: Boolean get() = security != SECURITY_OPEN
    /** WEP and enterprise (802.1X) networks can't be set up from the phone. */
    val isSupported: Boolean get() = security == SECURITY_OPEN || security == SECURITY_WPA || security == SECURITY_SAE
}

sealed class JoinResult {
    data class Connected(val ssid: String, val ip: String) : JoinResult()
    data class Failed(val ssid: String, val message: String, val wrongPassword: Boolean) : JoinResult()
    /** [joinedSsid]: the saved network the projector joined by itself right after leaving [ssid];
     *  "" = joined one whose name it can't read; null = it stayed off Wi-Fi (or an older CineAgent). */
    data class Disconnected(val ssid: String, val joinedSsid: String? = null) : JoinResult()
    data class DisconnectFailed(val ssid: String, val message: String) : JoinResult()
}

data class WifiSetupUiState(
    /** The projector's current network, null when it isn't on Wi-Fi (or not known yet). */
    val currentSsid: String? = null,
    val currentIp: String = "",
    val statusKnown: Boolean = false,
    val scanning: Boolean = false,
    val networks: List<WifiNetwork> = emptyList(),
    val scanError: String? = null,
    /** Network being joined right now; the screen shows a progress dialog meanwhile. */
    val joining: String? = null,
    /** Network being left right now (WIFI_DISCONNECT); progress dialog meanwhile. */
    val disconnecting: String? = null,
    val result: JoinResult? = null
)

const val SECURITY_OPEN = "OPEN"
const val SECURITY_WPA = "WPA"
const val SECURITY_SAE = "SAE"

/** Review #37 (22 Dec 2026): WPA3 password limit. The standard allows longer, but the projector's
 *  Android (E1, Android 13) refuses anything over 63 - checked 22 Dec 2026. */
const val SAE_PASSWORD_MAX = 63
private val HEX_KEY = Regex("[0-9a-fA-F]{64}")

/** Review #37: whether [password] can be sent for a network of [security]. WPA/WPA2: 8-63
 *  characters, or the 64-character hex key some routers show (it used to be refused); WPA3:
 *  8-[SAE_PASSWORD_MAX]; open: anything. Same rule as CineAgent's WifiProvisioner. */
fun isValidWifiPassword(security: String, password: String): Boolean = when (security) {
    SECURITY_OPEN -> true
    SECURITY_SAE -> password.length in 8..SAE_PASSWORD_MAX
    else -> password.length in 8..63 || HEX_KEY.matches(password)
}

/** Second review #28 (23 Dec 2026): text of the "Disconnected" popup. */
fun disconnectedMessage(ssid: String, joinedSsid: String?): String = when {
    joinedSsid == null -> "The projector is no longer connected to $ssid."
    joinedSsid.isBlank() -> "Disconnected from $ssid. The projector is now connected to another saved Wi-Fi network."
    else -> "Disconnected from $ssid. The projector is now connected to $joinedSsid."
}

/**
 * Wi-Fi setup of the connected projector, over the paired Bluetooth link: CineAgent's
 * WIFI_STATUS / WIFI_SCAN / WIFI_CONNECT / WIFI_DISCONNECT. The password goes only over that encrypted link and is
 * never stored or logged on the phone; the request holding it is cleared as soon as the
 * projector answers. (JVM strings can't be wiped, so "cleared" means no reference is kept.)
 */
class WifiSetupViewModel(private val connectionManager: ProjectorConnectionManager) : ViewModel() {

    private val _state = MutableStateFlow(WifiSetupUiState())
    val state: StateFlow<WifiSetupUiState> = _state

    val connectionState: StateFlow<ConnectionState> = connectionManager.state

    init {
        refresh()
    }

    /** Reads the projector's current Wi-Fi and lists the networks it can see. */
    fun refresh() {
        if (_state.value.scanning || _state.value.joining != null || _state.value.disconnecting != null) return
        _state.update { it.copy(scanning = true, scanError = null) }
        viewModelScope.launch {
            loadStatus()
            val executor = connectionManager.executor
            val response = executor?.queryWithTimeout("WIFI_SCAN", emptyMap(), SCAN_TIMEOUT_MS)
            _state.update { current ->
                when {
                    response == null -> current.copy(
                        scanning = false,
                        scanError = "The projector didn't answer. Check that the phone is still connected."
                    )
                    response.optString("status") != "SUCCESS" -> current.copy(
                        scanning = false,
                        networks = emptyList(),
                        scanError = response.optString("message", "The projector couldn't list networks")
                    )
                    else -> {
                        val networks = parseNetworks(response)
                        current.copy(
                            scanning = false,
                            networks = networks,
                            scanError = if (networks.isEmpty()) {
                                "No networks found. Use \"Add network\" to type the network name."
                            } else null
                        )
                    }
                }
            }
        }
    }

    private suspend fun loadStatus() {
        val response = connectionManager.executor?.query("WIFI_STATUS") ?: return
        if (response.optString("status") != "SUCCESS") return
        val connected = response.optBoolean("connected")
        _state.update {
            it.copy(
                statusKnown = true,
                currentSsid = if (connected) response.optString("ssid").ifBlank { "a Wi-Fi network" } else null,
                currentIp = response.optString("ip")
            )
        }
    }

    private fun parseNetworks(response: JSONObject): List<WifiNetwork> {
        val array = response.optJSONArray("networks") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val ssid = item.optString("ssid").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            WifiNetwork(ssid, item.optString("security", SECURITY_WPA), item.optInt("signal"))
        }
    }

    /** Sends the network to the projector and waits until it has joined (or failed). */
    fun join(ssid: String, security: String, password: String, hidden: Boolean) {
        if (_state.value.joining != null) return
        _state.update { it.copy(joining = ssid, result = null) }
        // Built here so the coroutine below holds only this map, never the password itself.
        val params = hashMapOf<String, Any?>(
            "ssid" to ssid,
            "security" to security,
            "password" to if (security == SECURITY_OPEN) "" else password,
            "hidden" to hidden
        )
        viewModelScope.launch {
            val executor = connectionManager.executor
            val response = try {
                executor?.queryWithTimeout("WIFI_CONNECT", params, JOIN_TIMEOUT_MS)
            } finally {
                params.clear()
            }
            val result = when {
                response == null -> JoinResult.Failed(
                    ssid, "No answer from the projector. It may still be joining - check its Wi-Fi status.", false
                )
                response.optString("status") == "SUCCESS" ->
                    JoinResult.Connected(response.optString("ssid", ssid), response.optString("ip"))
                else -> JoinResult.Failed(
                    ssid,
                    response.optString("message", "Couldn't join $ssid"),
                    response.optString("reason") == "WRONG_PASSWORD"
                )
            }
            _state.update { it.copy(joining = null, result = result) }
            loadStatus()
        }
    }

    /** Asks the projector to leave its current network (it stays saved there). */
    fun disconnect(ssid: String) {
        if (_state.value.joining != null || _state.value.disconnecting != null) return
        _state.update { it.copy(disconnecting = ssid, result = null) }
        viewModelScope.launch {
            val response = connectionManager.executor?.queryWithTimeout("WIFI_DISCONNECT", emptyMap(), DISCONNECT_TIMEOUT_MS)
            val result = when {
                response == null -> JoinResult.DisconnectFailed(ssid, "No answer from the projector. Check its Wi-Fi status.")
                response.optString("status") == "SUCCESS" ->
                    JoinResult.Disconnected(ssid, if (response.has("joinedSsid")) response.optString("joinedSsid") else null)
                else -> JoinResult.DisconnectFailed(ssid, response.optString("message", "Couldn't disconnect from $ssid"))
            }
            _state.update { it.copy(disconnecting = null, result = result) }
            loadStatus()
        }
    }

    fun dismissResult() {
        _state.update { it.copy(result = null) }
    }

    companion object {
        /** CineAgent may first turn Wi-Fi on (up to 6 s) and then waits up to 5 s for the scan. */
        private const val SCAN_TIMEOUT_MS = 20_000L
        /** CineAgent may spend up to 6 s turning Wi-Fi on, 8 s handing the network to its helper
         *  and 30 s waiting for the join; this covers all three. */
        private const val JOIN_TIMEOUT_MS = 50_000L
        /** CineAgent waits up to 10 s for the projector to drop off Wi-Fi (+ 8 s for its helper),
         *  then watches 5 s for it joining another saved network. */
        private const val DISCONNECT_TIMEOUT_MS = 25_000L
    }
}
