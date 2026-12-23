package com.boat.cinehead.net.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A CineAgent projector seen over BLE. [deviceId] is stable across BLE address rotation. */
data class BleProjector(
    val deviceId: String,
    val name: String,
    val wifiConnected: Boolean,
    val device: BluetoothDevice,
    val rssi: Int
)

/** Finds projectors by BleProtocol's service UUID and decodes their scan-response payload. */
@SuppressLint("MissingPermission") // guarded by hasPermissions()
class BleProjectorScanner(context: Context) {

    private val appContext = context.applicationContext
    private val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    val isBluetoothSupported: Boolean get() = adapter != null

    val isBluetoothEnabled: Boolean get() = adapter?.isEnabled == true

    /** Every projector advertisement received by ANY scan of this app, also the reconnect's search
     *  for the saved projector ([find]). The Discover list is built from this alone, so it shows a
     *  projector as soon as the phone hears it, and only projectors really heard. */
    private val _heard = MutableSharedFlow<BleProjector>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val heard: SharedFlow<BleProjector> = _heard

    /** When this app's recent scans started (elapsedRealtime), see [awaitScanSlot]. */
    private val scanStarts = ArrayDeque<Long>()

    /** Android silently gives an app NO results after 5 scan starts in 30 s. The Discover screen's
     *  repeated search waits here first; [MAX_SEARCH_STARTS] leaves room for the reconnect's own scans. */
    suspend fun awaitScanSlot() {
        while (true) {
            val wait = synchronized(scanStarts) { scanSlotDelay(scanStarts.toList(), android.os.SystemClock.elapsedRealtime()) }
            if (wait <= 0) return
            delay(wait)
        }
    }

    /** Scans for [windowMs], reporting each projector (again whenever its details change). */
    suspend fun scan(windowMs: Long = SCAN_WINDOW_MS, onFound: (BleProjector) -> Unit) {
        val scanner = scanner() ?: run {
            Log.w(TAG, "Scan not started: permission=${hasPermissions(appContext)} bluetoothOn=$isBluetoothEnabled")
            return
        }
        // 18 Dec 2026 (debug builds): one line per scan start/stop and per projector first seen,
        // to find why a scan sometimes shows nothing (Pixel 9a). Device id + RSSI only.
        val started = android.os.SystemClock.elapsedRealtime()
        synchronized(scanStarts) {
            scanStarts.addLast(started)
            while (scanStarts.size > 10) scanStarts.removeFirst()
        }
        var results = 0
        var noPayload = 0
        val seen = HashSet<String>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                results++
                val projector = parse(result)
                if (projector == null) {
                    noPayload++
                } else {
                    if (com.boat.cinehead.BuildConfig.DEBUG && seen.add(projector.deviceId)) {
                        Log.d(TAG, "Scan found ${projector.deviceId} rssi=${projector.rssi} after ${android.os.SystemClock.elapsedRealtime() - started} ms")
                    }
                    _heard.tryEmit(projector)
                    onFound(projector)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "Scan failed: $errorCode")
            }
        }
        try {
            if (com.boat.cinehead.BuildConfig.DEBUG) Log.d(TAG, "Scan start (${windowMs} ms)")
            scanner.startScan(filters(), settings(), callback)
            delay(windowMs)
        } catch (e: SecurityException) {
            Log.w(TAG, "Scan not permitted", e)
        } finally {
            runCatching { scanner.stopScan(callback) }
            if (com.boat.cinehead.BuildConfig.DEBUG) {
                Log.d(TAG, "Scan stop after ${android.os.SystemClock.elapsedRealtime() - started} ms: " +
                    "results=$results withoutPayload=$noPayload projectors=${seen.size}")
            }
        }
    }

    /** Scans until the projector with [deviceId] shows up, or null after [timeoutMs]. */
    suspend fun find(deviceId: String, timeoutMs: Long): BleProjector? = coroutineScope {
        val found = CompletableDeferred<BleProjector>()
        val scanJob = launch { scan(timeoutMs) { if (it.deviceId == deviceId) found.complete(it) } }
        val result = withTimeoutOrNull(timeoutMs) { found.await() }
        scanJob.cancel()
        result
    }

    private fun scanner() = if (hasPermissions(appContext) && isBluetoothEnabled) adapter?.bluetoothLeScanner else null

    private fun filters() = listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(BleProtocol.SERVICE_UUID)).build())

    private fun settings() = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()

    private fun parse(result: ScanResult): BleProjector? {
        // The payload lives in the scan response; a result without it is skipped and the
        // combined advertisement + scan response arrives right after.
        val data = result.scanRecord?.getManufacturerSpecificData(BleProtocol.MANUFACTURER_ID) ?: return null
        if (data.size < 6 || data[0] != BleProtocol.ADV_VERSION) return null
        val flags = data[1].toInt()
        val deviceId = data.copyOfRange(2, 6).joinToString("") { "%02x".format(it) }
        val name = String(data, 6, data.size - 6, Charsets.UTF_8).ifBlank { "CineHead" }
        return BleProjector(
            deviceId = deviceId,
            name = name,
            wifiConnected = flags and BleProtocol.FLAG_WIFI_CONNECTED != 0,
            device = result.device,
            rssi = result.rssi
        )
    }

    companion object {
        private const val TAG = "BleProjectorScanner"
        const val SCAN_WINDOW_MS = 4000L
        private const val SCAN_LIMIT_PERIOD_MS = 30_500L
        private const val MAX_SEARCH_STARTS = 4

        /** How long to wait before another scan may start: 0 while fewer than [MAX_SEARCH_STARTS]
         *  of [starts] (oldest first) are within the last [SCAN_LIMIT_PERIOD_MS]. */
        fun scanSlotDelay(starts: List<Long>, now: Long): Long {
            val recent = starts.filter { now - it < SCAN_LIMIT_PERIOD_MS }
            if (recent.size < MAX_SEARCH_STARTS) return 0
            return recent[recent.size - MAX_SEARCH_STARTS] + SCAN_LIMIT_PERIOD_MS - now
        }

        fun requiredPermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }

        fun hasPermissions(context: Context): Boolean = requiredPermissions().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

        /** Android 11 and older only return BLE scan results while Location is switched on. */
        fun locationNeededButOff(context: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return false
            val lm = context.getSystemService(LocationManager::class.java) ?: return false
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                !lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) && !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        }
    }
}
