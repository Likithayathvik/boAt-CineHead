package com.boat.cinehead.ui.wifi

import org.junit.Assert.assertEquals
import org.junit.Test

/** Second review #28: the "Disconnected" popup names the network the projector joined by itself. */
class DisconnectedMessageTest {
    @Test fun stayedOffWifi() =
        assertEquals("The projector is no longer connected to A.", disconnectedMessage("A", null))

    @Test fun joinedAnotherSavedNetwork() =
        assertEquals("Disconnected from A. The projector is now connected to B.", disconnectedMessage("A", "B"))

    @Test fun joinedNetworkWithUnreadableName() = assertEquals(
        "Disconnected from A. The projector is now connected to another saved Wi-Fi network.",
        disconnectedMessage("A", "")
    )
}
