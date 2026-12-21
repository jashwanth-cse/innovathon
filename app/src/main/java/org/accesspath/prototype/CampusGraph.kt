package org.accesspath.prototype

import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class CampusPoint(val x: Double, val y: Double)
data class CampusNode(val id: String, val name: String, val floor: String, val point: CampusPoint, val facility: String?)
data class CampusEdge(val id: String, val from: String, val to: String, val meters: Double, val hazards: List<String>, val accessible: Boolean)
data class CampusRoom(val id: String, val label: String, val x: Double, val y: Double, val width: Double, val height: Double)
data class CampusPack(val id: String, val name: String, val disclaimer: String, val width: Double, val height: Double,
                      val floors: List<String>, val nodes: List<CampusNode>, val edges: List<CampusEdge>, val rooms: List<CampusRoom>, val svg: String) {
    fun validate() {
        require(id.isNotBlank() && width > 0 && height > 0 && floors.isNotEmpty())
        require(nodes.isNotEmpty() && nodes.map { it.id }.toSet().size == nodes.size)
        val ids = nodes.map { it.id }.toSet()
        require(nodes.all { it.floor in floors && it.point.x in 0.0..width && it.point.y in 0.0..height })
        require(edges.map { it.id }.toSet().size == edges.size)
        require(edges.all { it.from in ids && it.to in ids && it.from != it.to && it.meters.isFinite() && it.meters > 0 })
        require(nodes.all { node -> node.facility == null || node.facility.isNotBlank() })
    }
}

enum class CampusProfile { ACCESSIBILITY_FIRST, SHORTEST }
data class CampusPin(val edgeId: String, val fraction: Double, val point: CampusPoint)
data class CampusSegment(val edgeId: String, val meters: Double, val hazards: List<String>)
data class CampusPathPoint(val id: String, val name: String, val point: CampusPoint)
data class CampusRoute(val points: List<CampusPathPoint>, val segments: List<CampusSegment>, val meters: Double,
                       val profile: CampusProfile) {
    val hazards: List<String> get() = segments.flatMap { it.hazards }.distinct()
    val estimatedSeconds: Int get() = (meters / 0.9).toInt()
}

class CampusGraph(private val pack: CampusPack) {
    init { pack.validate() }
    private val nodeById = pack.nodes.associateBy { it.id }
    private val hardHazards = setOf("stairs", "narrow passage", "standing planter", "blocked", "obstacle")

    fun snap(point: CampusPoint, excludedEdges: Set<String> = emptySet(), requireVerifiedAccessible: Boolean = true): CampusPin {
        val candidates = pack.edges.filter { it.id !in excludedEdges && (!requireVerifiedAccessible || it.accessible) && it.hazards.none { hazard -> hazard in hardHazards } }
        require(candidates.isNotEmpty())
        return candidates.map { edge ->
            val a = nodeById.getValue(edge.from).point
            val b = nodeById.getValue(edge.to).point
            val dx = b.x - a.x
            val dy = b.y - a.y
            val fraction = (((point.x - a.x) * dx + (point.y - a.y) * dy) / (dx * dx + dy * dy)).coerceIn(0.0, 1.0)
            val snapped = CampusPoint(a.x + dx * fraction, a.y + dy * fraction)
            Triple(CampusPin(edge.id, fraction, snapped), hypot(point.x - snapped.x, point.y - snapped.y), edge.id)
        }.minWith(compareBy<Triple<CampusPin, Double, String>> { it.second }.thenBy { it.third }).first
    }

    fun route(pin: CampusPin, destination: String, profile: CampusProfile, blocked: Set<String> = emptySet()): CampusRoute? {
        if (destination !in nodeById || pin.edgeId !in pack.edges.map { it.id }) return null
        val pinEdge = pack.edges.first { it.id == pin.edgeId }
        if (pinEdge.id in blocked) return null
        val temporary = listOf(
            CampusEdge("_pin_a", "_pin", pinEdge.from, pinEdge.meters * pin.fraction, pinEdge.hazards, pinEdge.accessible),
            CampusEdge("_pin_b", "_pin", pinEdge.to, pinEdge.meters * (1 - pin.fraction), pinEdge.hazards, pinEdge.accessible)
        )
        val allEdges = pack.edges.filter { it.id != pinEdge.id } + temporary
        val distances = mutableMapOf("_pin" to 0.0)
        val previous = mutableMapOf<String, Pair<String, CampusEdge>>()
        val queue = PriorityQueue(compareBy<Pair<Double, String>> { it.first }.thenBy { it.second })
        queue.add(0.0 to "_pin")
        while (queue.isNotEmpty()) {
            val (cost, current) = queue.remove()
            if (cost > (distances[current] ?: Double.POSITIVE_INFINITY) + 1e-7) continue
            if (current == destination) break
            for (edge in allEdges) {
                if (edge.id in blocked || (edge.from != current && edge.to != current)) continue
                if (profile == CampusProfile.ACCESSIBILITY_FIRST && (!edge.accessible || edge.hazards.any { it in hardHazards })) continue
                val next = if (edge.from == current) edge.to else edge.from
                val weight = edge.meters * if (profile == CampusProfile.ACCESSIBILITY_FIRST && edge.hazards.isNotEmpty()) 2.5 else 1.0
                val candidate = cost + weight
                if (candidate + 1e-7 < (distances[next] ?: Double.POSITIVE_INFINITY)) {
                    distances[next] = candidate
                    previous[next] = current to edge
                    queue.add(candidate to next)
                }
            }
        }
        if (destination !in distances) return null
        val ids = mutableListOf(destination)
        val segments = mutableListOf<CampusSegment>()
        while (ids.last() != "_pin") {
            val (parent, edge) = previous[ids.last()] ?: return null
            ids.add(parent)
            segments.add(CampusSegment(if (edge.id.startsWith("_pin")) pinEdge.id else edge.id, edge.meters, edge.hazards))
        }
        ids.reverse(); segments.reverse()
        val points = ids.map { id -> if (id == "_pin") CampusPathPoint(id, "Starting pin", pin.point)
                               else nodeById.getValue(id).let { CampusPathPoint(id, it.name, it.point) } }
        return CampusRoute(points, segments, segments.sumOf { it.meters }, profile)
    }

    fun facilities() = pack.nodes.filter { it.facility != null }
    fun pack() = pack
}

object CampusGuidance {
    fun instruction(route: CampusRoute, currentIndex: Int): String {
        if (currentIndex >= route.points.lastIndex) return "Demo arrival at ${route.points.last().name}."
        val current = route.points[currentIndex]
        val next = route.points[currentIndex + 1]
        val turn = if (currentIndex == 0) "Continue" else {
            val previous = route.points[currentIndex - 1].point
            val inX = current.point.x - previous.x; val inY = current.point.y - previous.y
            val outX = next.point.x - current.point.x; val outY = next.point.y - current.point.y
            val angle = Math.toDegrees(atan2(inX * outY - inY * outX, inX * outX + inY * outY))
            when {
                abs(angle) < 25 -> "Continue straight"
                angle > 0 -> "Turn right"
                else -> "Turn left"
            }
        }
        val segment = route.segments[currentIndex]
        val hazard = if (segment.hazards.isEmpty()) "" else " Caution: ${segment.hazards.joinToString()} ahead."
        return "$turn toward ${next.name}.$hazard"
    }
}
