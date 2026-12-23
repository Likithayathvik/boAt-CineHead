package com.boat.cinehead.ui.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 23 Dec 2026: a projector once found stays in the list, in its place, however often it is refreshed. */
class ProjectorListTest {
    private data class P(val id: String, val address: String, val rssi: Int = -50)

    private fun merge(list: List<P>, found: P) = DiscoveryViewModel.merge(list, found, { it.id }, { it.address })

    @Test fun hearingOnlyOneKeepsTheOther() {
        var list = merge(merge(emptyList(), P("1", "A")), P("2", "B"))
        repeat(20) { list = merge(list, P("2", "B", rssi = -40 - it)) }
        assertEquals(listOf("1", "2"), list.map { it.id })
        assertEquals(-59, list[1].rssi)
    }

    @Test fun sameAdvertChangesNothing() {
        val list = listOf(P("1", "A"))
        assertSame(list, merge(list, P("1", "A")))
    }

    @Test fun reinstalledCineAgentReplacesItsOldEntry() {
        val list = merge(listOf(P("old", "A"), P("2", "B")), P("new", "A"))
        assertEquals(listOf("new", "2"), list.map { it.id })
    }

    @Test fun searchEndsOnlyWhenEveryListedProjectorWasHeard() {
        assertEquals(false, DiscoveryViewModel.allHeard(emptyList(), emptySet()))
        assertEquals(false, DiscoveryViewModel.allHeard(listOf("1", "2"), setOf("2")))
        assertEquals(true, DiscoveryViewModel.allHeard(listOf("1", "2"), setOf("2", "1")))
    }
}
