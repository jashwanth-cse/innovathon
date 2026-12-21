package org.accesspath.prototype

import org.junit.Assert.*
import org.junit.Test

class VenueTest {
    @Test fun shortestRouteIsDeterministic() {
        val route = SampleVenue.route("entrance", "restroom")!!
        assertEquals(listOf("entrance", "reception", "junction", "north", "restroom"), route.nodes.map { it.id })
        assertEquals(39, route.meters)
    }
    @Test fun confirmedBlockUsesAlternateCorridor() {
        val route = SampleVenue.route("entrance", "restroom", setOf(VenueEdge("junction", "north", 0).key))!!
        assertTrue(route.nodes.any { it.id == "south" })
    }
    @Test fun invalidDestinationHasNoRoute() { assertNull(SampleVenue.route("entrance", "missing")) }
    @Test fun blockedEntranceHasNoRoute() { assertNull(SampleVenue.route("entrance", "restroom", setOf(VenueEdge("entrance", "reception", 0).key))) }
}
