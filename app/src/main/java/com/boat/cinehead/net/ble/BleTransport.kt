package com.boat.cinehead.net.ble

import com.boat.cinehead.util.SafeLog
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.boat.cinehead.net.CineAgentErrorCodes
import com.boat.cinehead.net.ProtocolMismatchException
import com.boat.cinehead.net.AgentVersionPolicy
import com.boat.cinehead.net.ProtocolVersion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The phone's only link to CineAgent (see [BleProtocol]): requests are written to RX in MTU-sized
 * chunks, responses/events arrive as TX notifications and are reassembled on '\n'. Requests and
 * responses are correlated by "id"; unsolicited "event" messages go to [onEvent].
 *
 * Opening the link: connect -> discover -> MTU -> read INFO -> fast interval -> subscribe to TX ->
 * HELLO handshake. No Android pairing (it fails on E1 firmware): the handshake sets up app-level
 * encryption ([SecureChannel]) and every line after it is encrypted both ways, so nothing
 * sensitive - keys, the Wi-Fi password - ever crosses the air in the clear. No popups.
 *
 * Android allows one outstanding GATT operation per connection, so every operation goes through
 * [gattOp], which issues it and suspends until its callback reports back.
 */
@SuppressLint("MissingPermission") // callers check BLUETOOTH_CONNECT before connecting
class BleTransport private constructor(
    private val context: Context,
    private val device: BluetoothDevice,
    /** Key #1, mixed into the channel keys. */
    private val sharedKey: String
) {

    private var gatt: BluetoothGatt? = null
    private var rx: BluetoothGattCharacteristic? = null
    @Volatile private var mtu = DEFAULT_ATT_MTU
    @Volatile private var connected = false
    @Volatile private var closedByUser = false
    /** Set by the HELLO handshake; every line after it is encrypted. */
    @Volatile private var channel: SecureChannel? = null

    private val opMutex = Mutex()
    private val writeLock = Mutex()
    @Volatile private var pendingOp: CompletableDeferred<Int>? = null
    @Volatile private var lastReadValue: ByteArray? = null
    private val linkUp = CompletableDeferred<Boolean>()
    /** For work started from GATT callbacks (re-subscribing after a service change). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val idCounter = AtomicLong(1)
    private val pending = ConcurrentHashMap<Long, CompletableDeferred<JSONObject>>()
    /** When each reply's last byte arrived (elapsedRealtime), before decryption - for timing. */
    private val replyArrivedAt = ConcurrentHashMap<Long, Long>()
    private val rxBuffer = ByteArrayOutputStream()

    /** The projector's public INFO (deviceId, deviceName, model, versions, wifiConnected). */
    var info: JSONObject = JSONObject()
        private set

    @Volatile
    var onEvent: ((JSONObject) -> Unit)? = null

    /** Called once when the link ends on its own (projector gone, Bluetooth off, out of range).
     *  Not called for [close]. */
    @Volatile
    var onClosed: (() -> Unit)? = null

    val isConnected: Boolean get() = connected

    /** Sends a command and suspends for its matching response (by "id"), or null on
     *  timeout / link loss. */
    suspend fun sendCommand(cmd: String, params: Map<String, Any?> = emptyMap(), timeoutMs: Long = TIMEOUT_MS): JSONObject? =
        exchange(cmd, params, timeoutMs, encrypt = true)

    /** [encrypt] false only for the HELLO handshake itself. */
    private suspend fun exchange(cmd: String, params: Map<String, Any?>, timeoutMs: Long, encrypt: Boolean): JSONObject? {
        val id = idCounter.getAndIncrement()
        val request = JSONObject().apply {
            put("id", id)
            put("cmd", cmd)
            params.forEach { (key, value) -> if (value != null) put(key, value) }
        }
        val deferred = CompletableDeferred<JSONObject>()
        pending[id] = deferred
        val startedAt = SystemClock.elapsedRealtime()
        val marks = LongArray(2) // [0] write lock acquired, [1] last chunk acknowledged
        return try {
            if (!writeLine(request.toString(), encrypt, marks)) {
                Log.w(TAG, "$cmd (id=$id): write failed - connected=$connected")
                return null
            }
            val response = withTimeoutOrNull(timeoutMs) { deferred.await() }
            val doneAt = SystemClock.elapsedRealtime()
            if (response == null) {
                Log.w(TAG, "$cmd (id=$id): no response within ${timeoutMs}ms")
                Log.i(TIMING_TAG, "PHONE cmd=$cmd id=$id status=TIMEOUT total=${doneAt - startedAt}")
            } else {
                SafeLog.d(TAG, "$cmd (id=$id): ${doneAt - startedAt}ms ${SafeLog.reply(response)}")
                val arrivedAt = replyArrivedAt[id] ?: doneAt
                // queue: waiting for the link (another command's write); write: request chunks out
                // and acknowledged by the projector; wait: from that ack to the reply's last byte
                // (projector work + notification); deliver: decrypt, parse, resume the caller.
                Log.i(
                    TIMING_TAG,
                    "PHONE cmd=$cmd id=$id status=${response.optString("status")} total=${doneAt - startedAt} " +
                        "queue=${marks[0] - startedAt} write=${marks[1] - marks[0]} " +
                        "wait=${arrivedAt - marks[1]} deliver=${doneAt - arrivedAt}"
                )
            }
            response
        } catch (e: Exception) {
            Log.w(TAG, "$cmd (id=$id): send/await threw", e)
            null
        } finally {
            pending.remove(id)
            replyArrivedAt.remove(id)
        }
    }

    fun close() {
        closedByUser = true
        teardown()
    }

    // ---------------------------------------------------------------- writing

    /** Writes one JSON line in MTU-sized chunks; lines never interleave thanks to [writeLock].
     *  Sealed inside the lock, so sequence numbers go out in the order they were assigned. */
    private suspend fun writeLine(line: String, encrypt: Boolean, marks: LongArray): Boolean = writeLock.withLock {
        marks[0] = SystemClock.elapsedRealtime()
        val characteristic = rx ?: return false
        val text = if (encrypt) channel?.seal(line) ?: return false else line
        val payload = (text + "\n").toByteArray(Charsets.UTF_8)
        val chunkSize = (mtu - 3).coerceIn(20, MAX_CHUNK)
        var start = 0
        while (start < payload.size) {
            val end = minOf(start + chunkSize, payload.size)
            val chunk = payload.copyOfRange(start, end)
            val status = gattOp { g -> writeCharacteristic(g, characteristic, chunk) }
            if (status != BluetoothGatt.GATT_SUCCESS) return false
            start = end
        }
        marks[1] = SystemClock.elapsedRealtime()
        true
    }

    @Suppress("DEPRECATION")
    private fun writeCharacteristic(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            c.value = value
            g.writeCharacteristic(c)
        }

    @Suppress("DEPRECATION")
    private fun writeDescriptor(g: BluetoothGatt, d: BluetoothGattDescriptor, value: ByteArray): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, value) == BluetoothStatusCodes.SUCCESS
        } else {
            d.value = value
            g.writeDescriptor(d)
        }

    /** Issues one GATT operation and suspends for the status its callback reports, or a
     *  failure status if it couldn't be issued, timed out, or the link dropped. */
    private suspend fun gattOp(issue: (BluetoothGatt) -> Boolean): Int = opMutex.withLock {
        val g = gatt ?: return@withLock STATUS_FAILED
        val deferred = CompletableDeferred<Int>()
        pendingOp = deferred
        try {
            if (!issue(g)) return@withLock STATUS_FAILED
            withTimeoutOrNull(OP_TIMEOUT_MS) { deferred.await() } ?: STATUS_FAILED
        } finally {
            pendingOp = null
        }
    }

    private fun completeOp(status: Int) {
        pendingOp?.complete(status)
    }

    // ---------------------------------------------------------------- reading

    private fun onTxBytes(bytes: ByteArray) {
        val receivedAt = SystemClock.elapsedRealtime()
        val lines = mutableListOf<String>()
        synchronized(rxBuffer) {
            for (b in bytes) {
                if (b == '\n'.code.toByte()) {
                    lines.add(rxBuffer.toString(Charsets.UTF_8.name()))
                    rxBuffer.reset()
                } else {
                    rxBuffer.write(b.toInt())
                }
            }
        }
        for (line in lines) {
            if (line.isBlank()) continue
            val outer = try {
                JSONObject(line)
            } catch (e: Exception) {
                continue
            }
            val current = channel
            val json = when {
                outer.has(SecureChannel.FIELD) -> {
                    val plain = current?.open(outer.optString(SecureChannel.FIELD))
                    if (plain == null) {
                        Log.w(TAG, "Dropped an undecryptable line from the projector")
                        continue
                    }
                    runCatching { JSONObject(plain) }.getOrNull() ?: continue
                }
                // Plaintext is only expected before the handshake (its own reply).
                current != null -> continue
                else -> outer
            }
            if (json.has("id")) {
                val replyId = idAsLong(json.get("id"))
                val waiter = pending.remove(replyId)
                if (waiter != null) {
                    replyArrivedAt[replyId] = receivedAt
                    waiter.complete(json)
                }
            } else if (json.has("event")) {
                onEvent?.invoke(json)
            }
        }
    }

    private fun idAsLong(id: Any): Long = when (id) {
        is Number -> id.toLong()
        else -> id.toString().toLongOrNull() ?: -1L
    }

    // ---------------------------------------------------------------- link

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                linkUp.complete(true)
                return
            }
            Log.w(TAG, "Link down (status=$status, newState=$newState)")
            linkUp.complete(false)
            val wasConnected = connected
            teardown()
            if (wasConnected && !closedByUser) onClosed?.invoke()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) = completeOp(status)

        /**
         * 27 Nov 2026: the projector's list of Bluetooth services changed while connected - E1
         * sends this when another app's own Bluetooth service goes away (Spotify TV's, when
         * CineAgent closed Spotify). Android then drops what it knew about the services, our
         * notifications stop arriving, and the phone used to sit through 4 missed heartbeats
         * (20 s) into Reconnecting. Find our service again and re-subscribe on the same link.
         */
        override fun onServiceChanged(g: BluetoothGatt) {
            if (!connected) return
            Log.w(TAG, "Projector's Bluetooth services changed - re-subscribing on the same link")
            scope.launch { resubscribe() }
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = newMtu
            completeOp(status)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            lastReadValue = value
            completeOp(status)
        }

        @Deprecated("Pre-33 path; 33+ delivers the value through the overload above")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                lastReadValue = c.value
                completeOp(status)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = completeOp(status)

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = completeOp(status)

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid == BleProtocol.TX_UUID) onTxBytes(value)
        }

        @Deprecated("Pre-33 path; 33+ delivers the value through the overload above")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && c.uuid == BleProtocol.TX_UUID) {
                onTxBytes(c.value ?: return)
            }
        }
    }

    /** After [BluetoothGattCallback.onServiceChanged]: discover again, take the new RX / TX and
     *  turn notifications back on. If only another app's service changed, the encrypted session goes
     *  on. If CineAgent itself restarted (update, crash), the link stays up but the new CineAgent
     *  doesn't know our session: 23 Dec 2026, every command failed for 40 s until the heartbeat gave
     *  up. So when our service is gone, or a PING after re-subscribing gets no answer, the link is
     *  ended here and the normal reconnect logs in again. */
    private suspend fun resubscribe() {
        val g = gatt ?: return
        if (gattOp { it.discoverServices() } != BluetoothGatt.GATT_SUCCESS) {
            Log.w(TAG, "Re-subscribe: service discovery failed")
            return
        }
        val service = g.getService(BleProtocol.SERVICE_UUID) ?: run {
            Log.w(TAG, "Re-subscribe: CineAgent service gone")
            dropDeadSession("CineAgent stopped")
            return
        }
        val tx = service.getCharacteristic(BleProtocol.TX_UUID) ?: return
        val newRx = service.getCharacteristic(BleProtocol.RX_UUID) ?: return
        val cccd = tx.getDescriptor(BleProtocol.CCCD_UUID) ?: return
        rx = newRx
        if (!g.setCharacteristicNotification(tx, true)) {
            Log.w(TAG, "Re-subscribe: setCharacteristicNotification failed")
            return
        }
        val status = gattOp { writeDescriptor(it, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
        Log.i(TAG, "Re-subscribe after service change: status=$status")
        if (sendCommand("PING", timeoutMs = SESSION_CHECK_MS) == null) dropDeadSession("no answer on the old session")
    }

    /** The link is still up but our session isn't: report it as closed, so a new login follows. */
    private fun dropDeadSession(reason: String) {
        if (!connected || closedByUser) return
        Log.w(TAG, "Session lost ($reason) - connecting again")
        teardown()
        onClosed?.invoke()
    }

    private fun teardown() {
        scope.cancel()
        connected = false
        pendingOp?.complete(STATUS_FAILED)
        pending.values.forEach { it.cancel() }
        pending.clear()
        val g = gatt
        gatt = null
        rx = null
        try {
            g?.disconnect()
            g?.close()
        } catch (t: Throwable) {
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun readCharacteristic(c: BluetoothGattCharacteristic): ByteArray? {
        lastReadValue = null
        val status = gattOp { it.readCharacteristic(c) }
        return if (status == BluetoothGatt.GATT_SUCCESS) lastReadValue else null
    }

    /** Opens the link; null on success, otherwise the reason. */
    private suspend fun open(): Throwable? {
        val g = withContext(Dispatchers.Main) {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_2M_MASK)
        } ?: return IllegalStateException("connectGatt failed")
        gatt = g
        if (withTimeoutOrNull(CONNECT_TIMEOUT_MS) { linkUp.await() } != true) return IllegalStateException("Link not established")

        if (gattOp { it.discoverServices() } != BluetoothGatt.GATT_SUCCESS) return IllegalStateException("Service discovery failed")
        val service = g.getService(BleProtocol.SERVICE_UUID)
            ?: return IllegalStateException("CineAgent service not found on ${device.address}")
        // Best effort: a smaller MTU only means more chunks.
        gattOp { it.requestMtu(REQUESTED_MTU) }

        // Public, unencrypted: tells the projector this is a CineHead phone (the signed CineAgent
        // then confirms the pairing itself) and gives the phone the projector's ID and name.
        val infoChar = service.getCharacteristic(BleProtocol.INFO_UUID)
            ?: return IllegalStateException("INFO characteristic missing")
        val infoBytes = readCharacteristic(infoChar) ?: return IllegalStateException("Couldn't read projector info")
        info = runCatching { JSONObject(String(infoBytes, Charsets.UTF_8)) }.getOrDefault(JSONObject())

        val tx = service.getCharacteristic(BleProtocol.TX_UUID) ?: return IllegalStateException("TX missing")
        rx = service.getCharacteristic(BleProtocol.RX_UUID) ?: return IllegalStateException("RX missing")
        val cccd = tx.getDescriptor(BleProtocol.CCCD_UUID) ?: return IllegalStateException("TX descriptor missing")
        if (!g.setCharacteristicNotification(tx, true)) return IllegalStateException("setCharacteristicNotification failed")
        var status = gattOp { writeDescriptor(it, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
        if (status != BluetoothGatt.GATT_SUCCESS && gatt != null) {
            // One short retry: some stacks reject the first descriptor write right after connecting.
            delay(SUBSCRIBE_RETRY_DELAY_MS)
            status = gattOp { writeDescriptor(it, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) }
        }
        if (status != BluetoothGatt.GATT_SUCCESS) return IllegalStateException("Subscribe failed (status=$status)")
        // 15 Dec 2026: short pause before the first write. Slower projector Bluetooth stacks (M1 Plus,
        // Realtek) get a moment to settle after the subscribe before HELLO arrives.
        delay(POST_SUBSCRIBE_DELAY_MS)

        // App-level encryption for everything that follows.
        val mine = SecureChannel.Handshake()
        val reply = exchange(
            "HELLO",
            mapOf("pub" to mine.publicKey, "nonce" to mine.nonceText, "protocolVersion" to ProtocolVersion.PHONE),
            HANDSHAKE_TIMEOUT_MS, encrypt = false
        ) ?: return IllegalStateException("No handshake reply")
        // Security step 2: the projector refused this app's version.
        if (reply.optInt("errorCode") == CineAgentErrorCodes.UPGRADE_REQUIRED) {
            Log.w(TAG, "Projector requires protocol ${reply.optInt("minProtocolVersion")}, this app is ${ProtocolVersion.PHONE}")
            return ProtocolMismatchException(updatePhone = true)
        }
        if (reply.optString("status") != "SUCCESS") return IllegalStateException("Handshake refused: ${reply.optString("message")}")
        // ...and this app refuses a projector below its minimum. Older projectors put the version
        // only in the INFO characteristic, not in the HELLO reply.
        val projectorVersion = reply.optInt("protocolVersion", info.optInt("protocolVersion", 0))
        if (projectorVersion < ProtocolVersion.MIN_PROJECTOR) {
            Log.w(TAG, "Projector protocol $projectorVersion < ${ProtocolVersion.MIN_PROJECTOR}")
            return ProtocolMismatchException(updatePhone = false)
        }
        // 16 Dec 2026: phone-side force update. minVersion (Firebase, saved on the phone) newer
        // than this projector's CineAgent -> refused, also when the projector is offline or was
        // factory reset (it never read the force update itself). No saved value -> allowed.
        if (AgentVersionPolicy.isProjectorTooOld(context, reply.optString("agentVersion", "").ifBlank { null })) {
            return ProtocolMismatchException(updatePhone = false)
        }
        channel = SecureChannel.establish(
            SecureChannel.Role.PHONE, mine, reply.optString("pub"), reply.optString("nonce"), sharedKey
        ) ?: return IllegalStateException("Invalid handshake reply")

        connected = true
        Log.i(TAG, "Connected to ${device.address} (mtu=$mtu, encrypted)")
        // Snappy D-pad: 7.5-15ms connection interval while connected. 15 Dec 2026: asked only now,
        // after the handshake. Asked earlier (before subscribing) the interval changed while the
        // HELLO write was in flight, and on M1 Plus-type projectors (Bluetooth 04:4A:69:...) that
        // write was lost: the link stalled until its 5 s timeout -> "Could not connect".
        g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
        return null
    }

    companion object {
        private const val TAG = "BleTransport"
        /** One tag for every timing line, phone and projector: `adb logcat -s CineTiming`. */
        const val TIMING_TAG = "CineTiming"
        private const val DEFAULT_ATT_MTU = 23
        private const val REQUESTED_MTU = 517
        private const val MAX_CHUNK = 512
        private const val CONNECT_TIMEOUT_MS = 10_000L
        private const val OP_TIMEOUT_MS = 5_000L
        private const val HANDSHAKE_TIMEOUT_MS = 5_000L
        private const val SUBSCRIBE_RETRY_DELAY_MS = 600L
        private const val POST_SUBSCRIBE_DELAY_MS = 300L
        private const val STATUS_FAILED = -1
        private const val ATTEMPTS = 3 // 15 Dec 2026: M1 Plus Bluetooth sometimes stalls ~10 s after connecting; a 3rd try gets through
        /** How long a command waits for its reply before "Command timed out". */
        private const val TIMEOUT_MS = 10_000L
        /** One check after CineAgent's service changed: does it still know our session? */
        private const val SESSION_CHECK_MS = 3_000L
        /** Heartbeat PINGs keep the shorter wait, so a dead link is noticed quickly; CineAgent
         *  answers PING at once, never behind other commands. */
        const val PING_TIMEOUT_MS = 5000L

        /**
         * Connects, subscribes and sets up the encrypted channel ([sharedKey] is Key #1). Retries
         * once, since the first connectGatt after a scan commonly fails with the generic status 133.
         */
        suspend fun connect(context: Context, device: BluetoothDevice, sharedKey: String): Result<BleTransport> {
            // Background re-read of CineAgent minVersion for the next connect (this one uses the saved value).
            AgentVersionPolicy.refresh(context)
            var lastError: Throwable? = null
            repeat(ATTEMPTS) { attempt ->
                val transport = BleTransport(context.applicationContext, device, sharedKey)
                val error = transport.open() ?: return Result.success(transport)
                transport.close()
                // A version mismatch never goes away by retrying.
                if (error is ProtocolMismatchException) return Result.failure(error)
                lastError = error
                Log.w(TAG, "Connect attempt ${attempt + 1}/$ATTEMPTS to ${device.address} failed: ${error.message}")
                delay(if (attempt == 0) 500L else 1500L)
            }
            return Result.failure(lastError ?: IllegalStateException("Couldn't connect to the projector over Bluetooth"))
        }

    }
}
