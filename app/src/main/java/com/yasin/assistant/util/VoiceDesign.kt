package com.yasin.assistant.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.19.4: pure helpers for ElevenLabs Voice Design and voice choice.
 * No Android classes, so the unit test runs on a computer.
 *
 * API facts (verified against ElevenLabs docs and the live API):
 *  - POST /v1/text-to-voice/design: voice_description (20-1000 chars), model_id, auto_generate_text.
 *  - POST /v1/text-to-voice: voice_name, voice_description (20-1000 chars), generated_voice_id.
 *  - GET  /v1/voices: {"voices":[{"voice_id":"...","name":"...","category":"..."}]}.
 *  - Errors arrive as {"detail":{"type","code","message","status","request_id"}} or
 *    {"detail":[{"loc","msg","type"}]}. 1.19.3 threw this away; now the real text is shown.
 */
object VoiceDesign {

    const val DESIGN_PATH = "/text-to-voice/design"
    const val CREATE_PATH = "/text-to-voice"
    const val VOICES_PATH = "/voices"
    const val DESIGN_MODEL = "eleven_multilingual_ttv_v2"
    const val MIN_DESC = 20
    const val MAX_DESC = 1000
    private const val PAD_SUFFIX = " voice for AETHER, natural and clear"

    data class VoiceInfo(val id: String, val name: String, val category: String = "")

    /** Yasin's saved ElevenLabs voices. Swati S is the first choice. */
    val PRESET_VOICES: List<VoiceInfo> = listOf(
        VoiceInfo("q4yUdydpWxqfmkQH7gK7", "Swati S", "saved"),
        VoiceInfo("FGY2WhTYpPnrIDTdsKH5", "Laura", "saved"),
        VoiceInfo("5WbDBNLwAg4h26Km0GgQ", "Arfa", "saved"),
        VoiceInfo("R2uhvdwof9yeSKHWh3sX", "Bhumi", "saved")
    )

    data class DesignPreview(val generatedVoiceId: String, val audioBase64: String)

    /** One parsed ElevenLabs error: category code, English detail, raw tag, and whether design is blocked. */
    data class ApiError(val code: String, val detail: String, val tag: String = "", val blocked: Boolean = false)

    /** Description for the design request: trimmed, 20-1000 characters (short prompts get a clear suffix). */
    fun designDescription(raw: String): String {
        val t = raw.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return ""
        val padded = if (t.length < MIN_DESC) t + PAD_SUFFIX else t
        return padded.take(MAX_DESC)
    }

    /** Description for the create request: never empty, 20-1000 characters. */
    fun createDescription(raw: String): String {
        val t = raw.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return "Voice for AETHER, natural and clear, used for daily conversation."
        val padded = if (t.length < MIN_DESC) t + PAD_SUFFIX else t
        return padded.take(MAX_DESC)
    }

    /** Body for POST /v1/text-to-voice/design. */
    fun designBody(description: String): String =
        JSONObject()
            .put("voice_description", designDescription(description))
            .put("model_id", DESIGN_MODEL)
            .put("auto_generate_text", true)
            .toString()

    /** Body for POST /v1/text-to-voice (save a preview as a real voice). */
    fun createBody(name: String, description: String, generatedVoiceId: String): String {
        val cleanName = name.trim().replace(Regex("\\s+"), " ").ifBlank { "AETHER voice" }.take(100)
        return JSONObject()
            .put("voice_name", cleanName)
            .put("voice_description", createDescription(description))
            .put("generated_voice_id", generatedVoiceId.trim())
            .toString()
    }

