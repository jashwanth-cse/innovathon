package org.accesspath.prototype

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class GuidanceHapticsTest {
    @Test fun distinctCuesHaveRequestedRhythm() {
        assertArrayEquals(longArrayOf(0, 120, 100, 120), GuidanceHaptics.pattern(GuidanceCue.LEFT))
        assertArrayEquals(longArrayOf(0, 420), GuidanceHaptics.pattern(GuidanceCue.RIGHT))
        assertArrayEquals(longArrayOf(0, 100, 70, 100, 70, 100), GuidanceHaptics.pattern(GuidanceCue.STOP))
        assertArrayEquals(longArrayOf(0, 360, 150, 360), GuidanceHaptics.pattern(GuidanceCue.ARRIVAL))
    }
}
