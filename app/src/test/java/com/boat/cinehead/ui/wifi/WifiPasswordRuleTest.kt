package com.boat.cinehead.ui.wifi

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review #37: the Wi-Fi password rule (same as CineAgent's WifiProvisioner.passwordProblem). */
class WifiPasswordRuleTest {
    private val hex64 = "0123456789abcdefABCDEF0123456789abcdef0123456789abcdef0123456789"

    @Test fun wpaAcceptsEightToSixtyThree() {
        assertFalse(isValidWifiPassword(SECURITY_WPA, "a".repeat(7)))
        assertTrue(isValidWifiPassword(SECURITY_WPA, "a".repeat(8)))
        assertTrue(isValidWifiPassword(SECURITY_WPA, "a".repeat(63)))
    }

    @Test fun wpaAcceptsSixtyFourHexOnly() {
        assertTrue(hex64.length == 64)
        assertTrue(isValidWifiPassword(SECURITY_WPA, hex64))
        assertFalse(isValidWifiPassword(SECURITY_WPA, "g" + hex64.drop(1))) // 64 chars, not hex
        assertFalse(isValidWifiPassword(SECURITY_WPA, hex64 + "0"))         // 65 hex
    }

    /** The projector's Android refuses WPA3 passwords over 63 (and a hex key is WPA2 only). */
    @Test fun wpa3AcceptsEightToSixtyThree() {
        assertFalse(isValidWifiPassword(SECURITY_SAE, "a".repeat(7)))
        assertTrue(isValidWifiPassword(SECURITY_SAE, "a".repeat(8)))
        assertTrue(isValidWifiPassword(SECURITY_SAE, "x".repeat(63)))
        assertFalse(isValidWifiPassword(SECURITY_SAE, "x".repeat(64)))
        assertFalse(isValidWifiPassword(SECURITY_SAE, hex64))
    }

    @Test fun openNeedsNoPassword() {
        assertTrue(isValidWifiPassword(SECURITY_OPEN, ""))
    }
}
