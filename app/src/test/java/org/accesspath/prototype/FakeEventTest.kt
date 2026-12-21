package org.accesspath.prototype

import org.junit.Assert.assertTrue
import org.junit.Test

class FakeEventTest {
    @Test fun sampleIsClearlySimulated() {
        assertTrue(FakeEvent.sample.contains("Simulated event"))
        assertTrue(FakeEvent.sample.contains("No route or distance information"))
    }
}
