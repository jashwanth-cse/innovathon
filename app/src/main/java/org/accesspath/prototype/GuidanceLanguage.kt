package org.accesspath.prototype

object GuidanceLanguage {
    fun objectName(name: String, language: AppLanguage): String = when (language) {
        AppLanguage.TAMIL -> mapOf("bottle" to "பாட்டில்", "chair" to "நாற்காலி", "person" to "மனிதர்", "backpack" to "பை", "cup" to "கோப்பை")[name] ?: name
        AppLanguage.HINDI -> mapOf("bottle" to "बोतल", "chair" to "कुर्सी", "person" to "व्यक्ति", "backpack" to "बैग", "cup" to "कप")[name] ?: name
        else -> name
    }
    fun cameraIssue(issue: String, language: AppLanguage): String = when (language) {
        AppLanguage.TAMIL -> when {
            "dark" in issue.lowercase() -> "காட்சி மிகவும் இருட்டாக உள்ளது. பொருட்களை நம்பகமாகக் கண்டறிய முடியவில்லை."
            "overexposed" in issue.lowercase() -> "கேமராவில் அதிக வெளிச்சம் உள்ளது. காட்சியைத் தெளிவாக அறிய முடியவில்லை."
            "moving" in issue.lowercase() -> "கேமரா வேகமாக அசைகிறது. நின்று மீண்டும் பார்க்கவும்."
            else -> "கேமரா காட்சி தெளிவாக இல்லை. நின்று மதிப்பிடவும்."
        }
        AppLanguage.HINDI -> when {
            "dark" in issue.lowercase() -> "दृश्य बहुत अँधेरा है। वस्तुओं को भरोसे से पहचान नहीं सकते।"
            "overexposed" in issue.lowercase() -> "कैमरे में बहुत तेज़ रोशनी है। दृश्य स्पष्ट नहीं है।"
            "moving" in issue.lowercase() -> "कैमरा तेज़ी से हिल रहा है। रुककर दोबारा देखें।"
            else -> "कैमरे का दृश्य साफ़ नहीं है। रुककर जाँचें।"
        }
        else -> issue
    }
    fun place(name: String, language: AppLanguage): String {
        val key = name.lowercase()
        return when (language) {
            AppLanguage.TAMIL -> when {
                "canteen" in key -> "உணவகம்"; "washroom" in key -> "கழிப்பறை"; "hostel" in key -> "விடுதி"
                "auditorium" in key -> "அரங்கம்"; "parking" in key -> "வாகன நிறுத்தம்"; "stage" in key -> "மேடை"; else -> name
            }
            AppLanguage.HINDI -> when {
                "canteen" in key -> "कैंटीन"; "washroom" in key -> "शौचालय"; "hostel" in key -> "छात्रावास"
                "auditorium" in key -> "सभागार"; "parking" in key -> "पार्किंग"; "stage" in key -> "मंच"; else -> name
            }
            else -> name
        }
    }
    fun direction(english: String, language: AppLanguage): String = when (language) {
        AppLanguage.TAMIL -> when (english) {
            "Turn left" -> "இடப்புறம் திரும்புங்கள்"
            "Turn right" -> "வலப்புறம் திரும்புங்கள்"
            "Continue straight" -> "நேராகச் செல்லுங்கள்"
            "Continue toward destination" -> "இலக்கை நோக்கித் தொடருங்கள்"
            else -> "பாதையைப் பார்த்து கவனமாகச் செல்லுங்கள்"
        }
        AppLanguage.HINDI -> when (english) {
            "Turn left" -> "बाएँ मुड़ें"
            "Turn right" -> "दाएँ मुड़ें"
            "Continue straight" -> "सीधे चलते रहें"
            "Continue toward destination" -> "गंतव्य की ओर बढ़ें"
            else -> "रुककर रास्ता जाँचें"
        }
        else -> english
    }
    fun approachingTurn(meters: Int, turn: String, language: AppLanguage): String = when (language) {
        AppLanguage.TAMIL -> "சுமார் $meters மீட்டரில் ${direction(turn, language)}."
        AppLanguage.HINDI -> "लगभग $meters मीटर बाद ${direction(turn, language)}।"
        else -> "In about $meters metres, $turn."
    }
}
