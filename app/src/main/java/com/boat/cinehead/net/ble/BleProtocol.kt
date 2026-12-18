package com.boat.cinehead.net.ble

import java.util.UUID

// BLE GATT contract shared with CineAgent (CineAgent/.../net/BleProtocol.kt - keep both copies
// identical apart from the package line). One serial-style channel carries newline-delimited
// UTF-8 JSON: the phone writes request bytes to RX, CineAgent notifies response/event bytes on TX.
// Either side may split a line across any number of chunks; the receiver reassembles on '\n'.
//
// Security: no Android pairing (it fails on E1 firmware). The phone's first line is a HELLO ECDH
// handshake, after which every line is AES-GCM encrypted (SecureChannel). Inside that channel the
// phone proves itself with the existing keys:
//   {"cmd":"REGISTER","key":<Key #1>,"clientId":...}  -> a session (Key #2) for this phone
//   {"cmd":"AUTH","sessionId":...,"sessionKey":...}   -> must succeed before any other command
//   {"cmd":"DISCONNECT","sessionId":...,"sessionKey":...} -> deletes this phone's Key #2
object BleProtocol {
    val SERVICE_UUID: UUID = UUID.fromString("6b1c0001-5c3e-4f0a-9a3b-b0a7c1ae4e01")
    /** Phone -> projector, Write (with response): request chunks. */
    val RX_UUID: UUID = UUID.fromString("6b1c0002-5c3e-4f0a-9a3b-b0a7c1ae4e01")
    /** Projector -> phone, Notify: response/event chunks. */
    val TX_UUID: UUID = UUID.fromString("6b1c0003-5c3e-4f0a-9a3b-b0a7c1ae4e01")
    /** Read, no pairing needed: small JSON with name/model/version/Wi-Fi state. No secrets. */
    val INFO_UUID: UUID = UUID.fromString("6b1c0004-5c3e-4f0a-9a3b-b0a7c1ae4e01")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    // Scan-response manufacturer data: [version][flags][deviceId x4][name UTF-8...].
    // 0xFFFF is the Bluetooth SIG "no company / testing" ID - replace with boAt's assigned
    // company identifier before production.
    const val MANUFACTURER_ID = 0xFFFF
    const val ADV_VERSION: Byte = 1
    const val FLAG_WIFI_CONNECTED = 0x01
    /** Legacy scan response is 31 bytes: 2 AD header + 2 company ID + 6 fixed = 21 left for name. */
    const val MAX_ADV_NAME_BYTES = 21
}
