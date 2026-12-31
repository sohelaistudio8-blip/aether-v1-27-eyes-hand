package com.yasin.assistant.net

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Sends a text message to Yasin's own Telegram chat. Returns true when Telegram accepted it. */
object TelegramClient {
    fun send(token: String, chatId: String, text: String): Boolean {
        return try {
            if (token.isBlank() || chatId.isBlank()) return false
            val conn = URL("https://api.telegram.org/bot${token.trim()}/sendMessage").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("chat_id", chatId.trim()).put("text", text.take(3800))
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            false
        }
    }
}
