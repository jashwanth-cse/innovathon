package org.accesspath.prototype

import org.junit.Assert.assertEquals
import org.junit.Test

class VisionLogicTest {
    private val box = VisionBox(0.2f, 0.2f, 0.4f, 0.4f)
    @Test fun filtersByTargetConfidenceAndAge() {
        val values = listOf(
            VisionDetection("chair", 0.8f, box, 900),
            VisionDetection("bottle", 0.9f, box, 900),
            VisionDetection("dog", 0.9f, box, 900),
            VisionDetection("chair", 0.3f, box, 900),
            VisionDetection("chair", 0.9f, box, -10)
        )
        assertEquals(1, VisionLogic.visible(values, "chair", 1000).size)
        assertEquals(2, VisionLogic.visible(values, "All", 1000).size)
    }
    @Test fun reportsCameraRelativePosition() {
        assertEquals("left", VisionLogic.horizontalPosition(box))
    }
    @Test fun mapsBoxThroughCenterCrop() {
        val mapped = VisionLogic.previewBox(VisionBox(0f, 0f, 1f, 1f), 200, 100, 100f, 100f)
        assertEquals(-50f, mapped.left)
        assertEquals(0f, mapped.top)
        assertEquals(200f, mapped.width)
        assertEquals(100f, mapped.height)
    }
    @Test fun manualTrialTallyCountsDistinctOutcomes() {
        val tally = TrialTally().hit("chair").miss("chair").negativeFalse().negativeCorrect()
        assertEquals(1, tally.correct["chair"])
        assertEquals(1, tally.missed["chair"])
        assertEquals(1, tally.falsePositives)
        assertEquals(1, tally.correctNegatives)
        assertEquals(true, tally.summary().contains("chair 1/2"))
    }
}
