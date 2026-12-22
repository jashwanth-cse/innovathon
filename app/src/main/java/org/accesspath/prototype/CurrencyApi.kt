package org.accesspath.prototype

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class CurrencyNote(val denomination: Long, val count: Int, val subtotal: Long)
data class CurrencyResult(val currency: String, val notes: List<CurrencyNote>, val totalNotes: Int, val totalAmount: Long) {
    fun spoken(language: AppLanguage = AppLanguage.ENGLISH): String {
        if (language == AppLanguage.TAMIL) {
            if (totalNotes == 0) return "பண நோட்டுகள் எதுவும் அடையாளம் காணப்படவில்லை. மீண்டும் முயற்சிக்கவும்."
            val parts = notes.joinToString(" மற்றும் ") { "${it.denomination} ரூபாய் மதிப்புள்ள ${it.count} நோட்டுகள்" }
            return "$parts கண்டறியப்பட்டன. மதிப்பிடப்பட்ட மொத்தம் $totalAmount ரூபாய்."
        }
        if (language == AppLanguage.HINDI) {
            if (totalNotes == 0) return "कोई नोट पहचाना नहीं गया। कृपया फिर कोशिश करें।"
            val parts = notes.joinToString(" और ") { "${it.denomination} रुपये के ${it.count} नोट" }
            return "$parts मिले। अनुमानित कुल राशि $totalAmount रुपये है।"
        }
        if (totalNotes == 0) return "I could not identify any currency notes. Please reposition them and rescan."
        val label = if (currency.equals("INR", true) || currency == "₹") "rupees" else currency
        val parts = notes.joinToString(" and ") { "${countWords(it.count)} ${if (it.count == 1) "note" else "notes"} of ${it.denomination} $label each" }
        return "I detected $parts. The estimated total is $totalAmount $label."
    }
    private fun countWords(count: Int): String = when (count) {
        1 -> "one"
        2 -> "two"
        3 -> "three"
        4 -> "four"
        5 -> "five"
        else -> count.toString()
    }
}

class CurrencyApi(private val baseUrl: String) {
    companion object {
        const val DEFAULT_BASE_URL = "https://delana-subopposite-angelina.ngrok-free.dev"
        fun validBaseUrl(raw: String): String {
            val url = URL(raw.trim().trimEnd('/'))
            require(url.protocol == "https" && url.host.isNotBlank() && url.userInfo == null && url.query == null && url.ref == null && (url.path.isEmpty() || url.path == "/"))
            return url.toExternalForm().trimEnd('/')
        }
        fun parse(raw: String): CurrencyResult {
            val root = JSONObject(raw)
            if (!root.optBoolean("success", false)) {
                val error = root.optJSONObject("error")
                val code = error?.optString("code").orEmpty()
                throw CurrencyServiceException(error?.optString("message")?.takeIf { it.isNotBlank() } ?: root.optString("message").takeIf { it.isNotBlank() } ?: "Currency recognition is unavailable.",
                    retryable = code in setOf("UNCLEAR_IMAGE", "NO_CURRENCY", "NO_CURRENCY_DETECTED", "NO_NOTES_DETECTED"))
            }
            val currency = root.optString("currency").takeIf { it.matches(Regex("[A-Za-z]{3}|₹")) } ?: throw CurrencyServiceException("Currency response is incomplete. Please rescan.")
            val array = root.optJSONArray("notes") ?: throw CurrencyServiceException("Currency response is incomplete. Please rescan.")
            require(array.length() <= 100) { "Currency response is invalid." }
            val notes = (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                val denomination = exactLong(item, "denomination")
                val count = exactLong(item, "count")
                val subtotal = exactLong(item, "subtotal")
                require(denomination > 0 && count in 1..100 && subtotal == denomination * count) { "Currency breakdown is inconsistent." }
                CurrencyNote(denomination, count.toInt(), subtotal)
            }
            val totalNotes = exactLong(root, "total_notes")
            val totalAmount = exactLong(root, "total_amount")
            require(totalNotes >= 0 && totalAmount >= 0 && totalNotes == notes.sumOf { it.count.toLong() } && totalAmount == notes.sumOf { it.subtotal }) { "Currency total is inconsistent. Please rescan." }
            return CurrencyResult(currency, notes, totalNotes.toInt(), totalAmount)
        }
        private fun exactLong(json: JSONObject, key: String): Long {
            val value = json.opt(key) ?: throw CurrencyServiceException("Currency response is incomplete. Please rescan.")
            return try { value.toString().toBigDecimal().longValueExact() }
            catch (_: Exception) { throw CurrencyServiceException("Currency response is invalid. Please rescan.") }
        }
    }

    init { validBaseUrl(baseUrl) }

    fun health(): Boolean {
        val connection = open("/api/health")
        return try { connection.responseCode == 200 && JSONObject(connection.inputStream.bufferedReader().use { it.readText().take(16_384) }).optBoolean("success", true) }
        finally { connection.disconnect() }
    }

    fun recognize(jpeg: ByteArray): CurrencyResult {
        require(jpeg.size in 4..8_000_000 && jpeg[0] == 0xff.toByte() && jpeg[1] == 0xd8.toByte())
        val boundary = "AccessPath-${UUID.randomUUID()}"
        val connection = open("/api/recognize-currency")
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        return try {
            connection.outputStream.use { out ->
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"image\"; filename=\"scan.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
                out.write(jpeg)
                out.write("\r\n--$boundary--\r\n".toByteArray())
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText().take(65_536) } ?: ""
            if (body.isBlank()) throw CurrencyServiceException("Currency service did not respond. Please try again.")
            parse(body)
        } finally { connection.disconnect() }
    }

    private fun open(path: String): HttpURLConnection = (URL(validBaseUrl(baseUrl) + path).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8_000
        readTimeout = 30_000
        setRequestProperty("ngrok-skip-browser-warning", "1")
        setRequestProperty("Accept", "application/json")
        instanceFollowRedirects = false
    }
}

class CurrencyServiceException(message: String, val retryable: Boolean = false) : Exception(message)
