package org.accesspath.prototype

object OutdoorFixFilter {
    fun accept(ageMs: Long, accuracyMeters: Float, movementMeters: Float?): Boolean {
        if (!LocationQuality.usable(ageMs, accuracyMeters)) return false
        return movementMeters == null || movementMeters >= maxOf(3f, accuracyMeters * .5f)
    }
}
