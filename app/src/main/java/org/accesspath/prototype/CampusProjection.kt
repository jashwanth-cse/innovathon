package org.accesspath.prototype

import kotlin.math.cos
import kotlin.math.sin

/** Local schematic perspective. Coordinates remain fictional venue metres. */
class CampusProjection(private val width: Double, private val height: Double, private val headingRadians: Double = 0.0) {
    data class Projected(val x: Double, val y: Double)

    fun project(point: CampusPoint, elevation: Double = 0.0): Projected {
        val dx = point.x - width / 2.0
        val dy = point.y - height / 2.0
        val east = dx * cos(headingRadians) - dy * sin(headingRadians)
        val forward = dx * sin(headingRadians) + dy * cos(headingRadians)
        val depth = 55.0 - forward * sin(Math.toRadians(55.0))
        val scale = 55.0 / depth.coerceAtLeast(12.0)
        return Projected(east * scale, (forward * cos(Math.toRadians(55.0)) - elevation) * scale)
    }
}