    /** Parse a 200 design reply. Only previews with a generated_voice_id are kept. */
    fun parsePreviews(json: String): List<DesignPreview> {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return emptyList()
        }
        val arr = root.optJSONArray("previews") ?: return emptyList()
        val out = ArrayList<DesignPreview>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("generated_voice_id").trim()
            val audio = o.optString("audio_base_64")
            if (id.isNotEmpty()) out.add(DesignPreview(id, audio))
        }
        return out
    }

    /** Parse a 200 create reply: the new voice_id, or null. */
    fun parseVoiceId(json: String): String? {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return null
        }
        return root.optString("voice_id").trim().ifBlank { null }
    }

    /** Parse GET /v1/voices: {"voices":[{"voice_id","name","category"}]}. Bad entries are skipped. */
    fun parseVoices(json: String): List<VoiceInfo> {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return emptyList()
        }
        val arr = root.optJSONArray("voices") ?: return emptyList()
        val out = ArrayList<VoiceInfo>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("voice_id").trim()
            if (id.isEmpty() || !seen.add(id)) continue
            val name = o.optString("name").trim().ifBlank { id }
            val category = o.optString("category").trim()
            out.add(VoiceInfo(id, name, category))
        }
        return out
    }

    /**
     * Parse an ElevenLabs error body into a category code and readable English detail.
     * write = true for design/create (a permission or plan error blocks Voice Design).
     */
    fun parseError(http: Int, body: String, write: Boolean = true): ApiError {
        val raw = body.trim()
        val root = try {
            if (raw.startsWith("{")) JSONObject(raw) else null
        } catch (e: Exception) {
            null
        }
        var message = ""
        var type = ""
        var codeField = ""
        var statusField = ""
        var tag = ""
        if (root != null) {
            when (val d = root.opt("detail")) {
                is JSONObject -> {
                    type = d.optString("type").trim()
                    codeField = d.optString("code").trim()
                    statusField = d.optString("status").trim()
                    message = d.optString("message").ifBlank { d.optString("msg") }.trim()
                    val param = d.optString("param").trim()
                    if (message.isBlank() && param.isNotBlank()) message = "Invalid value for $param"
                }
                is JSONArray -> {
                    val parts = ArrayList<String>()
                    for (i in 0 until d.length()) {
                        val o = d.optJSONObject(i) ?: continue
                        val loc = o.optJSONArray("loc")
                        val where = if (loc != null) {
                            val bits = ArrayList<String>()
                            for (j in 0 until loc.length()) {
                                val s = loc.optString(j, "")
                                if (s.isNotBlank() && s != "body") bits.add(s)
                            }
                            bits.joinToString(".")
                        } else ""
                        val msg = o.optString("msg").trim()
                        val t = o.optString("type").trim()
                        if (msg.isNotBlank()) parts.add(if (where.isNotBlank()) "$where: $msg" else msg)
                        if (tag.isBlank() && t.isNotBlank()) tag = t
                    }
                    message = parts.joinToString("; ")
                }
                is String -> message = d.trim()
            }
            if (message.isBlank()) {
                message = root.optString("message").trim().ifBlank { root.optString("error").trim() }
            }
            if (statusField.isNotBlank()) tag = statusField
            else if (codeField.isNotBlank() && codeField != "unauthorized" && codeField != "bad_request") tag = codeField
        }
        val low = (message + " " + type + " " + codeField + " " + statusField + " " + raw).lowercase()
        val code: String
        var blocked = false
        when {
            low.contains("missing_permissions") || low.contains("missing the permission") ||
                (low.contains("permission") && (low.contains("missing") || low.contains("not allowed") || low.contains("insufficient"))) -> {
                code = "missing_permissions"
                blocked = write
            }
            low.contains("invalid_api_key") || low.contains("invalid api key") || http == 401 -> code = "invalid_api_key"
            low.contains("quota") || low.contains("payment_required") || low.contains("insufficient credits") ||
                http == 402 || http == 429 -> code = "quota"
            low.contains("only_for_creator") || low.contains("upgrade") || low.contains("subscription") ||
                Regex("\\bplan\\b").containsMatchIn(low) || http == 403 -> {
                code = "plan"
                blocked = write
            }
            http == 400 || http == 422 || low.contains("validation") -> code = "validation"
            http == 409 || low.contains("conflict") -> code = "conflict"
            http == 404 -> code = "not_found"
            http in 500..599 -> code = "server"
            http == 0 -> code = "network"
            else -> code = if (http > 0) "http_$http" else "unknown"
        }
        val detail = message.ifBlank { raw.replace(Regex("\\s+"), " ").take(300) }.ifBlank {
            when (code) {
                "network" -> "Could not reach api.elevenlabs.io"
                "invalid_api_key" -> "Invalid API key"
                else -> "ElevenLabs answered HTTP $http"
            }
        }
        return ApiError(code, detail, tag, blocked)
    }

    /** One English line with the real HTTP status and ElevenLabs code/text, e.g. "HTTP 401 — ... [missing_permissions]". */
    fun errorLine(http: Int, e: ApiError): String {
        val head = if (http > 0) "HTTP $http" else "Network error"
        val tag = e.tag.trim()
        val suffix = if (tag.isNotBlank() && !e.detail.contains(tag, ignoreCase = true)) " [$tag]" else ""
        val d = e.detail.replace(Regex("\\s+"), " ").trim().take(300)
        return "$head — $d$suffix"
    }

    /** One short clear Bangla line that says what to do next (never just "check the key"). */
    fun actionBn(code: String): String = when (code) {
        "no_key" -> "ElevenLabs কী সেভ নেই। উপরে কী বসিয়ে Save voice চাপুন, অথবা নিচ থেকে সেভ করা গলা বাছুন।"
        "missing_permissions" -> "ElevenLabs কী-তে ভয়েস বানানোর অনুমতি নেই। ElevenLabs সাইটে কী-এর Voices/voice generation অনুমতি চালু করে নতুন কী সেভ করুন, অথবা নিচ থেকে সেভ করা গলা বাছুন।"
        "invalid_api_key" -> "ElevenLabs কী ভুল। উপরে সঠিক কী বসিয়ে Save voice চাপুন, অথবা নিচ থেকে সেভ করা গলা বাছুন।"
        "quota" -> "ElevenLabs ক্রেডিট শেষ (HTTP 402)। এটি কোড থেকে ঠিক করা যায় না; elevenlabs.io-তে Usage দেখুন, রিসেটের জন্য অপেক্ষা করুন, অথবা সেভ করা গলা বাছুন। ফোনের ইমার্জেন্সি ভয়েস চালু থাকলে সেটি ব্যবহার হবে।"
        "plan" -> "এই ElevenLabs অ্যাকাউন্ট বা প্ল্যানে Voice Design নেই। নিচ থেকে সেভ করা গলা বাছুন।"
        "validation" -> "বর্ণনাটা ২০ থেকে ১০০০ অক্ষরের মধ্যে লিখে আবার Create voice চাপুন।"
        "conflict" -> "একই ভয়েস আগেই বানানো হচ্ছে। একটু পরে আবার চেষ্টা করুন।"
        "network" -> "ইন্টারনেট নেই বা ElevenLabs-এ পৌঁছানো যায়নি। সংযোগ দেখে আবার চেষ্টা করুন।"
        "server" -> "ElevenLabs সার্ভারে এখন সমস্যা। একটু পরে আবার চেষ্টা করুন।"
        "not_found" -> "ElevenLabs-এ ভয়েসের ঠিকানা মেলেনি। আবার চেষ্টা করুন, অথবা নিচ থেকে সেভ করা গলা বাছুন।"
        else -> "ভয়েস বানানো যায়নি। আবার চেষ্টা করুন, অথবা নিচ থেকে সেভ করা গলা বাছুন।"
    }
}
