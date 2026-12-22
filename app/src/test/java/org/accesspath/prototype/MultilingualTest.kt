package org.accesspath.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultilingualTest {
    @Test fun languageTags() {
        assertEquals("en-IN", AppLanguage.ENGLISH.speechTag)
        assertEquals("ta-IN", AppLanguage.TAMIL.speechTag)
        assertEquals("hi-IN", AppLanguage.HINDI.speechTag)
    }
    @Test fun languageCommands() {
        assertEquals(VoiceCommand.Tamil, VoiceCommandRouter.parse("தமிழ்"))
        assertEquals(VoiceCommand.Hindi, VoiceCommandRouter.parse("हिंदी भाषा"))
        assertEquals(VoiceCommand.English, VoiceCommandRouter.parse("language English"))
        assertEquals(VoiceCommand.Find("bottle"), VoiceCommandRouter.parse("मेरी बोतल ढूँढो"))
        assertEquals(VoiceCommand.CountCurrency, VoiceCommandRouter.parse("பணத்தை எண்ணு"))
    }
    @Test fun currencySpeechKeepsQuantityAndDenominationDistinct() {
        val result = CurrencyResult("INR", listOf(CurrencyNote(100, 2, 200)), 2, 200)
        assertTrue(result.spoken(AppLanguage.TAMIL).contains("100 ரூபாய் மதிப்புள்ள 2 நோட்டுகள்"))
        assertTrue(result.spoken(AppLanguage.HINDI).contains("100 रुपये के 2 नोट"))
    }
    @Test fun turnsAndCameraWarningsUseSelectedLanguage() {
        assertEquals("बाएँ मुड़ें", GuidanceLanguage.direction("Turn left", AppLanguage.HINDI))
        assertEquals("வலப்புறம் திரும்புங்கள்", GuidanceLanguage.direction("Turn right", AppLanguage.TAMIL))
        assertTrue(GuidanceLanguage.cameraIssue("Too dark to identify objects reliably.", AppLanguage.TAMIL).contains("இருட்டாக"))
    }
}
