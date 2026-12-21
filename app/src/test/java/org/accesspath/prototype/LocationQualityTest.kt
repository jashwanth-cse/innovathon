package org.accesspath.prototype

import org.junit.Assert.*
import org.junit.Test

class LocationQualityTest {
    @Test fun rejectsStaleFix() = assertFalse(LocationQuality.usable(16_000, 5f))
    @Test fun rejectsInaccurateFix() = assertFalse(LocationQuality.usable(2_000, 80f))
    @Test fun acceptsFreshAccurateFix() = assertTrue(LocationQuality.usable(2_000, 12f))
}
