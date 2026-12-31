package com.yasin.assistant.voice

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64

/**
 * 1.26.0: Gemini Live API WebSocket protocol (BidiGenerateContent, v1beta).
 * Docs checked 2026-12-29 on ai.google.dev:
 * - Endpoint: wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=...
 * - Audio in:  raw PCM16 little-endian, 16 kHz mono -> realtimeInput.audio {data, mimeType:"audio/pcm;rate=16000"}
 * - Audio out: raw PCM16 little-endian, 24 kHz mono -> serverContent.modelTurn.parts[].inlineData
 * - Barge-in:  serverContent.interrupted=true -> discard buffered audio at once
 * - Turn end:  serverContent.turnComplete=true
 * - Models:    gemini-live-1 (GA 2026-12-16, docs "recommended"), gemini-3.8-live, and the 2.5
 *              native-audio preview id. No unverified id is placed here.
 */
object GeminiLiveProtocol {
    const val HOST = "generativelanguage.googleapis.com"
    const val WS_PATH = "/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    const val WS_ORIGIN = "https://$HOST"
    const val AUDIO_IN_MIME = "audio/pcm;rate=16000"
    const val AUDIO_IN_RATE = 16000
    const val AUDIO_OUT_RATE = 24000

    /** 1.28.0: verified Live model ids, best first. gemini-3.8-live passed a real connection test. */
    val MODELS = listOf(
        "gemini-3.8-live",
        "gemini-live-1",
        "gemini-2.5-flash-native-audio-preview-12-2025"
    )

    /** 1.28.0: optional Worker relay WebSocket path used when the AETHER backend URL is saved. */
    const val RELAY_PATH = "/v1/live/ws"

    fun wsUrl(key: String): String =
        "wss://$HOST$WS_PATH?key=" + URLEncoder.encode(key.trim(), "UTF-8")

    /**
     * 1.27.0: ephemeral token connect URL. Official docs (2026-12-30): ephemeral tokens must be
     * passed as the `access_token` query parameter and only work on v1beta BidiGenerateContent.
     */
    fun wsUrlForToken(token: String): String =
        "wss://$HOST$WS_PATH?$EPHEMERAL_PARAM=" + URLEncoder.encode(token.trim(), "UTF-8")

    const val EPHEMERAL_PARAM = "access_token"

