package org.accesspath.prototype

import org.junit.Assert.assertEquals
import org.junit.Test

class CurrencySpeechTest {
    @Test fun twoHundredRupeeNotesAreNotSpokenAsTwoThousand() {
        val result = CurrencyResult("INR", listOf(CurrencyNote(100, 2, 200)), 2, 200)
        assertEquals("I detected two notes of 100 rupees each. The estimated total is 200 rupees.", result.spoken())
    }
}
