package org.accesspath.prototype

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OutdoorFixFilterTest {
    @Test fun acceptsFreshAccurateFirstFix() { assertTrue(OutdoorFixFilter.accept(1000, 5f, null)) }
    @Test fun rejectsSmallJitter() { assertFalse(OutdoorFixFilter.accept(1000, 8f, 2f)) }
    @Test fun rejectsStaleOrPoorFix() {
        assertFalse(OutdoorFixFilter.accept(120_000, 5f, null))
        assertFalse(OutdoorFixFilter.accept(1000, 90f, null))
    }
}
