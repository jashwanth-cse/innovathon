package org.accesspath.prototype

import android.content.Context
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class SritPlace(val id: String, val name: String, val longitude: Double, val latitude: Double,
                     val approachNode: String, val approachOffsetMeters: Double, val entranceVerified: Boolean)

class SritCampus private constructor(val graph: CampusGraph, val places: List<SritPlace>,
                                     private val west: Double, private val north: Double,
                                     private val scaleX: Double, private val scaleY: Double, private val margin: Double) {
    fun local(longitude: Double, latitude: Double) = CampusPoint((longitude - west) * scaleX + margin,
                                                               (north - latitude) * scaleY + margin)
    fun geographic(point: CampusPoint) = Pair(west + (point.x - margin) / scaleX, north - (point.y - margin) / scaleY)
    fun matchDestination(phrase: String): SritPlace? {
        val q = phrase.lowercase()
        val aliases = mapOf(
            "canteen" to listOf("உணவகம்", "சாப்பாட்டு", "कैंटीन", "भोजनालय"),
            "washroom" to listOf("கழிப்பறை", "शौचालय", "वॉशरूम"),
            "hostel" to listOf("விடுதி", "छात्रावास"),
            "auditorium" to listOf("அரங்கம்", "सभागार"),
            "stage" to listOf("மேடை", "मंच"),
            "parking" to listOf("வாகன நிறுத்தம்", "पार्किंग")
        )
        aliases.entries.firstOrNull { (_, words) -> words.any { it in q } }?.let { (key, _) ->
            places.firstOrNull { key in it.name.lowercase() }?.let { return it }
        }
        return places.firstOrNull { it.name.lowercase() in q || it.id.removePrefix("poi_").replace('_', ' ') in q }
            ?: when {
                "parking" in q -> places.firstOrNull { it.id == "poi_parking_slot" }
                "washroom" in q || "restroom" in q || "toilet" in q -> places.firstOrNull { it.id == "poi_washroom" }
                else -> null
            }
    }

    companion object {
        fun load(context: Context): SritCampus {
            val text = context.assets.open("srit.accesspack").bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            require(json.getString("source") == "USER_SUPPLIED_KML")
            val frame = json.getJSONObject("coordinate_system")
            val array = json.getJSONArray("pois")
            val places = (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                val point = item.getJSONArray("coordinate")
                SritPlace(item.getString("id"), item.getString("name"), point.getDouble(0), point.getDouble(1),
                          item.getString("approach_node"), item.getDouble("approach_offset_m"),
                          item.getBoolean("entrance_verified"))
            }
            return SritCampus(CampusGraph(CampusPackReader.read(text)), places,
                              frame.getDouble("geo_origin_lon"), frame.getDouble("geo_origin_lat"),
                              frame.getDouble("metres_per_degree_lon"), frame.getDouble("metres_per_degree_lat"),
                              frame.getDouble("margin_m"))
        }
    }
}

data class SritProgress(val matched: CampusPoint, val alongMeters: Double, val remainingMeters: Double,
                        val offRouteMeters: Double, val nextIndex: Int, val direction: String,
                        val arrived: Boolean)

object SritFixPolicy {
    fun usableForRoute(ageMs: Long, accuracyMeters: Float): Boolean = ageMs in 0..5_000 && accuracyMeters in 0f..12f
    fun guidanceStale(lastPreciseAgeMs: Long?): Boolean = lastPreciseAgeMs == null || lastPreciseAgeMs > 8_000
}

/** Pure route projection. Caller rejects stale/inaccurate GPS before invoking this. */
object SritRouteTracker {
    fun project(route: CampusRoute, fix: CampusPoint): SritProgress {
        require(route.points.size >= 2)
        var bestDistance = Double.POSITIVE_INFINITY
        var bestAlong = 0.0
        var bestPoint = route.points.first().point
        var bestIndex = 0
        var travelled = 0.0
        for (index in 0 until route.points.lastIndex) {
            val a = route.points[index].point
            val b = route.points[index + 1].point
            val dx = b.x - a.x; val dy = b.y - a.y
            val segment = hypot(dx, dy)
            if (segment < 0.01) continue
            val t = (((fix.x - a.x) * dx + (fix.y - a.y) * dy) / (segment * segment)).coerceIn(0.0, 1.0)
            val projection = CampusPoint(a.x + dx * t, a.y + dy * t)
            val distance = hypot(fix.x - projection.x, fix.y - projection.y)
            if (distance < bestDistance) {
                bestDistance = distance
                bestPoint = projection
                bestAlong = travelled + segment * t
                bestIndex = index
            }
            travelled += segment
        }
        val next = (bestIndex + 1).coerceAtMost(route.points.lastIndex)
        val remaining = (travelled - bestAlong).coerceAtLeast(0.0)
        val direction = if (next >= route.points.lastIndex) "Continue toward destination" else turnAt(route, next)
        return SritProgress(bestPoint, bestAlong, remaining, bestDistance, next, direction,
                            remaining <= 5.0 && bestDistance <= 5.0)
    }

    fun turnAt(route: CampusRoute, index: Int): String {
        if (index <= 0 || index >= route.points.lastIndex) return "Continue"
        val a = route.points[index - 1].point
        val b = route.points[index].point
        val c = route.points[index + 1].point
        val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
        val dot = (b.x - a.x) * (c.x - b.x) + (b.y - a.y) * (c.y - b.y)
        val degrees = Math.toDegrees(atan2(cross, dot))
        return when {
            abs(degrees) < 25 -> "Continue straight"
            degrees > 0 -> "Turn right"
            else -> "Turn left"
        }
    }
}
