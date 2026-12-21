package org.accesspath.prototype

object LocationQuality {
    fun usable(ageMillis: Long, accuracyMeters: Float): Boolean = ageMillis in 0..15_000 && accuracyMeters in 0f..50f
    fun message(ageMillis: Long, accuracyMeters: Float): String = when {
        ageMillis < 0 || ageMillis > 15_000 -> "Location is stale. Guidance paused."
        accuracyMeters > 50f -> "Location accuracy is low. Guidance paused."
        else -> "Current GPS fix available, accuracy about ${accuracyMeters.toInt()} metres. This does not verify a safe route."
    }
}
