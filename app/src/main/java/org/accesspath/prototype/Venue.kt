package org.accesspath.prototype

import java.util.PriorityQueue

data class VenueNode(val id: String, val name: String, val x: Float, val y: Float, val facility: String? = null)
data class VenueEdge(val a: String, val b: String, val meters: Int) {
    init { require(meters >= 0) }
    val key: String get() = listOf(a, b).sorted().joinToString("|")
}
data class VenueRoute(val nodes: List<VenueNode>, val meters: Int)

object SampleVenue {
    const val title = "Sample College • Ground Floor"
    const val disclaimer = "Illustrative map. Start position and accessibility are unverified. Do not follow this route without sighted confirmation."
    val nodes = listOf(
        VenueNode("entrance", "Main entrance", 0.10f, 0.75f, "Exit"),
        VenueNode("reception", "Reception", 0.25f, 0.63f, "Reception"),
        VenueNode("junction", "Central junction", 0.46f, 0.60f),
        VenueNode("north", "North corridor", 0.66f, 0.30f),
        VenueNode("south", "South corridor", 0.66f, 0.80f),
        VenueNode("restroom", "Restroom", 0.89f, 0.25f, "Restroom"),
        VenueNode("water", "Drinking water", 0.86f, 0.43f, "Drinking water"),
        VenueNode("help", "Help desk", 0.85f, 0.60f, "Help desk"),
        VenueNode("classroom", "Classroom A", 0.89f, 0.76f, "Classroom"),
        VenueNode("elevator", "Elevator", 0.49f, 0.23f, "Elevator")
    )
    val edges = listOf(
        VenueEdge("entrance", "reception", 8), VenueEdge("reception", "junction", 10),
        VenueEdge("junction", "north", 14), VenueEdge("junction", "south", 14),
        VenueEdge("north", "restroom", 7), VenueEdge("north", "water", 6),
        VenueEdge("north", "elevator", 8), VenueEdge("south", "help", 7),
        VenueEdge("south", "classroom", 9), VenueEdge("north", "south", 19)
    )
    val facilities = nodes.filter { it.facility != null }
    fun route(from: String, to: String, blocked: Set<String> = emptySet()): VenueRoute? {
        if (nodes.none { it.id == from } || nodes.none { it.id == to }) return null
        val distance = mutableMapOf(from to 0)
        val previous = mutableMapOf<String, String>()
        val queue = PriorityQueue(compareBy<Pair<Int, String>> { it.first }.thenBy { it.second })
        queue.add(0 to from)
        while (queue.isNotEmpty()) {
            val (cost, current) = queue.remove()
            if (cost != distance[current]) continue
            if (current == to) break
            edges.filter { it.key !in blocked && (it.a == current || it.b == current) }.forEach { edge ->
                val next = if (edge.a == current) edge.b else edge.a
                val candidate = cost + edge.meters
                if (candidate < (distance[next] ?: Int.MAX_VALUE)) {
                    distance[next] = candidate
                    previous[next] = current
                    queue.add(candidate to next)
                }
            }
        }
        val total = distance[to] ?: return null
        val ids = mutableListOf(to)
        while (ids.last() != from) ids.add(previous[ids.last()] ?: return null)
        return VenueRoute(ids.asReversed().map { id -> nodes.first { it.id == id } }, total)
    }
}
