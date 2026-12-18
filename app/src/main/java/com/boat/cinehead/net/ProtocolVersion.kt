package com.boat.cinehead.net

/**
 * Security step 2: protocol version check. The phone sends [PHONE] in its first message
 * (HELLO over BLE, AUTH over TCP); CineAgent refuses anything below its minimum with
 * UPGRADE_REQUIRED (1014). The phone in turn refuses a projector below [MIN_PROJECTOR].
 * Versions are "at least" checks, so a newer side still works with an older one that is
 * not below the minimum.
 */
object ProtocolVersion {
    /** This app's protocol version. */
    const val PHONE = 2
    /** The lowest CineAgent protocol version this app accepts. */
    const val MIN_PROJECTOR = 2

    const val UPDATE_PHONE_MESSAGE = "Please update the boAt CineHead app to connect to this projector"
    const val UPDATE_PROJECTOR_MESSAGE = "Please update CineAgent on the projector to connect"

    fun isUpdateMessage(message: String): Boolean =
        message == UPDATE_PHONE_MESSAGE || message == UPDATE_PROJECTOR_MESSAGE
}

/** The phone and the projector speak protocol versions the other side does not accept.
 *  Never retried: only an app update fixes it. */
class ProtocolMismatchException(val updatePhone: Boolean) : Exception(
    if (updatePhone) ProtocolVersion.UPDATE_PHONE_MESSAGE else ProtocolVersion.UPDATE_PROJECTOR_MESSAGE
)
