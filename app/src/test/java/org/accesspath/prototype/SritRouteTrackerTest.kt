package org.accesspath.prototype

import org.junit.Assert.*
import org.junit.Test

class SritRouteTrackerTest {
    private val route = CampusRoute(
        listOf(CampusPathPoint("a", "Start", CampusPoint(0.0, 0.0)),
               CampusPathPoint("b", "Junction", CampusPoint(0.0, 20.0)),
               CampusPathPoint("c", "End", CampusPoint(20.0, 20.0))),
        listOf(CampusSegment("ab", 20.0, emptyList()), CampusSegment("bc", 20.0, emptyList())),
        40.0, CampusProfile.SHORTEST)

    @Test fun projectsOnlyOntoMappedSegments() {
        val progress = SritRouteTracker.project(route, CampusPoint(3.0, 10.0))
        assertEquals(3.0, progress.offRouteMeters, .01)
        assertEquals(10.0, progress.alongMeters, .01)
        assertEquals(30.0, progress.remainingMeters, .01)
        assertEquals("Turn left", progress.direction)
    }

    @Test fun turnOrientationMatchesGeographicEastAndSouthAxes() {
        assertEquals("Turn left", SritRouteTracker.turnAt(route, 1))
        val right = CampusRoute(
            listOf(CampusPathPoint("a", "Start", CampusPoint(0.0, 0.0)),
                CampusPathPoint("b", "Junction", CampusPoint(20.0, 0.0)),
                CampusPathPoint("c", "End", CampusPoint(20.0, 20.0))),
            listOf(CampusSegment("ab", 20.0, emptyList()), CampusSegment("bc", 20.0, emptyList())),
            40.0, CampusProfile.SHORTEST)
        assertEquals("Turn right", SritRouteTracker.turnAt(right, 1))
    }

    @Test fun arrivalRequiresRouteEndProximity() {
        assertFalse(SritRouteTracker.project(route, CampusPoint(15.0, 25.1)).arrived)
        assertTrue(SritRouteTracker.project(route, CampusPoint(19.0, 21.0)).arrived)
    }

    @Test fun unverifiedEdgesCanBeSnappedWithoutAccessibleClaim() {
        val pack = CampusPack("srit", "SRIT", "", 100.0, 100.0, listOf("ground"),
            listOf(CampusNode("a", "A", "ground", CampusPoint(0.0, 0.0), null),
                   CampusNode("b", "B", "ground", CampusPoint(20.0, 0.0), "place")),
            listOf(CampusEdge("ab", "a", "b", 20.0, emptyList(), false)), emptyList(), "<svg/>")
        val graph = CampusGraph(pack)
        val pin = graph.snap(CampusPoint(4.0, 1.0), requireVerifiedAccessible = false)
        assertNotNull(graph.route(pin, "b", CampusProfile.SHORTEST))
        assertNull(graph.route(pin, "b", CampusProfile.ACCESSIBILITY_FIRST))
    }

    @Test fun freshStationaryFixKeepsGuidanceHealthyWithoutMovingPointer() {
        assertTrue(SritFixPolicy.usableForRoute(1000, 7f))
        assertFalse(SritFixPolicy.guidanceStale(3000))
        assertTrue(SritFixPolicy.guidanceStale(9000))
        assertFalse(SritFixPolicy.usableForRoute(1000, 25f))
        assertFalse(SritFixPolicy.usableForRoute(6000, 7f))
    }
}
