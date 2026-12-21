package org.accesspath.prototype

enum class NavPhase { IDLE, NEED_POSITION, READY, PAUSED, BLOCKED, ARRIVED }

data class NavigationSession(
    val destination: String? = null,
    val confirmedNode: String? = null,
    val route: VenueRoute? = null,
    val blockedEdges: Set<String> = emptySet(),
    val phase: NavPhase = NavPhase.IDLE
) {
    fun selectDestination(id: String): NavigationSession {
        if (SampleVenue.nodes.none { it.id == id }) return this
        return copy(destination = id, route = confirmedNode?.let { SampleVenue.route(it, id, blockedEdges) }, phase = if (confirmedNode == null) NavPhase.NEED_POSITION else NavPhase.READY)
    }

    fun confirmNode(id: String): NavigationSession {
        if (SampleVenue.nodes.none { it.id == id } || destination == null) return this
        val next = SampleVenue.route(id, destination, blockedEdges)
        return copy(confirmedNode = id, route = next, phase = when {
            id == destination -> NavPhase.ARRIVED
            next == null -> NavPhase.BLOCKED
            else -> NavPhase.READY
        })
    }

    fun blockEdge(a: String, b: String): NavigationSession {
        if (confirmedNode == null || destination == null) return this
        val updated = blockedEdges + VenueEdge(a, b, 0).key
        val next = SampleVenue.route(confirmedNode, destination, updated)
        return copy(blockedEdges = updated, route = next, phase = if (next == null) NavPhase.BLOCKED else NavPhase.READY)
    }

    fun pause() = if (phase == NavPhase.READY) copy(phase = NavPhase.PAUSED) else this
    fun resume() = if (phase == NavPhase.PAUSED && route != null) copy(phase = NavPhase.READY) else this
    fun stop() = NavigationSession()
    fun spokenSummary(): String = when (phase) {
        NavPhase.IDLE -> "No destination selected."
        NavPhase.NEED_POSITION -> "Sample destination selected. Confirm your current checkpoint before guidance."
        NavPhase.READY -> "Illustrative route to ${route?.nodes?.lastOrNull()?.name}. Next mapped node: ${route?.nodes?.getOrNull(1)?.name ?: "destination"}. Confirm orientation with a sighted person."
        NavPhase.PAUSED -> "Guidance paused."
        NavPhase.BLOCKED -> "No route in the sample map. Guidance paused."
        NavPhase.ARRIVED -> "Arrival confirmed by your checkpoint selection."
    }
}
