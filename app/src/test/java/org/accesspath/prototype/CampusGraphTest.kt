package org.accesspath.prototype

import org.junit.Assert.*
import org.junit.Test

class CampusGraphTest {
    private val a = CampusNode("a", "Entrance", "ground", CampusPoint(0.0, 0.0), "entrance")
    private val b = CampusNode("b", "Junction", "ground", CampusPoint(10.0, 0.0), null)
    private val c = CampusNode("c", "Steps", "ground", CampusPoint(20.0, 0.0), null)
    private val d = CampusNode("d", "Library", "ground", CampusPoint(20.0, 10.0), "library")
    private val e = CampusNode("e", "North corridor", "ground", CampusPoint(10.0, 10.0), null)
    private val edges = listOf(
        CampusEdge("ab", "a", "b", 10.0, emptyList(), true),
        CampusEdge("bc", "b", "c", 10.0, listOf("stairs"), false),
        CampusEdge("cd", "c", "d", 10.0, emptyList(), true),
        CampusEdge("be", "b", "e", 14.0, emptyList(), true),
        CampusEdge("ed", "e", "d", 14.0, emptyList(), true)
    )
    private fun pack(edges: List<CampusEdge> = this.edges) = CampusPack("test", "Test", "Fictional", 30.0, 20.0,
        listOf("ground"), listOf(a,b,c,d,e), edges, emptyList(), "<svg/>")
    private val start = CampusPin("ab", 0.0, a.point)

    @Test fun shortestUsesMappedSteps() {
        val route = CampusGraph(pack()).route(start, "d", CampusProfile.SHORTEST)!!
        assertEquals(30.0, route.meters, 0.01)
        assertEquals(listOf("stairs"), route.hazards)
    }
    @Test fun accessibleExcludesStepsEvenWhenLonger() {
        val route = CampusGraph(pack()).route(start, "d", CampusProfile.ACCESSIBILITY_FIRST)!!
        assertEquals(38.0, route.meters, 0.01)
        assertTrue(route.hazards.isEmpty())
    }
    @Test fun blockedEdgeReroutesShortest() {
        val route = CampusGraph(pack()).route(start, "d", CampusProfile.SHORTEST, setOf("bc"))!!
        assertEquals(38.0, route.meters, 0.01)
    }
    @Test fun disconnectedReturnsNoRoute() {
        val route = CampusGraph(pack()).route(start, "d", CampusProfile.ACCESSIBILITY_FIRST, setOf("be", "bc"))
        assertNull(route)
    }
    @Test fun invalidDestinationReturnsNoRoute() = assertNull(CampusGraph(pack()).route(start, "missing", CampusProfile.SHORTEST))
    @Test fun pinSnapsToCorridorRatherThanStairs() {
        val pin = CampusGraph(pack()).snap(CampusPoint(15.0, 1.0))
        assertTrue(pin.edgeId in setOf("ab", "cd", "be", "ed"))
        assertNotEquals("bc", pin.edgeId)
    }
    @Test fun pinSplitsEdgeDistance() {
        val pin = CampusGraph(pack()).snap(CampusPoint(5.0, 1.0))
        val route = CampusGraph(pack()).route(pin, "a", CampusProfile.SHORTEST)!!
        assertEquals(5.0, route.meters, 0.01)
    }
    @Test fun duplicateNodeRejected() {
        val duplicate = pack().copy(nodes = listOf(a, a, c))
        assertThrows(IllegalArgumentException::class.java) { CampusGraph(duplicate) }
    }
    @Test fun unknownEdgeEndpointRejected() {
        assertThrows(IllegalArgumentException::class.java) { CampusGraph(pack(edges + CampusEdge("bad", "b", "missing", 2.0, emptyList(), true))) }
    }
    @Test fun negativeDistanceRejected() {
        assertThrows(IllegalArgumentException::class.java) { CampusGraph(pack(edges + CampusEdge("bad", "b", "d", -1.0, emptyList(), true))) }
    }
    @Test fun facilityLookupUsesPack() = assertEquals(setOf("entrance", "library"), CampusGraph(pack()).facilities().map { it.facility }.toSet())
    @Test fun turnDirectionUsesGeometry() {
        val route = CampusGraph(pack()).route(start, "d", CampusProfile.ACCESSIBILITY_FIRST)!!
        assertTrue(CampusGuidance.instruction(route, 1).contains("right"))
        assertTrue(CampusGuidance.instruction(route, route.points.lastIndex).contains("arrival"))
    }
}
