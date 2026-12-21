package org.accesspath.prototype

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class AdaptiveVisionEngineTest {
    @Test fun respectsRowAndPixelStride() {
        val bytes = byteArrayOf(10, 99, 20, 99, 0, 0, 30, 99, 40, 99, 0, 0)
        val quality = AdaptiveVisionEngine.analyze(ByteBuffer.wrap(bytes), 2, 2, 6, 2, 0.0)
        assertEquals(25.0, quality.meanLuma, 0.001)
        assertEquals(0.75, quality.darkFraction, 0.001)
    }

    @Test fun whiteAndDarkFramesAreUncertain() {
        val white = AdaptiveVisionEngine.analyze(ByteBuffer.wrap(ByteArray(64) { 255.toByte() }), 8, 8, 8, 1, 0.0)
        val dark = AdaptiveVisionEngine.analyze(ByteBuffer.wrap(ByteArray(64)), 8, 8, 8, 1, 0.0)
        assertEquals(1.0, white.clippedFraction, 0.001)
        assertTrue(white.issue!!.contains("overexposed"))
        assertEquals(1.0, dark.darkFraction, 0.001)
        assertTrue(dark.issue!!.contains("dark"))
    }

    @Test fun exposureNeedsRepeatedEvidenceAndObeysRange() {
        val white = AdaptiveVisionEngine.analyze(ByteBuffer.wrap(ByteArray(64) { 255.toByte() }), 8, 8, 8, 1, 0.0)
        val controller = AdaptiveExposureController()
        assertNull(controller.nextIndex(white, 0, -20, 20, 0.1, 2000))
        assertNull(controller.nextIndex(white, 0, -20, 20, 0.1, 2100))
        assertNull(controller.nextIndex(white, 0, -20, 20, 0.1, 2200))
        assertEquals(-1, controller.nextIndex(white, 0, -20, 20, 0.1, 2300))
        assertNull(controller.nextIndex(white, -1, -20, 20, 0.1, 2400))
    }
}
