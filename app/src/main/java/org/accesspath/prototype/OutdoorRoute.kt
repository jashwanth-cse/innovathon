package org.accesspath.prototype

import org.json.JSONObject

data class GeoPoint(val longitude: Double, val latitude: Double) {
    fun valid() = longitude.isFinite() && latitude.isFinite() && longitude in -180.0..180.0 && latitude in -90.0..90.0
}

data class OutdoorPlace(val name: String, val point: GeoPoint, val category: String)
data class OutdoorRoute(val distanceMeters: Double, val points: List<GeoPoint>, val steps: List<String>)

object OutdoorRouteParser {
    private fun point(array: org.json.JSONArray): GeoPoint? = GeoPoint(array.getDouble(0), array.getDouble(1)).takeIf { it.valid() }

    fun places(body: String): List<OutdoorPlace> {
        val array = JSONObject(body).getJSONArray("places")
        return (0 until minOf(array.length(), 10)).mapNotNull { index ->
            val item = array.getJSONObject(index)
            val location = point(item.getJSONArray("coordinate")) ?: return@mapNotNull null
            OutdoorPlace(item.optString("name").take(80).ifBlank { "Unnamed facility" }, location, item.optString("category").take(50))
        }
    }

    fun route(body: String): OutdoorRoute {
        val json = JSONObject(body)
        val distance = json.getDouble("distanceMeters")
        require(distance.isFinite() && distance > 0 && distance <= 6_000_000)
        val geometry = json.getJSONArray("points")
        require(geometry.length() in 2..3000)
        val points = (0 until geometry.length()).map { point(geometry.getJSONArray(it)) ?: error("Invalid route point") }
        val rawSteps = json.getJSONArray("steps")
        val steps = (0 until minOf(rawSteps.length(), 100)).map { rawSteps.getString(it).take(120) }.filter { it.isNotBlank() }
        return OutdoorRoute(distance, points, steps)
    }
}
