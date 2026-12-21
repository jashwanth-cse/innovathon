package org.accesspath.prototype

/** Requires sustained darkness and a recovery period to avoid torch flicker. */
class AutoTorchController {
    private var darkFrames = 0
    private var brightFrames = 0
    private var lastChangeAt = 0L

    fun next(quality: FrameQuality, torchOn: Boolean, nowMs: Long): Boolean? {
        val dark = quality.meanLuma < 55 && quality.darkFraction > .55
        val bright = quality.meanLuma > 100 && quality.darkFraction < .25
        darkFrames = if (dark) darkFrames + 1 else 0
        brightFrames = if (bright) brightFrames + 1 else 0
        if (nowMs - lastChangeAt < 3_000) return null
        val next = when {
            !torchOn && darkFrames >= 12 -> true
            torchOn && brightFrames >= 24 -> false
            else -> return null
        }
        lastChangeAt = nowMs
        darkFrames = 0
        brightFrames = 0
        return next
    }

    fun reset() { darkFrames = 0; brightFrames = 0; lastChangeAt = 0L }
}
