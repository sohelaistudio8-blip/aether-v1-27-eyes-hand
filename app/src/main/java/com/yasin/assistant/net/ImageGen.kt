package com.yasin.assistant.net

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.yasin.assistant.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Image generation without any extra account: Pollinations (free, keyless) first, then Gemini
 * image generation with the saved Gemini key as fallback. Returns null when both fail.
 */
object ImageGen {

    fun generate(prefs: Prefs, prompt: String, w: Int, h: Int): Bitmap? {
        pollinations(prompt, w, h)?.let { return it }
        val geminiKey = prefs.keyFor("gemini")
        if (geminiKey.isNotBlank()) {
            geminiImage(geminiKey, prompt)?.let { return it }
        }
        return null
    }

    private fun pollinations(prompt: String, w: Int, h: Int): Bitmap? {
        return try {
            val seed = (System.currentTimeMillis() % 1000000).toInt()
            val enc = URLEncoder.encode(prompt.take(700), "UTF-8").replace("+", "%20")
            val url = URL("https://image.pollinations.ai/prompt/$enc?width=$w&height=$h&seed=$seed&nologo=true&model=flux")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 15000
            conn.readTimeout = 90000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14) AETHER")
            conn.setRequestProperty("Accept", "image/*")
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.errorStream?.close()
                conn.disconnect()
                return null
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            conn.disconnect()
            if (bytes.size < 2000) return null
            val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (e: Exception) {
            null
        }
    }

    private fun geminiImage(key: String, prompt: String): Bitmap? {
        return try {
            val url = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-image:generateContent?key=" +
                    URLEncoder.encode(key.trim(), "UTF-8")
            )
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 90000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt.take(900))))))
                .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.errorStream?.close()
                conn.disconnect()
                return null
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()
            val parts = JSONObject(text).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts") ?: return null
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                val data = inline.optString("data")
                if (data.isEmpty()) continue
                val bytes = Base64.decode(data, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
                return bmp
            }
            null
        } catch (e: Exception) {
            null
        }
    }
}
