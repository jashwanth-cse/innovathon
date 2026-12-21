package org.accesspath.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoTorchControllerTest {
    private val dark = FrameQuality(35.0, .8, 0.0, 30, 20.0, 0.0)
    private val bright = FrameQuality(130.0, .1, 0.0, 60, 30.0, 0.0)

    @Test fun sustainedDarknessTurnsTorchOnAndRecoveryTurnsItOff() {
        val controller = AutoTorchController()
        repeat(11) { assertNull(controller.next(dark, false, 4_000L + it)) }
        assertEquals(true, controller.next(dark, false, 4_012L))
        repeat(23) { assertNull(controller.next(bright, true, 8_000L + it)) }
        assertEquals(false, controller.next(bright, true, 8_024L))
    }

    @Test fun briefLightingChangesDoNotToggleTorch() {
        val controller = AutoTorchController()
        repeat(6) { assertNull(controller.next(dark, false, 4_000L + it)) }
        assertNull(controller.next(bright, false, 4_010L))
        repeat(6) { assertNull(controller.next(dark, false, 4_020L + it)) }
    }
}
