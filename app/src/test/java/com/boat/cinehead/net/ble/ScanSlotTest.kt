package com.boat.cinehead.net.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android gives an app no scan results after 5 scan starts in 30 s; the search must stay under that. */
class ScanSlotTest {
    @Test fun freeWhileFewScans() = assertEquals(0L, BleProjectorScanner.scanSlotDelay(listOf(0L, 1000L, 2000L), 3000L))

    @Test fun waitsAfterFour() =
        assertEquals(27_500L, BleProjectorScanner.scanSlotDelay(listOf(0L, 1000L, 2000L, 2500L), 3000L))

    @Test fun repeatedRefreshNeverPassesTheLimit() {
        val starts = mutableListOf<Long>()
        var now = 0L
        repeat(50) {
            now += BleProjectorScanner.scanSlotDelay(starts, now).coerceAtLeast(0)
            starts += now
            now += 200 // the user keeps tapping
        }
        for (t in starts) assertTrue(starts.count { it in t until t + 30_000L } <= 4)
    }
}
