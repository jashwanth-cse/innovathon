package org.accesspath.prototype

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Saved device credentials take precedence over optional debug-build demo credentials. */
class DeviceApi(private val context: Context) {
    private val preferences = context.getSharedPreferences("accesspath_api_credentials", Context.MODE_PRIVATE)
    private val alias = "accesspath_api_key_v1"

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generator.generateKey()
    }

    fun saveKey(name: String, value: String) {
        require(name == "gemini" || name == "ors")
        val trimmed = value.trim()
        if (trimmed.isEmpty()) { preferences.edit().remove(name).apply(); return }
        require(trimmed.length in 16..256 && trimmed.all { it.code in 33..126 })
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val payload = cipher.iv + cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        preferences.edit().putString(name, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    fun hasKey(name: String) = key(name) != null

    private fun key(name: String): String? {
        val saved = try {
            val stored = preferences.getString(name, null)
            if (stored != null) {
                val payload = Base64.decode(stored, Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, payload.copyOfRange(0, 12)))
                }
                String(cipher.doFinal(payload.copyOfRange(12, payload.size)), Charsets.UTF_8)
            } else null
        } catch (_: Exception) { null }
        if (saved != null) return saved
        return when (name) {
            "gemini" -> BuildConfig.DEMO_GEMINI_API_KEY.takeIf { it.isNotBlank() }
            "ors" -> BuildConfig.DEMO_ORS_API_KEY.takeIf { it.isNotBlank() }
            else -> null
        }
    }

    private fun post(url: String, apiKey: String, body: JSONObject, header: String, timeoutMs: Int = 22_000): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 5_000; readTimeout = timeoutMs
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty(header, apiKey)
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) throw ApiHttpException(code)
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    private fun gemini(parts: JSONArray, vision: Boolean): String {
        val apiKey = key("gemini") ?: error("Gemini key missing")
        val language = AppLanguage.selected(context).promptName
        val instruction = if (vision) "Describe only the supplied camera frame. Give one concise visible observation. Do not infer a clear path, distance, or safety. If unclear, say view unclear. No general advice."
            else "Answer concisely. Do not claim a path is clear or safe."
        val localizedInstruction = "$instruction Respond entirely in natural $language. Do not mix languages or include English translations unless the user explicitly asks."
        val request = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", localizedInstruction))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("maxOutputTokens", if (vision) 100 else 180).put("temperature", .2))
        val response = post("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent", apiKey, request, "x-goog-api-key")
        val returned = response.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        return (0 until returned.length()).joinToString(" ") { returned.getJSONObject(it).optString("text") }.trim().take(500)
    }

    fun ask(question: String): String = gemini(JSONArray().put(JSONObject().put("text", question.take(500))), false)

    fun describe(jpeg: ByteArray, target: String, question: String? = null): String {
        require(jpeg.size in 2..900_000 && jpeg[0] == 0xff.toByte() && jpeg[1] == 0xd8.toByte())
        val prompt = if (!question.isNullOrBlank()) "Answer this user's spoken question about the supplied camera frame in one concise sentence: ${question.take(180)}. If the answer is not visible, say so. Do not invent a location or safe path."
            else if (target == "All") "Describe one important visible object or potential obstacle in this frame in one short sentence. If uncertain, say so."
            else "Is a $target visible in this frame? Answer in one short sentence with left, centre, or right if visible. Do not describe other objects."
        val parts = JSONArray().put(JSONObject().put("text", prompt)).put(JSONObject().put("inline_data",
            JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))))
        return gemini(parts, true).take(140)
    }

    fun discover(origin: JSONArray): String {
        val apiKey = key("ors") ?: error("ORS key missing")
        val body = JSONObject().put("request", "pois").put("geometry", JSONObject().put("geojson",
            JSONObject().put("type", "Point").put("coordinates", origin)).put("buffer", 500))
            .put("limit", 10).put("sortby", "distance").put("filters", JSONObject().put("category_group_ids", JSONArray().put(160)))
        val raw = post("https://api.heigit.org/openpoiservice/v0/pois", apiKey, body, "Authorization")
        val places = JSONArray()
        val features = raw.optJSONArray("features") ?: JSONArray()
        for (i in 0 until minOf(features.length(), 10)) {
            val feature = features.getJSONObject(i)
            val point = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            if (point.length() < 2) continue
            val properties = feature.optJSONObject("properties") ?: JSONObject()
            val tags = properties.optJSONObject("osm_tags") ?: JSONObject()
            places.put(JSONObject().put("name", tags.optString("name", properties.optString("name", "Mapped facility")))
                .put("coordinate", JSONArray().put(point.getDouble(0)).put(point.getDouble(1)))
                .put("category", properties.optString("category_ids", "facility")))
        }
        return JSONObject().put("places", places).toString()
    }

    fun route(origin: JSONArray, destination: JSONArray): String {
        val apiKey = key("ors") ?: error("ORS key missing")
        val body = JSONObject().put("coordinates", JSONArray().put(origin).put(destination)).put("instructions", true).put("preference", "recommended")
        val raw = post("https://api.heigit.org/openrouteservice/v2/directions/foot-walking/geojson", apiKey, body, "Authorization")
        val feature = raw.getJSONArray("features").getJSONObject(0)
        val properties = feature.getJSONObject("properties")
        val steps = JSONArray()
        val segments = properties.optJSONArray("segments") ?: JSONArray()
        for (i in 0 until segments.length()) {
            val items = segments.getJSONObject(i).optJSONArray("steps") ?: continue
            for (j in 0 until items.length()) steps.put(items.getJSONObject(j).optString("instruction"))
        }
        return JSONObject().put("distanceMeters", properties.getJSONObject("summary").getDouble("distance"))
            .put("points", feature.getJSONObject("geometry").getJSONArray("coordinates")).put("steps", steps).toString()
    }
}

class ApiHttpException(val statusCode: Int) : Exception("API HTTP $statusCode")
