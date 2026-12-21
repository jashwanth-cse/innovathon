package org.accesspath.prototype

import java.nio.ByteBuffer
import kotlin.math.abs

data class FrameQuality(
    val meanLuma: Double,
    val darkFraction: Double,
    val clippedFraction: Double,
    val contrast: Int,
    val laplacianVariance: Double,
    val angularSpeedDegreesPerSecond: Double
) {
    val issue: String? get() = when {
        angularSpeedDegreesPerSecond > 25.0 -> "Camera moving too quickly to identify objects reliably."
        darkFraction > 0.72 && meanLuma < 55 -> "Too dark to identify objects reliably."
        clippedFraction > 0.72 && meanLuma > 205 -> "Camera view is overexposed."
        else -> null
    }
}

/** Reads the Y plane with its actual row and pixel strides; never retains a frame. */
object AdaptiveVisionEngine {
    fun analyze(yPlane: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int, angularSpeed: Double): FrameQuality {
        require(width > 0 && height > 0 && rowStride > 0 && pixelStride > 0)
        val sampleWidth = minOf(64, width)
        val sampleHeight = minOf(48, height)
        val sample = IntArray(sampleWidth * sampleHeight)
        val histogram = IntArray(256)
        var sum = 0L
        for (y in 0 until sampleHeight) {
            val sourceY = y * height / sampleHeight
            for (x in 0 until sampleWidth) {
                val sourceX = x * width / sampleWidth
                val offset = sourceY * rowStride + sourceX * pixelStride
                val luma = yPlane.get(offset).toInt() and 0xff
                sample[y * sampleWidth + x] = luma
                histogram[luma]++
                sum += luma
            }
        }
        val count = sample.size
        fun percentile(fraction: Double): Int {
            val target = (count * fraction).toInt()
            var seen = 0
            for (value in 0..255) {
                seen += histogram[value]
                if (seen > target) return value
            }
            return 255
        }
        var lapSum = 0.0
        var lapSumSquares = 0.0
        var lapCount = 0
        for (y in 1 until sampleHeight - 1) for (x in 1 until sampleWidth - 1) {
            val i = y * sampleWidth + x
            val lap = 4 * sample[i] - sample[i - 1] - sample[i + 1] - sample[i - sampleWidth] - sample[i + sampleWidth]
            lapSum += lap
            lapSumSquares += lap.toDouble() * lap
            lapCount++
        }
        val variance = if (lapCount > 0) lapSumSquares / lapCount - (lapSum / lapCount) * (lapSum / lapCount) else 0.0
        return FrameQuality(
            meanLuma = sum.toDouble() / count,
            darkFraction = histogram.take(32).sum().toDouble() / count,
            clippedFraction = histogram.drop(245).sum().toDouble() / count,
            contrast = percentile(0.9) - percentile(0.1),
            laplacianVariance = variance.coerceAtLeast(0.0),
            angularSpeedDegreesPerSecond = abs(angularSpeed)
        )
    }
}

/** Hysteretic, bounded AE compensation. CameraX applies each requested step asynchronously. */
class AdaptiveExposureController {
    private var lastDirection = 0
    private var stableFrames = 0
    private var lastChangeAt = 0L

    fun nextIndex(quality: FrameQuality, current: Int, minimum: Int, maximum: Int, stepEv: Double, nowMs: Long): Int? {
        if (stepEv <= 0.0 || minimum >= maximum || nowMs - lastChangeAt < 1_500) return null
        val direction = when {
            quality.clippedFraction > 0.20 && quality.meanLuma > 150 -> -1
            quality.darkFraction > 0.42 && quality.meanLuma < 95 -> 1
            quality.darkFraction < 0.10 && quality.clippedFraction < 0.05 -> if (current > 0) -1 else if (current < 0) 1 else 0
            else -> 0
        }
        stableFrames = if (direction != 0 && direction == lastDirection) stableFrames + 1 else 1
        lastDirection = direction
        if (direction == 0 || stableFrames < 4) return null
        val oneEv = (1.0 / stepEv).toInt().coerceAtLeast(1)
        val candidate = (current + direction).coerceIn(maxOf(minimum, -oneEv), minOf(maximum, oneEv))
        if (candidate == current) return null
        lastChangeAt = nowMs
        stableFrames = 0
        return candidate
    }
}
