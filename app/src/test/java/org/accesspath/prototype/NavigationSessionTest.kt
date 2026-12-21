package org.accesspath.prototype

import org.junit.Assert.*
import org.junit.Test

class NavigationSessionTest {
    @Test fun destinationNeedsPosition() {
        val state = NavigationSession().selectDestination("restroom")
        assertEquals(NavPhase.NEED_POSITION, state.phase)
        assertNull(state.route)
    }
    @Test fun confirmedCheckpointBuildsRoute() {
        val state = NavigationSession().selectDestination("restroom").confirmNode("entrance")
        assertEquals(NavPhase.READY, state.phase)
        assertEquals(39, state.route?.meters)
    }
    @Test fun pauseAndResumePreserveDestination() {
        val state = NavigationSession().selectDestination("restroom").confirmNode("entrance")
        assertEquals(NavPhase.READY, state.pause().resume().phase)
        assertEquals("restroom", state.pause().resume().destination)
    }
    @Test fun confirmedBlockReroutes() {
        val state = NavigationSession().selectDestination("restroom").confirmNode("entrance").blockEdge("junction", "north")
        assertTrue(state.route!!.nodes.any { it.id == "south" })
    }
    @Test fun arrivalNeedsExplicitCheckpoint() {
        val state = NavigationSession().selectDestination("restroom").confirmNode("entrance")
        assertEquals(NavPhase.READY, state.phase)
        assertEquals(NavPhase.ARRIVED, state.confirmNode("restroom").phase)
    }
    @Test fun stopClearsState() = assertEquals(NavPhase.IDLE, NavigationSession().selectDestination("restroom").confirmNode("entrance").stop().phase)
}