    fun setupMessage(
        model: String,
        systemInstruction: String,
        voiceName: String = "Kore",
        toolDeclarations: JSONArray? = null,
        inputTranscription: Boolean = true,
        outputTranscription: Boolean = true
    ): String {
        val gen = JSONObject()
            .put("responseModalities", JSONArray().put("AUDIO"))
            .put(
                "speechConfig",
                JSONObject().put(
                    "voiceConfig",
                    JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voiceName))
                )
            )
        val setup = JSONObject()
            .put("model", if (model.startsWith("models/")) model else "models/$model")
            .put("generationConfig", gen)
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemInstruction))))
        if (toolDeclarations != null && toolDeclarations.length() > 0) {
            setup.put("tools", JSONArray().put(JSONObject().put("functionDeclarations", toolDeclarations)))
        }
        if (inputTranscription) setup.put("inputAudioTranscription", JSONObject())
        if (outputTranscription) setup.put("outputAudioTranscription", JSONObject())
        return JSONObject().put("setup", setup).toString()
    }

    /** One microphone chunk (PCM16 16 kHz mono) as a realtimeInput message. */
    fun audioMessage(pcm: ByteArray): String = JSONObject().put(
        "realtimeInput",
        JSONObject().put(
            "audio",
            JSONObject()
                .put("mimeType", AUDIO_IN_MIME)
                .put("data", Base64.getEncoder().encodeToString(pcm))
        )
    ).toString()

    fun base64Audio(pcm: ByteArray): String = Base64.getEncoder().encodeToString(pcm)

    fun audioStreamEndMessage(): String =
        JSONObject().put("realtimeInput", JSONObject().put("audioStreamEnd", true)).toString()

    /** Send plain text as a user turn and let the model answer in its native voice. */
    fun clientTextMessage(text: String): String = JSONObject().put(
        "clientContent",
        JSONObject()
            .put(
                "turns",
                JSONArray().put(
                    JSONObject().put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            )
            .put("turnComplete", true)
    ).toString()

    /** Reply to one function call from the server so the model can continue its turn. */
    fun toolResponseMessage(calls: List<Triple<String, String, String>>): String {
        val arr = JSONArray()
        for ((id, name, result) in calls) {
            arr.put(
                JSONObject()
                    .put("id", id)
                    .put("name", name)
                    .put("response", JSONObject().put("result", result))
            )
        }
        return JSONObject().put("toolResponse", JSONObject().put("functionResponses", arr)).toString()
    }

    enum class Kind {
        SETUP_COMPLETE, AUDIO, INTERRUPTED, TURN_COMPLETE, INPUT_TEXT, OUTPUT_TEXT,
        TOOL_CALL, GO_AWAY, ERROR, UNKNOWN
    }

    data class ServerEvent(
        val kind: Kind,
        val audio: ByteArray? = null,
        val sampleRate: Int = AUDIO_OUT_RATE,
        val text: String = "",
        val callId: String = "",
        val callName: String = "",
        val callArgs: String = "",
        val code: Int = 0,
        val message: String = "",
        val status: String = ""
    )

    /** Parse one server JSON message into zero or more events (audio may have several parts). */
    fun parseServer(json: String): List<ServerEvent> {
        val o = try { JSONObject(json) } catch (e: Exception) { return listOf(ServerEvent(Kind.UNKNOWN)) }
        val out = ArrayList<ServerEvent>()
        if (o.has("setupComplete")) out.add(ServerEvent(Kind.SETUP_COMPLETE))
        o.optJSONObject("error")?.let { e ->
            out.add(
                ServerEvent(
                    Kind.ERROR,
                    code = e.optInt("code", 0),
                    message = e.optString("message", ""),
                    status = e.optString("status", "")
                )
            )
            return out
        }
        if (o.has("goAway")) out.add(ServerEvent(Kind.GO_AWAY, text = o.optJSONObject("goAway")?.toString().orEmpty()))
        o.optJSONObject("toolCall")?.let { tc ->
            val calls = tc.optJSONArray("functionCalls") ?: JSONArray()
            for (i in 0 until calls.length()) {
                val c = calls.optJSONObject(i) ?: continue
                out.add(
                    ServerEvent(
                        Kind.TOOL_CALL,
                        callId = c.optString("id", ""),
                        callName = c.optString("name", ""),
                        callArgs = (c.optJSONObject("args") ?: JSONObject()).toString()
                    )
                )
            }
        }
        o.optJSONObject("serverContent")?.let { sc ->
            if (sc.optBoolean("interrupted", false)) out.add(ServerEvent(Kind.INTERRUPTED))
            sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let {
                out.add(ServerEvent(Kind.INPUT_TEXT, text = it))
            }
            sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotBlank() }?.let {
                out.add(ServerEvent(Kind.OUTPUT_TEXT, text = it))
            }
            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    val inline = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                    val data = inline.optString("data", "")
                    if (data.isBlank()) continue
                    val mime = inline.optString("mimeType", inline.optString("mime_type", ""))
                    val bytes = try { Base64.getDecoder().decode(data) } catch (e: Exception) { null } ?: continue
                    if (bytes.isEmpty()) continue
                    val rate = Regex("rate=(\\d+)").find(mime)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: AUDIO_OUT_RATE
                    out.add(ServerEvent(Kind.AUDIO, audio = bytes, sampleRate = rate))
                }
            }
            if (sc.optBoolean("turnComplete", false)) out.add(ServerEvent(Kind.TURN_COMPLETE))
        }
        if (out.isEmpty()) out.add(ServerEvent(Kind.UNKNOWN))
        return out
    }

    /** Classify a handshake / server error reply into a voice error code. */
    fun classifyError(httpStatus: Int, body: String, retryAfterSec: Int = 0): VoiceErrors.Classified =
        VoiceErrors.classifyHttp("gemini_live", httpStatus, body, retryAfterSec)

    /**
     * Convert the app's own tool definitions (OpenAI style: {"type":"function","function":{...}})
     * into Gemini Live functionDeclarations. Unknown shapes are skipped, never guessed.
     */
    fun functionDeclarations(tools: JSONArray?): JSONArray {
        val out = JSONArray()
        if (tools == null) return out
        for (i in 0 until tools.length()) {
            val t = tools.optJSONObject(i) ?: continue
            val f = t.optJSONObject("function") ?: t
            val name = f.optString("name", "")
            if (name.isBlank()) continue
            val decl = JSONObject().put("name", name)
            val desc = f.optString("description", "")
            if (desc.isNotBlank()) decl.put("description", desc)
            f.optJSONObject("parameters")?.let { decl.put("parameters", it) }
            out.put(decl)
        }
        return out
    }
}
