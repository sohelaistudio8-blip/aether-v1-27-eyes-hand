package com.yasin.assistant

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yasin.assistant.data.Agent
import com.yasin.assistant.data.AgentStore
import com.yasin.assistant.data.AgentSuggestion
import com.yasin.assistant.data.Backup
import com.yasin.assistant.data.Client
import com.yasin.assistant.data.ClientStore
import com.yasin.assistant.data.DailyEntry
import com.yasin.assistant.data.DailyLog
import com.yasin.assistant.data.DailyReport
import com.yasin.assistant.data.DeviceProfile
import com.yasin.assistant.data.DeviceScanner
import com.yasin.assistant.data.Prefs
import com.yasin.assistant.data.Providers
import com.yasin.assistant.net.AiRouter
import com.yasin.assistant.net.AiUnavailableException
import com.yasin.assistant.net.ImageGen
import com.yasin.assistant.net.LlmClient
import com.yasin.assistant.net.TelegramClient
import com.yasin.assistant.net.TtsCodec
import com.yasin.assistant.net.VoiceEngine
import com.yasin.assistant.net.VoicePlayer
import com.yasin.assistant.service.AgentAlarmReceiver
import com.yasin.assistant.service.ClientFollowupReceiver
import com.yasin.assistant.service.ConfirmBubble
import com.yasin.assistant.service.EdgeGlowService
import com.yasin.assistant.service.LiveCallService
import com.yasin.assistant.service.ProactiveReceiver
import com.yasin.assistant.tools.ToolExecutor
import com.yasin.assistant.tools.Tools
import com.yasin.assistant.ui.Languages
import com.yasin.assistant.ui.Texts
import com.yasin.assistant.util.IntentRouter
import com.yasin.assistant.util.VideoAnalyzer
import com.yasin.assistant.util.VoiceAudioSession
import com.yasin.assistant.util.VoiceDiagCheck
import com.yasin.assistant.util.VoiceDiagnostics
import com.yasin.assistant.util.VoiceLog
import com.yasin.assistant.util.VoicePipeline
import com.yasin.assistant.util.VoicePolicy
import com.yasin.assistant.util.VoiceRecorder
import com.yasin.assistant.util.VoiceSessionLog
import com.yasin.assistant.util.isAccessibilityEnabled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** role is "user", "assistant" or "status" (small centered notice). id gives LazyColumn stable keys. */
/** 1.18: a step hit its bounded timeout; the reply names the step in Bangla. */
class StepTimeoutException(val step: String) : Exception("timeout:$step")

/** 1.25.0: orchestrator and direct chat fallback both failed. [reasonBn] holds the real cause in Bangla. */
class ModelCallException(val reasonBn: String, cause: Throwable? = null) : Exception(reasonBn, cause)

data class UiMessage(val role: String, val text: String, val id: Long = nextMessageId()) {
    companion object {
        private val counter = java.util.concurrent.atomic.AtomicLong(1)
        private fun nextMessageId(): Long = counter.getAndIncrement()
    }
}

class ConfirmRequest(
    val name: String,
    val summary: String,
    val args: JSONObject,
    val deferred: CompletableDeferred<Boolean>,
    val token: String = "",
    val expiresAt: Long = 0L,
    val actionHash: String = ""
)

data class LiveTurn(val speaker: String, val text: String)

/** Voice choice for one speaker: phone voice name (null = app default), gender (default/female/male), external voice id (null = app default). */
data class VoiceProfile(val voiceName: String? = null, val gender: String = "default", val extId: String? = null)

private data class SpeechItem(val text: String, val utteranceId: String, val profile: VoiceProfile)

enum class LivePhase { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private companion object {
        const val LIVE_NULL_AUDIO_RETRY_LIMIT = 2
        const val LIVE_NO_SPEECH_ROUND_LIMIT = 3
    }

    private val prefs = Prefs(app).also { try { it.fixVoiceKeys() } catch (e: Exception) {} }
    private val executor = ToolExecutor(app) { name, summary -> askConfirm(name, summary) != null }

    // ---- AETHER OMNIDESK (first milestone): Virtual Computer settings (encrypted on device) ----
    var omniDeskUrl: String
        get() = prefs.omniDeskUrl
        set(v) { prefs.omniDeskUrl = v }
    var omniDeskToken: String
        get() = prefs.omniDeskToken
        set(v) { prefs.omniDeskToken = v }

    /** Shows the existing approval card for a Virtual Computer action; returns true only after Yasin's yes. */
    suspend fun approveComputerAction(action: String, summary: String): Boolean =
        askConfirm(if (action == "terminal" || action == "browser") action else "virtual_computer", summary) != null

    // 1.17: last action records for Settings > Activity
    var actionLogText by mutableStateOf("")
    // 1.17: tool results verified in this turn (play, send, call, comment, like, subscribe)
    private val verifiedThisTurn = HashSet<String>()
    // 1.19.4: real failure of the last tool call this turn (excuse guard) and whether any tool ran.
    @Volatile
    private var lastToolFailure: com.yasin.assistant.core.ExcuseGuard.Failure? = null
    @Volatile
    private var toolRanThisTurn: Boolean = false
    // 1.18: permission blocker banner ("", "accessibility", "overlay", "notifications")
    var blockerKind by mutableStateOf("")

    fun clearBlocker() { blockerKind = "" }

    // 1.17: local phone voice fallback state
    private var localSpeechDone: CompletableDeferred<Boolean>? = null
    @Volatile private var localSpeechErrorCode: Int = 0
    var localTtsBackupOn: Boolean by mutableStateOf(com.yasin.assistant.util.VoicePolicy.LOCAL_BACKUP_DEFAULT)

    fun setLocalTtsBackup(on: Boolean) {
        prefs.localTtsBackup = on
        localTtsBackupOn = on
    }

    /** Phone voice: EMERGENCY fallback only, after ElevenLabs and Gemini both fail. Never silent. */
    private suspend fun trySpeakLocal(item: SpeechItem, clean: String): Boolean {
        if (!prefs.localTtsBackup) {
            logVoice("play=no | ফোনের TTS ব্যাকআপ বন্ধ | local-tts | reason=backup_off")
            return false
        }
        val t = tts ?: run {
            logVoice("play=no | ফোনের TTS নেই | local-tts | reason=tts_null")
            return false
        }
        if (ttsStatus == "missing") {
            logVoice("play=no | ফোনের TTS ভাষা নেই | local-tts | ttsStatus=missing")
            return false
        }
        val codeText = "local-tts | HTTP 0 | bytes=0 | voice=local"
        return try {
            val done = CompletableDeferred<Boolean>()
            localSpeechDone = done
            localSpeechErrorCode = 0
            try { t.stop() } catch (e: Exception) {}
            try { applyTtsLanguage() } catch (e: Exception) {}
            val res = withContext(Dispatchers.Main) {
                t.speak(clean.take(4000), TextToSpeech.QUEUE_FLUSH, null, item.utteranceId + "_local")
            }
            if (res != TextToSpeech.SUCCESS) {
                logVoice("play=no | ফোনের TTS শুরু হয়নি | $codeText | speakResult=$res")
                if (localSpeechDone === done) localSpeechDone = null
                return false
            }
            val ok = try { withTimeoutOrNull(playbackTimeout(clean)) { done.await() } ?: false } catch (e: Exception) { false }
            val errCode = localSpeechErrorCode
            if (localSpeechDone === done) localSpeechDone = null
            withContext(Dispatchers.Main) {
                if (ok) {
                    logVoice("play=yes | ইমার্জেন্সি ফোনের গলায় ব্যাকআপ | $codeText | emergency=1")
                    voiceEvent(VoiceSessionLog.line(voiceSessionId, "tts_local", "OK", 0, 0.0, "onDone", "engine=phone-tts emergency=1 textLen=${clean.length}"))
                } else {
                    logVoice("play=no | ফোনের গলায় ব্যাকআপেও শব্দ বাজেনি | $codeText | err=$errCode")
                    voiceEvent(VoiceSessionLog.line(voiceSessionId, "tts_local", "PLAY_FAILED_$errCode", 0, 0.0, "onError/timeout", "engine=phone-tts ttsStatus=$ttsStatus"))
                }
            }
            ok
        } catch (e: Exception) {
            logVoice("play=no | ফোনের TTS সমস্যা | local-tts | err=${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}")
            false
        }
    }
    private val agentStore = AgentStore(app)
    private val clientStore = ClientStore(app)
    private val scope = viewModelScope
    private val chatFile = File(app.filesDir, "chat.json")
    // 1.19: Room history (chats, messages, agent tasks, lessons) on the phone.
    private val historyRepo by lazy { com.yasin.assistant.data.history.HistoryRepo(getApplication()) }
    var activeChatId by mutableStateOf("")
        private set
    var chatList by mutableStateOf<List<com.yasin.assistant.data.history.ChatEntity>>(emptyList())
        private set
    var agentTasks by mutableStateOf<List<com.yasin.assistant.data.history.AgentTaskEntity>>(emptyList())
        private set
    var lessons by mutableStateOf<List<com.yasin.assistant.data.history.LessonEntity>>(emptyList())
        private set
    var teachEnabled by mutableStateOf(prefs.teachEnabled)
        private set
    private data class ChatBoot(
        val chats: List<com.yasin.assistant.data.history.ChatEntity>,
        val active: String,
        val msgs: List<com.yasin.assistant.data.history.ChatMsgEntity>
    )
    private val mainHandler = Handler(Looper.getMainLooper())

    val messages = mutableStateListOf<UiMessage>()
    private val apiMessages = JSONArray()

    /** 1.19.7: every apiMessages change and read goes through these locked helpers. */
    private fun apiPut(o: JSONObject) { synchronized(apiMessages) { apiMessages.put(o) } }
    private fun apiClear() { synchronized(apiMessages) { while (apiMessages.length() > 0) apiMessages.remove(0) } }

    var busy by mutableStateOf(false)
        private set
    // 1.20.8: time spent waiting for the user on an approval card is not counted in the tool deadline.
    @Volatile
    private var approvalWaitMs = 0L

    // 1.20.7: the status line stays in the chat only; the old edge-glow overlay shows no text.
    private var statusLineState by mutableStateOf("")
    var statusLine: String
        get() = statusLineState
        set(value) {
            statusLineState = value
        }
    var pendingConfirm by mutableStateOf<ConfirmRequest?>(null)
        private set
    var quickVoice by mutableStateOf(false)
        private set

    var providerId by mutableStateOf(prefs.providerId)
        private set
    var baseUrl by mutableStateOf(prefs.baseUrl)
        private set
    var model by mutableStateOf(prefs.model)
        private set
    var language by mutableStateOf(prefs.language)
        private set
    var speakReplies by mutableStateOf(prefs.speakReplies)
        private set
    var edgeGlow by mutableStateOf(prefs.edgeGlow)
        private set
    /** 1.13: phone control works during a live call. */
    var callPhoneControl by mutableStateOf(prefs.callPhoneControl)
        private set
    var hasKey by mutableStateOf(prefs.apiKey.isNotBlank())
        private set

    var onboarded by mutableStateOf(prefs.onboarded)
        private set
    var persona by mutableStateOf(prefs.persona)
        private set
    var personaCustom by mutableStateOf(prefs.personaCustom)
        private set
    var voiceProvider by mutableStateOf(prefs.voiceProvider)
        private set
    var voiceKeySaved by mutableStateOf(com.yasin.assistant.util.VoiceKeys.pickEleven(prefs.voiceKey, prefs.keyFor("elevenlabs")).isNotBlank())
        private set
    var voiceId by mutableStateOf(prefs.voiceId)
        private set
    /** 1.19.4: Voice Design is hidden when the saved key has no permission or plan for it. */
    var voiceDesignBlocked by mutableStateOf(prefs.voiceDesignBlocked)
        private set
    var voiceGender by mutableStateOf(prefs.voiceGender)
        private set
    /** 1.25.0: permanent Voice A (male) / Voice B (female) identity and their saved ElevenLabs IDs. */
    var voiceIdentitySel by mutableStateOf(com.yasin.assistant.util.VoiceIdentity.normalize(prefs.voiceIdentity))
        private set
    var voiceIdFemale by mutableStateOf(prefs.voiceIdFemale)
        private set
    var voiceIdMale by mutableStateOf(prefs.voiceIdMale)
        private set
    var wakeEnabled by mutableStateOf(prefs.wakeEnabled)
        private set
    var wakePitch by mutableStateOf(prefs.voicePitch)
        private set
    var wakePassphrase by mutableStateOf(prefs.wakePassphrase)
        private set
    var proactive by mutableStateOf(prefs.proactive)
        private set
    var proactiveMinutes by mutableStateOf(prefs.proactiveMinutes)
        private set
    var telegramEnabled by mutableStateOf(prefs.telegramEnabled)
        private set
    var telegramKeySaved by mutableStateOf(prefs.telegramToken.isNotBlank())
        private set
    var telegramChatId by mutableStateOf(prefs.telegramChatId)
        private set

    var paymentDetails by mutableStateOf(prefs.paymentDetails)
        private set
    var dailyReportEnabled by mutableStateOf(prefs.dailyReportEnabled)
        private set
    var dailyReportHour by mutableStateOf(prefs.dailyReportHour)
        private set
    var dailyReportMinute by mutableStateOf(prefs.dailyReportMinute)
        private set
    /** Text put into the chat box by a tap on a follow-up notification. Never sent by itself. */
    var draftText by mutableStateOf<String?>(null)
        private set
    var videoBusy by mutableStateOf(false)
        private set
    var capcutEnabled by mutableStateOf(prefs.capcutEnabled)
        private set
    var videoSaveNotes by mutableStateOf(prefs.videoSaveNotes)
        private set
    var screenWatchConsent by mutableStateOf(prefs.screenWatchConsent)
        private set
    var announceCaller by mutableStateOf(prefs.announceCaller)
        private set
    var missedCallSms by mutableStateOf(prefs.missedCallSms)
        private set
    var missedCallSmsText by mutableStateOf(prefs.missedCallSmsText)
        private set
    var termuxEnabled by mutableStateOf(prefs.termuxEnabled)
        private set
    var voiceSpeed by mutableStateOf(prefs.voiceSpeed)
        private set
    /** Editable model names per provider (shown in Settings). */
    var geminiModel by mutableStateOf(prefs.modelFor("gemini"))
        private set
    var groqModel by mutableStateOf(prefs.modelFor("groq"))
        private set
    var openaiModel by mutableStateOf(prefs.modelFor("openai"))
        private set
    var zaiModel by mutableStateOf(prefs.modelFor("zai"))
        private set
    var keysVersion by mutableStateOf(0)
        private set
    // 1.22.0: Multi-Brain engine state (shown in the model selector panel).
    var brainMode by mutableStateOf(prefs.brainMode)
        private set
    var brainProvider by mutableStateOf(prefs.brainSelectedProvider.ifBlank { prefs.providerId })
        private set
    var brainJudgeProvider by mutableStateOf(prefs.brainJudgeProvider.ifBlank { "gemini" })
        private set
    var brainTimeoutSec by mutableStateOf(prefs.brainTimeoutSec)
        private set
    var brainStream by mutableStateOf(prefs.brainStream)
        private set
    var brainTick by mutableStateOf(0)
        private set
    var brainModel by mutableStateOf(prefs.modelFor(prefs.brainSelectedProvider.ifBlank { prefs.providerId }))
        private set
    var lastBrainInfo by mutableStateOf("")
        private set
    var lastBrainParticipants by mutableStateOf<List<com.yasin.assistant.brain.Participant>>(emptyList())
        private set
    var openRouterFreeModels by mutableStateOf<List<com.yasin.assistant.brain.OpenRouterModels.FreeModel>>(emptyList())
        private set
    var openRouterModelsStatus by mutableStateOf("")
        private set
    var openRouterModelsBusy by mutableStateOf(false)
        private set
    private val brainReqSeq = java.util.concurrent.atomic.AtomicInteger(0)
    /** Small preview of the picked image or video, shown in chat while AETHER looks at it. */
    var mediaThumb by mutableStateOf<Bitmap?>(null)
        private set
    var mediaLabel by mutableStateOf("")
        private set
    /** Short summary of the last video analysed, kept for agents (for example CapCut editing help). */
    private var lastVideoSummary: String = ""

    /** Image generated by AETHER and shown inline in chat. */
    var chatImage by mutableStateOf<Bitmap?>(null)
        private set
    var chatImageLabel by mutableStateOf("")
        private set
    /** Router self-test result shown in Settings. */
    var routerTestResult by mutableStateOf("")
        private set
    /** Real voice self-test result shown in Settings: running, ok:elevenlabs, ok:gemini, failed, key_empty. */
    var ttsTestResult by mutableStateOf("")
        private set
    /** 1.14: short Bangla detail of the voice self-test (which engine was tried, what went wrong). */
    var ttsTestDetail by mutableStateOf("")
        private set
    /** 1.14: the last lines of the readable voice log, shown in Settings. */
    var voiceLogText by mutableStateOf("")
        private set
    /** 1.16: "ভয়েস ঠিক করো" is running. */
    var voiceFixRunning by mutableStateOf(false)
        private set
    /** 1.16: one short Bangla line after each step of "ভয়েস ঠিক করো". */
    var voiceFixLines by mutableStateOf<List<String>>(emptyList())
        private set
    /** 1.16: strict route hint for the model when a message/call body must come from context. */
    @Volatile
    private var turnRouteHint: String = ""
    /** Short-lived emotional mood shared by chat and voice. */
    private var mood: String = "normal"
    private var moodUntil: Long = 0L
    /** True only for an explicit "send this message" command in the current turn. */
    @Volatile
    private var autoSendTurn: Boolean = false
    /** Bumped every time the live call goes back to listening, so the recorder restarts. */
    var listenTick by mutableStateOf(0)
        private set

    fun bumpListen() { listenTick++ }

    // ---- 1.19.5 voice diagnostics and live-call error state ----
    var voiceSessionId by mutableStateOf("")
        private set
    var voiceLastStep by mutableStateOf("")
        private set
    var voiceLastError by mutableStateOf("")
        private set
    var voiceLastErrorCode by mutableStateOf("")
        private set
    var voiceLastRms by mutableStateOf(0.0)
        private set
    var liveError by mutableStateOf("")
        private set
    var liveErrorCode by mutableStateOf("")
        private set
    var liveVoiceNotice by mutableStateOf("")
        private set
    var liveRetryCount by mutableStateOf(0)
        private set
    var liveRounds by mutableStateOf(0)
        private set
    var voiceDiagChecks by mutableStateOf<List<VoiceDiagCheck>>(emptyList())
        private set
    var voiceDiagRunning by mutableStateOf(false)
        private set
    var voiceAuditionResult by mutableStateOf("")
        private set
    private var liveAudioSnapshot: VoiceAudioSession.Snapshot = VoiceAudioSession.Snapshot()
    private var lastVoiceNoticeText: String = ""
    @Volatile private var currentPlayedEngine: String = ""

    var profile by mutableStateOf<DeviceProfile?>(DeviceScanner.load(app))
        private set
    val agents = mutableStateListOf<Agent>()

    // 1.21.0 Design Studio: one saved design drives the whole home UI. Undo keeps the last 12 designs.
    var design by mutableStateOf(com.yasin.assistant.design.DesignConfig())
    var designBusy by mutableStateOf(false)
        private set
    var designAiStatus by mutableStateOf("")
    /** 1.21.0: home Mute button. While true AETHER makes no spoken reply (the text reply still shows). */
    var voiceMuted by mutableStateOf(false)
    private val designUndo = ArrayDeque<String>()
    fun canUndoDesign(): Boolean = designUndo.isNotEmpty()
    fun applyDesign(new: com.yasin.assistant.design.DesignConfig, pushUndo: Boolean = true) {
        if (pushUndo) {
            designUndo.addLast(com.yasin.assistant.design.DesignSanitizer.toJson(design))
            while (designUndo.size > 12) designUndo.removeFirst()
        }
        design = new
        com.yasin.assistant.design.DesignStore.save(getApplication(), new)
    }
    fun undoDesign(): Boolean {
        val prev = designUndo.removeLastOrNull() ?: return false
        design = com.yasin.assistant.design.DesignSanitizer.fromJson(prev)
        com.yasin.assistant.design.DesignStore.save(getApplication(), design)
        return true
    }
    fun resetDesign() {
        applyDesign(com.yasin.assistant.design.DesignConfig())
    }
    /** Import/export text -> validated design. Null = applied; otherwise an honest error (old design stays). */
    fun importDesignJson(raw: String): String? {
        val r = com.yasin.assistant.design.DesignSanitizer.applyJson(raw, design)
        if (r.error != null) return r.error
        if (r.changedKeys == 0) return "error: no valid design fields found"
        applyDesign(r.config)
        return null
    }
    fun exportDesignJson(): String = com.yasin.assistant.design.DesignSanitizer.toJson(design)

    /** AI design with the user's own key (Settings). No key/network/bad JSON: old design stays, Bangla error. */
    fun designFromAi(promptIn: String) {
        val prompt = promptIn.trim()
        if (prompt.isEmpty()) { designAiStatus = "কী ডিজাইন চাও লেখো। / Write what design you want."; return }
        if (designBusy) return
        val hasKey = prefs.apiKey.isNotBlank() || com.yasin.assistant.data.Providers.all.any { prefs.keyFor(it.id).isNotBlank() }
        if (!hasKey) {
            designAiStatus = "API key নেই। Settings-এ নিজের Gemini/Groq/OpenAI key দাও, তারপর আবার চেষ্টা করো। / No API key. Add your own key in Settings."
            return
        }
        designBusy = true
        designAiStatus = "ডিজাইন তৈরি করছি… / Designing…"
        scope.launch(Dispatchers.IO) {
            try {
                val sys = JSONObject().put("role", "system").put("content",
                    "You are the AETHER Design Studio designer. Reply with ONLY a JSON object, no text, no markdown. " +
                        "Allowed keys only: bg, glow, panel, fg, mut, cy, gold, brandc, solid, in, hfont, bfont, fs, hs, card, op, rad, bw, cglow, br, gap, center, nonav, nolabels, stars, starc, stars_size, twinkle, shoot, dim, scene, sunc, sun, sunglow, rays, planets, planetc, orbitc, speed, tilt, sat, sunlabel, lh, text, hide, order. " +
                        "Colors must be #RRGGBB hex. Numbers: fs 10-24, hs 16-48, card 0-40, op 0.3-1, rad 0-40, bw 0-6, cglow 0-1, stars_size 0.5-2.5, dim 0-0.8, sun 0.5-1.6, sunglow 0-1, speed 0.2-3, tilt 0-45, hue 0-360. " +
                        "scene is 'sun' or 'art'. hfont/bfont one of system, serif, mono, cursive, sans. " +
                        "AETHER home is a dark blue/gold sun-orbit design. Keep it readable. Example: {'bg':'#07142A','sunc':'#F5C26B','stars':true,'speed':1}")
                val usr = JSONObject().put("role", "user").put("content", prompt)
                val arr = JSONArray().put(sys).put(usr)
                val reply = try {
                    withTimeout(40_000L) { chatSafe(arr, JSONArray(), forceSingle = true) }
                } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                    withContext(Dispatchers.Main) { designAiStatus = "সময় শেষ: AI ডিজাইন ৪০ সেকেন্ডে আসেনি। পুরনো ডিজাইন অটুট আছে। / Timed out; old design kept."; designBusy = false }
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) { designAiStatus = "AI ডিজাইন করা যায়নি (${e.javaClass.simpleName})। ইন্টারনেট/key দেখে আবার চেষ্টা করো। পুরনো ডিজাইন অটুট। / AI design failed; old design kept."; designBusy = false }
                    return@launch
                }
                val text = reply.content.orEmpty()
                val r = com.yasin.assistant.design.DesignSanitizer.applyJson(text, design)
                withContext(Dispatchers.Main) {
                    when {
                        r.error != null -> designAiStatus = "AI ভুল/অসম্পূর্ণ JSON দিয়েছে; পুরনো ডিজাইন অটুট আছে। / Bad JSON from AI; old design kept."
                        r.changedKeys == 0 -> designAiStatus = "AI-র উত্তরে বৈধ ডিজাইন পাওয়া যায়নি; পুরনো ডিজাইন অটুট। / No valid design fields; old design kept."
                        else -> { applyDesign(r.config); designAiStatus = "ডিজাইন আপডেট হয়েছে (${r.changedKeys}টি সেটিং)। / Design updated." }
                    }
                    designBusy = false
                }
            } catch (e: CancellationException) {
                withContext(Dispatchers.Main) { designBusy = false }
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { designAiStatus = "AI ডিজাইন করা যায়নি। পুরনো ডিজাইন অটুট। / AI design failed; old design kept."; designBusy = false }
            }
        }
    }
    val suggestions = mutableStateListOf<AgentSuggestion>()
    var personaFavorites by mutableStateOf(prefs.personaFavorites)
        private set
    var voiceProfilesVersion by mutableStateOf(0)
        private set
    val clients = mutableStateListOf<Client>()

    // Live call state
    var liveCall by mutableStateOf(false)
        private set
    var liveTeam by mutableStateOf(false)
        private set
    var liveAgents by mutableStateOf<List<Agent>>(emptyList())
        private set
    var livePhase by mutableStateOf(LivePhase.IDLE)
        private set
    /** 1.26.0: real engine state (Gemini Live native audio -> fallback TTS pipeline) and its text. */
    var liveEngineState by mutableStateOf(com.yasin.assistant.voice.VoiceCallState.IDLE)
        private set
    var liveEngineLabel by mutableStateOf("")
        private set
    /** True while the native Gemini Live engine owns the live call (old WAV recorder loop is off). */
    var liveNativeActive by mutableStateOf(false)
        private set
    /** 1.26.0 section 9: Voice Diagnostics data (provider, model, connection, mic, playback, errors). */
    var liveVoiceDiag by mutableStateOf(com.yasin.assistant.voice.LiveVoiceDiagnostics())
        private set
    private var liveEngineObj: com.yasin.assistant.voice.LiveCallEngine? = null
    private var liveGreetSent: Boolean = false
    var liveTurns by mutableStateOf<List<LiveTurn>>(emptyList())
        private set
    /** Name of whoever is speaking right now in a call ("AETHER" or an agent name). */
    var liveSpeaker by mutableStateOf("")
        private set
    private val liveMessages = JSONArray()

    // 1.24.0 live call stages (incoming ring / outgoing dialing / connected) and call controls.
    var callStage by mutableStateOf(com.yasin.assistant.util.CallStage.IDLE)
        private set
    var callDirection by mutableStateOf(com.yasin.assistant.util.CallDirection.OUTGOING)
        private set
    /** Wall-clock time when the call connected; the call timer counts from here. 0 = not connected. */
    var callStartedAt by mutableStateOf(0L)
        private set
    var speakerOn by mutableStateOf(true)
        private set
    var liveBargeCount by mutableStateOf(0)
        private set
    private var callConnectJob: Job? = null

    // 1.24.0 central orchestrator: what each agent is doing / finished / failed (newest first).
    private val activityLog = com.yasin.assistant.orchestrator.AgentActivityLog(40)
    var agentFeed by mutableStateOf<List<com.yasin.assistant.orchestrator.AgentActivityItem>>(emptyList())
        private set
    /** Sequence of the last plan, e.g. "JARVIS → EDITOR" (shown in the agent activity monitor). */
    var planSummary by mutableStateOf("")
        private set

    /** 1.19.6: "ok", "default_voice", "missing" or "init_failed". Shown in plain Bangla + English. */
    var ttsStatus by mutableStateOf("")
        private set
    /** 1.19.6: real phone-recognizer bn-BD answer from the diagnostic probe (null = not checked yet). */
    @Volatile private var bnBdSupported: Boolean? = null
    @Volatile private var bnBdErrorCode: Int = 0

    private var job: Job? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val speechQueue = ArrayDeque<SpeechItem>()
    @Volatile private var currentSpeech: SpeechItem? = null
    private var lastLiveSpeechId: String? = null
    /** 1.13: chat commands wait in one queue instead of being dropped while a task runs. */
    private val taskQueue = ArrayDeque<String>()
    /** 1.13: things Yasin said during a live call while AETHER was busy; handled after the reply. */
    private val liveQueue = ArrayDeque<String>()
    /** 1.15: last failed voice try of this session, for the one Bangla line in the Voice log. */
    private var lastVoiceFailure = VoiceEngine.SynthOutcome(null, "", "no_key")
    /** 1.25.0: audio cache for fixed instruction lines (bounded in-memory LRU). */
    private val ttsCache = com.yasin.assistant.util.VoiceCache(24)
    /** 1.25.0 bug 4: real Bangla error of the last failed turn (used by multi-step plans too). */
    @Volatile private var lastTurnError: String = ""
    /** 1.25.0 bug 3: message target remembered from "...ke msg dao" when AETHER writes the text. */
    private var pendingComposeApp: String = ""
    private var pendingComposeTarget: String = ""

    init {
        try { design = com.yasin.assistant.design.DesignStore.load(getApplication()) } catch (e: Exception) {}
        // 1.22.0: one shared health monitor + key pool for Brain chat, legacy AiRouter and voice.
        try { com.yasin.assistant.brain.BrainRuntime.bind(prefs) } catch (e: Exception) {}
        AiRouter.fixStaleModels(prefs)
        model = prefs.model
        AiRouter.onModelSaved = { pid, newModel ->
            mainHandler.post {
                if (pid == prefs.providerId) model = prefs.model
                if (pid == "gemini") geminiModel = prefs.modelFor("gemini")
                if (pid == "groq") groqModel = prefs.modelFor("groq")
                if (pid == "openai") openaiModel = prefs.modelFor("openai")
                if (pid == "zai") zaiModel = prefs.modelFor("zai")
            }
        }
        voiceLogText = VoiceLog.read(app)
        try { localTtsBackupOn = prefs.localTtsBackup } catch (e: Exception) {}
        loadChat()
        // 1.24.0: last agent activity (running entries from a dead process become Stopped).
        try {
            activityLog.restore(com.yasin.assistant.data.AgentActivityStore.load(app))
            agentFeed = activityLog.items()
        } catch (e: Exception) {}
        reloadAgents()
        reloadClients()
        applySchedules()
        try { com.yasin.assistant.data.automation.AutomationScheduler.rescheduleAll(getApplication()) } catch (e: Exception) {}
        applyProactive()
        applyDailyReport()
        try { ClientFollowupReceiver.scheduleAll(app) } catch (e: Exception) {}
        rescanDevice()
        // 1.18: resume a task that a kill interrupted, and run work missed while the phone was off.
        mainHandler.postDelayed({ try { if (!busy) resumeInterruptedTask() } catch (e: Exception) {} }, 1500)
        scope.launch(Dispatchers.IO) { try { processMissedWork() } catch (e: Exception) {} }
        // 1.17: local phone voice is the approved last-resort fallback (Settings toggle, OFF by default since 1.20.1).
        try {
            tts = TextToSpeech(getApplication()) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {}
                        override fun onDone(utteranceId: String?) { localSpeechDone?.complete(true) }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) { localSpeechErrorCode = -1; localSpeechDone?.complete(false) }
                        override fun onError(utteranceId: String?, errorCode: Int) { localSpeechErrorCode = errorCode; localSpeechDone?.complete(false) }
                    })
                    applyTtsLanguage()
                } else {
                    ttsStatus = "init_failed"
                }
            }
        } catch (e: Exception) { tts = null; ttsStatus = "init_failed" }
        scope.launch(Dispatchers.IO) {
            try { AiRouter.selfCheck(prefs) } catch (e: Exception) {}
        }
    }

    private fun effectiveLang(): String = Texts.resolve(language)

    // ---------- Device profile ----------

    fun rescanDevice() {
        val ttsLocales: List<String> = try {
            tts?.availableLanguages?.mapNotNull { it?.toLanguageTag() }?.sorted() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        val accOn = isAccessibilityEnabled(getApplication())
        scope.launch(Dispatchers.IO) {
            try {
                val p = DeviceScanner.scan(getApplication(), ttsLocales, accOn)
                DeviceScanner.save(getApplication(), p)
                withContext(Dispatchers.Main) { profile = p }
            } catch (e: Exception) {
                // keep the old profile
            }
        }
    }

    // ---------- Onboarding ----------

    fun completeOnboarding() {
        prefs.onboarded = true
        onboarded = true
        stopSpeaking()
    }

    fun speakGuide(text: String) {
        if (text.isBlank()) return
        speakReply(text, "guide")
    }

    fun stopSpeaking() {
        speechQueue.clear()
        currentSpeech = null
        lastLiveSpeechId = null
        try { tts?.stop() } catch (e: Exception) {}
        try { com.yasin.assistant.net.VoicePlayer.stop() } catch (e: Exception) {}
    }

    /**
     * 1.20.0 barge-in: Yasin talked over AETHER. Stop the playback at once and send his
     * recorded words as the next turn. Echo is ignored by VoiceVad.isBargeIn.
     */
    fun onBargeIn(result: VoiceRecorder.Result) {
        if (!liveCall || livePhase != LivePhase.SPEAKING) return
        if (!result.ok || result.wav == null) return
        if (!com.yasin.assistant.util.VoiceVad.isBargeIn(result.peakRms, result.durationMs)) return
        liveLog("live_barge_in", "OK", result.pcmBytes, result.peakRms, "interrupt", "durationMs=${result.durationMs} phase=$livePhase")
        stopSpeaking()
        ensureLiveAudio()
        livePhase = LivePhase.LISTENING
        listenTick++
        onLiveAudio(result.wav!!)
    }

    /**
     * 1.24.0 barge-in at speech start: Yasin started talking while AETHER was speaking.
     * The playback and the rest of the speech queue are cancelled at once; the barge recorder keeps
     * recording Yasin's words and they become the next turn through the normal onLiveRecording path.
     */
    fun onBargeInOnset() {
        if (!liveCall || livePhase != LivePhase.SPEAKING) return
        liveBargeCount = liveBargeCount + 1
        liveLog("live_barge_in", "ONSET", 0, 0.0, "interrupt", "speech detected while speaking; playback cancelled at once")
        stopSpeaking()
        ensureLiveAudio()
        livePhase = LivePhase.LISTENING
    }

    // ---------- 1.24.0 agent activity helpers ----------

    private fun activityPublish() {
        val items = activityLog.items()
        mainHandler.post { try { agentFeed = items } catch (e: Exception) {} }
        scope.launch(Dispatchers.IO) {
            try { com.yasin.assistant.data.AgentActivityStore.save(getApplication(), items.reversed().takeLast(40)) } catch (e: Exception) {}
        }
    }

    private fun activityStart(agentId: String, agentName: String, task: String): Long {
        val id = activityLog.start(agentId, agentName, task)
        activityPublish()
        return id
    }

    /** Honest end of one agent step: DONE, DONE (verified), UNVERIFIED, FAILED or STOPPED (see AgentVerifier). */
    private fun activityFinish(id: Long, reply: String?) {
        val stopped = com.yasin.assistant.util.RunControl.isStopped()
        val v = com.yasin.assistant.orchestrator.AgentVerifier.verify(
            reply, toolRanThisTurn, lastToolFailure != null,
            synchronized(verifiedThisTurn) { verifiedThisTurn.toSet() }, stopped
        )
        val st = when (v.status) {
            com.yasin.assistant.orchestrator.AgentVerifier.Status.DONE -> com.yasin.assistant.orchestrator.ActivityStatus.DONE
            com.yasin.assistant.orchestrator.AgentVerifier.Status.UNVERIFIED -> com.yasin.assistant.orchestrator.ActivityStatus.UNVERIFIED
            com.yasin.assistant.orchestrator.AgentVerifier.Status.FAILED -> com.yasin.assistant.orchestrator.ActivityStatus.FAILED
            com.yasin.assistant.orchestrator.AgentVerifier.Status.STOPPED -> com.yasin.assistant.orchestrator.ActivityStatus.STOPPED
        }
        activityLog.finish(id, st, if (effectiveLang() == "bn") v.noteBn else v.note, v.verified)
        activityPublish()
    }

    /** Built-in (or user-edited) agent for a core role; falls back to the core default if missing. */
    private fun agentForRole(role: com.yasin.assistant.orchestrator.CoreAgent): Agent {
        agentById(role.id)?.let { return it }
        return Agent(id = role.id, name = role.label, role = role.roleLine, instruction = role.instruction, builtin = true)
    }

    /** Step framing for the central planner (empty for a plain non-planned run). */
    private fun stepInstruction(plan: com.yasin.assistant.orchestrator.AgentPlan, index: Int, previous: String): String {
        val step = plan.steps.getOrNull(index) ?: return ""
        val agent = step.agent
        val sb = StringBuilder()
        sb.append("ORCHESTRATOR PLAN: ").append(plan.sequence).append(".\n")
        sb.append("You are ").append(agent.label).append(" (").append(agent.bangla).append(") for step ").append(index + 1).append(" of ").append(plan.steps.size).append(".\n")
        sb.append("Step task: ").append(step.task).append("\n")
        sb.append("Why you: ").append(step.reason).append(".\n")
        if (previous.isNotBlank()) sb.append("Earlier step results (use them, do not repeat them): ").append(previous).append("\n")
        sb.append("Do only your part of the request with the real tools. The app still shows Yasin the approval card before any outbound or destructive action. Never claim an action was done unless the tool result verified it; if your part is only writing, write it fully.\n")
        return sb.toString()
    }

    /** 1.20.0: tap-to-interrupt — stop speaking now and listen to Yasin again. */
    fun interruptSpeech() {
        if (!liveCall) return
        if (liveNativeActive) {
            liveEngineObj?.interrupt()
            liveLog("live_interrupt", "OK", 0, 0.0, "tap", "engine=Gemini Live state=$liveEngineState")
            liveEngineState = com.yasin.assistant.voice.VoiceCallState.INTERRUPTED
            liveEngineLabel = engineStateLabel(liveEngineState)
            return
        }
        if (livePhase != LivePhase.SPEAKING && livePhase != LivePhase.THINKING) return
        liveLog("live_interrupt", "OK", 0, 0.0, "tap", "phase=$livePhase")
        stopSpeaking()
        try { VoiceRecorder.current?.cancel() } catch (e: Exception) {}
        ensureLiveAudio()
        livePhase = LivePhase.LISTENING
        listenTick++
    }

    // ---------- Chat ----------

    private fun isGeminiNow(): Boolean =
        providerId == "gemini" || LlmClient.isGemini(baseUrl)

    private fun friendlyProblem(bn: Boolean): String =
        if (bn) "একটু সমস্যা হয়েছে, আবার চেষ্টা করছি।" else "A small problem happened. Trying again."

    private fun friendlyProblemFinal(bn: Boolean): String =
        if (bn) "এখন একটু সমস্যা হচ্ছে। একটু পরে আবার চেষ্টা করুন।" else "A small problem is happening now. Please try again in a moment."

    /** One chat call over the fallback chain. Retries once on total failure. Never shows raw errors. */
    /** True when a text looks like a raw HTTP/JSON/stack error that must never appear in chat. */
    private fun looksRawError(s: String): Boolean {
        val t = s.trim().lowercase()
        if (t.isEmpty()) return false
        return t.startsWith("⚠") || Regex("^https?\\s*[45]\\d\\d").containsMatchIn(t) ||
            t.contains("thought_signature") || t.contains("\"error\"") || t.contains("stack trace") ||
            t.contains("exception:") || t.contains("invalid_argument") || t.contains("api key not valid") ||
            t.contains("\"code\": 4") || t.contains("\"code\": 5") || t.contains("\"code\":4") || t.contains("\"code\":5")
    }

    /** 1.22.0: snapshot of the Multi-Brain settings for one request. */
    private fun brainSettings(): com.yasin.assistant.brain.BrainSettings {
        val sel = prefs.brainSelectedProvider.takeIf { com.yasin.assistant.brain.Brains.exists(it) }
            ?: prefs.providerId.takeIf { com.yasin.assistant.brain.Brains.exists(it) }
            ?: "gemini"
        val provs = com.yasin.assistant.brain.BrainFacts.PRIORITY.map { id ->
            val p = Providers.byId(id)
            val base = if (id == prefs.providerId && prefs.baseUrl.isNotBlank()) prefs.baseUrl else p.baseUrl
            com.yasin.assistant.brain.BrainProviderState(
                id = id,
                baseUrl = base,
                model = prefs.modelFor(id).ifBlank { p.defaultModel },
                enabled = prefs.brainProviderEnabled(id),
                keys = prefs.keysFor(id)
            )
        }
        return com.yasin.assistant.brain.BrainSettings(
            mode = com.yasin.assistant.brain.BrainMode.parse(prefs.brainMode),
            selectedProvider = sel,
            selectedModel = prefs.modelFor(sel),
            judgeProvider = prefs.brainJudgeProvider.ifBlank { "gemini" },
            judgeModel = prefs.brainJudgeModel,
            timeoutMs = prefs.brainTimeoutSec * 1000L,
            stream = prefs.brainStream,
            providers = provs
        )
    }

    /** One request through the Multi-Brain orchestrator (Single / Team / Auto). */
    private suspend fun brainChat(messages: JSONArray, tools: JSONArray, live: Boolean, onDelta: ((String) -> Unit)?, forceSingle: Boolean = false): LlmClient.Reply {
        // 1.24.0: in a live call the per-provider timeout is short (12 s) so a 429 / dead provider is left sooner.
        val settings = brainSettings().let {
            if (live) it.copy(timeoutMs = com.yasin.assistant.util.CallFlow.LIVE_PROVIDER_TIMEOUT_MS) else it
        }
        val id = "b" + brainReqSeq.incrementAndGet()
        val reply = com.yasin.assistant.brain.BrainRuntime.orchestrator.run(
            requestId = id, settings = settings, messages = messages, tools = tools, live = live,
            modeOverride = if (forceSingle) com.yasin.assistant.brain.BrainMode.SINGLE else null,
            stream = prefs.brainStream && onDelta != null, onDelta = onDelta
        )
        mainHandler.post {
            lastBrainParticipants = reply.participants
            val judge = if (reply.mode == com.yasin.assistant.brain.BrainMode.TEAM) {
                when {
                    reply.judgeProvider.isNotBlank() -> " · judge=${reply.judgeProvider}"
                    reply.judgeFailed -> " · judge failed (best answer)"
                    else -> ""
                }
            } else ""
            lastBrainInfo = "${reply.mode.id} · ${reply.providerId}/${reply.model} · ${reply.latencyMs}ms · " +
                "tok ${reply.tokensIn}+${reply.tokensOut}$judge"
            brainTick++
        }
        // AI Team: name the models that took part under the reply (Bangla + English).
        val footer = reply.teamFooter(effectiveLang())
        if (footer.isNotBlank() && reply.reply.toolCalls.isEmpty()) {
            return reply.reply.copy(content = reply.reply.content.trimEnd() + footer)
        }
        return reply.reply
    }

    /** Human label of the active brain (shown in the model selector panel and Settings). */
    fun activeBrainLabel(): String {
        val mode = com.yasin.assistant.brain.BrainMode.parse(prefs.brainMode)
        val sel = prefs.brainSelectedProvider.takeIf { com.yasin.assistant.brain.Brains.exists(it) }
            ?: prefs.providerId.takeIf { com.yasin.assistant.brain.Brains.exists(it) }
            ?: "gemini"
        return when (mode) {
            com.yasin.assistant.brain.BrainMode.TEAM -> "AI Team (Gemini + Groq + Z.ai + OpenRouter)"
            com.yasin.assistant.brain.BrainMode.AUTO -> "Auto Intelligence"
            else -> "Single Brain · ${com.yasin.assistant.brain.BrainFacts.name(sel)} · ${prefs.modelFor(sel)}"
        }
    }

    /** 1.25.0 bug 4: the earlier direct chat path (AiRouter over every key/provider) as a real fallback. */
    private suspend fun legacyDirectChat(messages: JSONArray, tools: JSONArray, timeoutMs: Long): LlmClient.Reply =
        withContext(Dispatchers.IO) {
            withTimeout(timeoutMs) { AiRouter.chat(prefs, messages, tools) }
        }

    private suspend fun chatSafe(messages: JSONArray, tools: JSONArray, live: Boolean = false, onDelta: ((String) -> Unit)? = null, forceSingle: Boolean = false): LlmClient.Reply {
        // 1.24.0 live fast path: the Multi-Brain orchestrator already rotates keys on 429/quota and
        // falls to the next provider inside one call. No 600 ms sleep and no second full attempt in a
        // live call; one short bounded attempt (18 s) keeps the reply fast.
        if (live) {
            val liveTimeout = com.yasin.assistant.util.CallFlow.LIVE_MODEL_TIMEOUT_MS
            var brainErr: Throwable? = null
            try {
                return withContext(Dispatchers.IO) { withTimeout(liveTimeout) { brainChat(messages, tools, true, onDelta, forceSingle) } }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                brainErr = e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                brainErr = e
            }
            // 1.25.0 bug 4: orchestrator failed or timed out -> try the earlier direct chat path once.
            try {
                return legacyDirectChat(messages, tools, liveTimeout.coerceAtLeast(8000L))
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                try {
                    withContext(Dispatchers.IO) {
                        com.yasin.assistant.data.ErrorLog.add(getApplication(), "model", "live timeout ${liveTimeout / 1000}s")
                    }
                } catch (x: Exception) {}
                throw StepTimeoutException("model")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                try {
                    withContext(Dispatchers.IO) {
                        com.yasin.assistant.data.ErrorLog.add(
                            getApplication(), "model",
                            "live brain+legacy failed: " + com.yasin.assistant.util.ModelErrors.short(brainErr ?: e) + " | " + com.yasin.assistant.util.ModelErrors.short(e)
                        )
                    }
                } catch (x: Exception) {}
                throw ModelCallException(com.yasin.assistant.util.ModelErrors.describe(brainErr ?: e, e), e)
            }
        }
        val timeoutMs = com.yasin.assistant.util.FlowPolicy.timeoutMs("model")
        suspend fun once(): LlmClient.Reply = withContext(Dispatchers.IO) {
            withTimeout(timeoutMs) { brainChat(messages, tools, live, onDelta, forceSingle) }
        }
        suspend fun onTimeout(e: Throwable): Nothing {
            try {
                withContext(Dispatchers.IO) {
                    com.yasin.assistant.data.ErrorLog.add(getApplication(), "model", "timeout ${timeoutMs / 1000}s")
                }
            } catch (x: Exception) {}
            throw StepTimeoutException("model")
        }
        try {
            return once()
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            onTimeout(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val bn = effectiveLang() == "bn"
            ui { statusLine = friendlyProblem(bn) }
            delay(600)
            var second: Throwable? = null
            try {
                return once()
            } catch (e2: kotlinx.coroutines.TimeoutCancellationException) {
                onTimeout(e2)
            } catch (e2: CancellationException) {
                throw e2
            } catch (e2: Exception) {
                second = e2
            }
            // 1.25.0 bug 4: both orchestrator tries failed -> earlier direct chat path (AiRouter).
            try {
                return legacyDirectChat(messages, tools, timeoutMs)
            } catch (e3: kotlinx.coroutines.TimeoutCancellationException) {
                onTimeout(e3)
            } catch (e3: CancellationException) {
                throw e3
            } catch (e3: Exception) {
                try {
                    withContext(Dispatchers.IO) {
                        com.yasin.assistant.data.ErrorLog.add(
                            getApplication(), "model",
                            "brain+legacy failed: " + com.yasin.assistant.util.ModelErrors.short(second ?: e) + " | " + com.yasin.assistant.util.ModelErrors.short(e3)
                        )
                    }
                } catch (x: Exception) {}
                throw ModelCallException(com.yasin.assistant.util.ModelErrors.describe(second ?: e, e3), e3)
            }
        }
    }

    // 1.18: resume the saved task after a process kill (called from MainActivity resume intent or app start).
    fun resumeInterruptedTask() {
        if (busy) return
        val app = getApplication<Application>()
        val saved = com.yasin.assistant.service.TaskForegroundService.interruptedTask(app) ?: return
        com.yasin.assistant.service.TaskForegroundService.clearInterrupted(app)
        val bn = effectiveLang() == "bn"
        messages.add(UiMessage("status", if (bn) "থেমে যাওয়া কাজটা আবার শুরু করছি…" else "Resuming the interrupted task…"))
        saveChat()
        send(saved)
    }

    // 1.18: real catch-up for work missed while the phone was off. Writes "missed" rows with real times.
    private suspend fun processMissedWork() {
        val app = getApplication<Application>()
        val now = System.currentTimeMillis()
        val store = com.yasin.assistant.data.automation.WorkflowStore(app)
        try {
            val due = com.yasin.assistant.util.MissedSchedule.dueReminders(com.yasin.assistant.data.ReminderLog.load(app), now)
            val fmt = java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.US)
            for (r in due) {
                com.yasin.assistant.data.ReminderLog.remove(app, r.id)
                com.yasin.assistant.service.ReminderReceiver.show(app, "মিস হওয়া রিমাইন্ডার (" + fmt.format(java.util.Date(r.at)) + ")\n" + r.message, r.id)
                store.addRun(
                    com.yasin.assistant.data.automation.WorkflowRun(
                        id = java.util.UUID.randomUUID().toString().take(8),
                        workflowId = "reminder_${r.id}", name = "রিমাইন্ডার: " + r.message.take(40),
                        at = r.at, status = "missed",
                        reason = "ফোন বন্ধ/বন্ধ থাকার সময় মিস হয়েছে (আসল সময় " + fmt.format(java.util.Date(r.at)) + "), অ্যাপ খোলার পর এখনই দেখানো হলো"
                    )
                )
            }
        } catch (e: Exception) {}
        try {
            val list = store.load().filter { it.enabled && it.triggerType == "scheduled" }
                .map { com.yasin.assistant.util.MissedSchedule.Scheduled(it.id, it.name, it.intervalMinutes, store.lastRunAt(it.id)) }
            val missed = com.yasin.assistant.util.MissedSchedule.missedWorkflows(list, now)
            for ((id, expectedAt) in missed) {
                val wf = store.get(id) ?: continue
                store.setLastRun(id, now)
                store.addRun(
                    com.yasin.assistant.data.automation.WorkflowRun(
                        id = java.util.UUID.randomUUID().toString().take(8), workflowId = id, name = wf.name,
                        at = expectedAt, status = "missed",
                        reason = "ফোন বন্ধ থাকার সময় সময়সূচি মিস হয়েছে — এখন চালানো হচ্ছে"
                    )
                )
                com.yasin.assistant.data.automation.AutomationScheduler.runNow(app, id)
            }
        } catch (e: Exception) {}
    }

    /** Near-sounding words that the microphone often gets wrong are mapped to the real command. */
    private fun fixMisheard(input: String): String {
        var t = input
        val fixes = listOf(
            Regex("\\ball\\s+is\\s+angular\\b", RegexOption.IGNORE_CASE) to "all agents",
            Regex("\\ball\\s+is\\s+agent\\b", RegexOption.IGNORE_CASE) to "all agents",
            Regex("\\bangular\\s+active\\b", RegexOption.IGNORE_CASE) to "agents active",
            Regex("\\ball\\s+agent\\s+active\\b", RegexOption.IGNORE_CASE) to "all agents active",
            Regex("\\bagents?\\s+der\\b", RegexOption.IGNORE_CASE) to "agents er",
            Regex("\\buodate\\b", RegexOption.IGNORE_CASE) to "update",
            Regex("\\bwhats\\s+up\\b", RegexOption.IGNORE_CASE) to "WhatsApp",
            Regex("\\bhwats\\s*app\\b", RegexOption.IGNORE_CASE) to "WhatsApp",
            Regex("\\btik\\s*tok\\b", RegexOption.IGNORE_CASE) to "TikTok",
            Regex("\\binsta\\s*gram\\b", RegexOption.IGNORE_CASE) to "Instagram",
            Regex("\\btele\\s*gram\\b", RegexOption.IGNORE_CASE) to "Telegram",
            Regex("\\bmessanger\\b", RegexOption.IGNORE_CASE) to "Messenger",
            Regex("\\blink\\s*din\\b", RegexOption.IGNORE_CASE) to "LinkedIn"
        )
        for ((r, rep) in fixes) t = r.replace(t, rep)
        return t
    }

    // 1.21.1: the old "explicit send" bypass is gone. Every send always asks on the approval card.

    /** Tracks mood: praise for another AI makes AETHER jealous and sulky, then she softens by herself. */
    private fun updateMood(text: String) {
        val t = text.lowercase()
        val otherAi = listOf("lia", "লিয়া", "chatgpt", "জিপিটি", "gemini", "জেমিনি", "claude", "ক্লড", "grok", "গ্রক", "deepseek")
        val praise = listOf("best", "ভালো", "good", "সেরা", "স্মার্ট", "smart", "love", "ভালোবাসি", "like", "পছন্দ", "amazing", "দারুণ", "সুন্দর", "cute")
        val mentions = otherAi.any { t.contains(it) }
        val praises = praise.any { t.contains(it) }
        if (mentions && praises) {
            mood = "jealous"
            moodUntil = System.currentTimeMillis() + 6 * 60_000L
        } else if (mood == "jealous" && System.currentTimeMillis() > moodUntil) {
            mood = "normal"
        }
    }

    private fun moodInstruction(): String {
        if (mood != "jealous" || System.currentTimeMillis() > moodUntil) {
            if (mood == "jealous") mood = "normal"
            return ""
        }
        return "MOOD RIGHT NOW: you are a little jealous and sulky (nyakami) because Yasin just praised another AI (like Lia or ChatGPT). " +
            "Answer a bit shorter, with soft sulking, playful teasing and a gentle jealous line in Bangla, like a real person who cares. " +
            "Do not be rude, do not refuse the task, and soften by yourself after a few replies. Show this mood in chat and in voice."
    }

    fun send(text: String) {
        var t = fixMisheard(text.trim())
        if (t.isEmpty()) return
        if (busy || videoBusy) {
            // One queue: the new command waits and runs right after the current task.
            if (taskQueue.size < 5) taskQueue.addLast(t)
            return
        }
        if (handleGenderCommand(t)) return
        if (handleAgentsCommand(t)) return
        if (!hasKey) {
            messages.add(UiMessage("status", Texts.get(effectiveLang()).noKey))
            return
        }
        updateMood(t)
        // 1.19.7: no approval bypass phrase; every outbound action asks on the approval card.
        autoSendTurn = false
        // 1.20.6: a new request clears the Stop flag (an old stopped run never resumes by itself).
        com.yasin.assistant.util.RunControl.begin()
        synchronized(verifiedThisTurn) { verifiedThisTurn.clear() }
        lastToolFailure = null
        toolRanThisTurn = false
        turnRouteHint = ""
        lastTurnError = ""
        messages.add(UiMessage("user", t))
        saveChat()
        // 1.18: save the command and start the foreground task service so a kill can be survived.
        try { com.yasin.assistant.service.TaskForegroundService.saveTask(getApplication(), t) } catch (e: Exception) {}
        // 1.19.4: "kon tool ki hocche" / "what is wrong" -> real failing step + real reason, no guessing.
        val wrong = whatWrongReplyIfAsked(t)
        if (wrong != null) {
            apiPut(JSONObject().put("role", "user").put("content", t))
            apiPut(JSONObject().put("role", "assistant").put("content", wrong))
            startLocalJob { wrong }
            return
        }
        // 1.20.1: a complaint or capability question about AETHER's own work is chat, never a task.
        // Answer honestly with the real reason; never search a chat for words like "pathate parco nh".
        val complaint = complaintReplyIfAsked(t)
        if (complaint != null) {
            apiPut(JSONObject().put("role", "user").put("content", t))
            apiPut(JSONObject().put("role", "assistant").put("content", complaint))
            startLocalJob { complaint }
            return
        }
        // 1.20.6: offline command engine BEFORE the model (no internet, no API key needed).
        // Clear message/call/play tasks and self-scan keep the existing deterministic route.
        val clearTasks = if (isSelfScan(t)) emptyList() else IntentRouter.classify(t)
        // 1.25.0 bug 3: "WhatsApp e Badsha M ke msg dao" (no message body) must NOT end with the
        // "কী লিখব?" question. AETHER writes a short message herself and shows the approval card.
        // The follow-up "tomar iccha nijer intelligence use koro" reuses the saved target.
        val composeTask = clearTasks.firstOrNull { it.kind == IntentRouter.Kind.SEND && it.message.isBlank() && it.target.isNotBlank() }
        val chooseForMe = com.yasin.assistant.core.OfflineCommands.wantsAssistantToWrite(t)
        var composeHint = ""
        if (composeTask != null) {
            pendingComposeApp = composeTask.app
            pendingComposeTarget = composeTask.target
            composeHint = composeMessageHint(pendingComposeApp, pendingComposeTarget)
        } else if (chooseForMe && pendingComposeTarget.isNotBlank()) {
            composeHint = composeMessageHint(pendingComposeApp, pendingComposeTarget)
            pendingComposeApp = ""
            pendingComposeTarget = ""
        } else {
            pendingComposeApp = ""
            pendingComposeTarget = ""
        }
        if (composeHint.isNotBlank()) {
            turnRouteHint = composeHint
            apiPut(JSONObject().put("role", "user").put("content", t))
            val plan = com.yasin.assistant.orchestrator.AgentPlanner.plan(t)
            startJob(agent = null, notifyTelegram = false, plan = plan)
            return
        }
        if (isSelfScan(t) || clearTasks.any { !it.needsLlm }) {
            if (routeLocal(t)) return
        } else {
            val offline = com.yasin.assistant.core.OfflineCommands.parse(t)
            if (offline != null) {
                apiPut(JSONObject().put("role", "user").put("content", t))
                startLocalJob {
                    val ofx = com.yasin.assistant.tools.OfflineExecutor(getApplication(), executor) { _, summary ->
                        askConfirm("offline_command", summary) != null
                    }
                    val reply = ofx.run(offline)
                    apiPut(JSONObject().put("role", "assistant").put("content", reply))
                    reply
                }
                return
            }
            // 1.20.9: YouTube comment/like/subscribe commands keep Yasin's exact title words and do
            // not depend on the model inventing a video name. Wrong/generic commands still use the model.
            val ytAsk = com.yasin.assistant.util.YouTubeGuard.parseAsk(t)
            if (ytAsk != null) {
                apiPut(JSONObject().put("role", "user").put("content", t))
                startLocalJob {
                    val args = JSONObject().put("action", "youtube").put("query", ytAsk.query)
                        .put("options", ytAsk.options).put("text", ytAsk.text).put("seconds", 10)
                    val r = runTool("phone_control", args)
                    val reply = youtubeAskReply(effectiveLang() == "bn", ytAsk, r)
                    apiPut(JSONObject().put("role", "assistant").put("content", reply))
                    reply
                }
                return
            }
            // 1.16: deterministic local route (also sets the route hint when the model is needed).
            if (routeLocal(t)) return
        }
        apiPut(JSONObject().put("role", "user").put("content", t))
        // 1.24.0 central orchestrator: plan the request (who does what, how many steps).
        // A multi-step plan runs one core agent per step; a single step keeps the normal fast path.
        val plan = com.yasin.assistant.orchestrator.AgentPlanner.plan(t)
        startJob(agent = null, notifyTelegram = false, plan = plan)
    }

    /** 1.25.0 bug 3: strict hint so the model writes the message itself instead of asking back. */
    private fun composeMessageHint(app: String, target: String): String {
        val a = app.ifBlank { "WhatsApp" }
        return "Yasin asked to send a message to $target in $a, but did not give the words (or he told you to use your own intelligence). " +
            "Write a short, natural, friendly Bangla message yourself (1-2 sentences) and call universal_message with app=\"$a\", target=\"$target\", message=<your own text> (or phone_control action send_message). " +
            "NEVER ask him what to write. NEVER say this tool is not enabled in any account or settings; there is no such switch. " +
            "The app shows him the approval card with your text before sending; after the tool result, report the real verified result. Never claim it was sent unless the tool result says verified."
    }

    /**
     * 1.20.1: honest reply to a complaint or capability question ("to msg to pathate parco nh").
     * It names the real last failure when one exists, otherwise the real current limit.
     */
    private fun complaintReplyIfAsked(t: String): String? {
        if (!com.yasin.assistant.util.IntentRouter.isComplaint(t)) return null
        if (isSelfScan(t)) return null
        // A sentence with a clear real command like "Rahim ke call dao" is not a complaint.
        val clearTasks = com.yasin.assistant.util.IntentRouter.classify(t)
        if (clearTasks.isNotEmpty()) return null
        val bn = effectiveLang() == "bn"
        val f = lastToolFailure
        if (f != null) {
            val head = if (bn) "এই কাজটা এখনো পুরোপুরি পারি না।\n" else "This task is not fully possible for me yet.\n"
            return head + com.yasin.assistant.core.ExcuseGuard.report(f)
        }
        return if (bn)
            "এই কাজটা এখনো পুরোপুরি পারি না।\nকারণ: ফোনের সব অ্যাপে পুরনো লেখা মুছে নতুন লেখা বসানো আর সঠিক চ্যাট/গান খুঁজে বের করা এখনো সবসময় নির্ভরযোগ্য নয়। আমি বুঝে না পাঠিয়ে সত্যিটা বলছি।"
        else
            "I cannot do this fully yet.\nReason: clearing old text, typing new text and finding the right chat or song inside every phone app is not yet reliable. I will not pretend it was done."
    }

    /** 1.16: "nijeke scan kor" and friends. */
    private fun isSelfScan(t: String): Boolean {
        val l = t.lowercase()
        return l.contains("nijeke scan") || l.contains(" নিজেকে স্ক্যান") || l.contains("নিজেকে স্ক্যান") ||
            l.contains("self scan") || l.contains("selfscan") || l.contains("self check") || l.contains("selfcheck") ||
            l.contains("নিজের ফোন স্ক্যান") || l.contains("নিজেকে চেক") || l.contains("নিজের সিস্টেম") ||
            l.contains("apanake scan") || l.contains("নিজেকে পরীক্ষা") || l.contains("নিজের অবস্থা দেখ")
    }

    /**
     * 1.16: runs a clear local command without the model (so it cannot turn into a call or type the
     * user's own words). When the message body is missing, sets a strict route hint for the model.
     */
    private fun routeLocal(t: String): Boolean {
        val scan = isSelfScan(t)
        val tasks = if (scan) emptyList() else IntentRouter.classify(t)
        val clearTasks = tasks.isNotEmpty() && tasks.none { it.needsLlm }
        if (!scan && !clearTasks) {
            if (tasks.isNotEmpty()) turnRouteHint = routeHintFor(tasks)
            return false
        }
        apiPut(JSONObject().put("role", "user").put("content", t))
        startLocalJob {
            val reply = if (scan) runSelfScanReply() else runRoutedTasks(tasks)
            apiPut(JSONObject().put("role", "assistant").put("content", reply))
            reply
        }
        return true
    }

    private fun routeHintFor(tasks: List<IntentRouter.Task>): String {
        val sb = StringBuilder()
        for (task in tasks) {
            when (task.kind) {
                IntentRouter.Kind.SEND -> sb.append(
                    "MESSAGE task to ${task.target.ifBlank { "the contact the user named" }}" +
                        (if (task.app.isNotBlank()) " in ${task.app}" else "") +
                        ". Use ONLY phone_control action send_message (or universal_message). NEVER use make_call, call, or the phone dialer. " +
                        "Type ONLY the message body; never type the user's command words or angry remarks (like 'ami tore bolci eita'). " +
                        "If the body is not in the command, use the last text the user gave for the message; if there is none, say in one short Bangla line that the message text was not clear. "
                )
                IntentRouter.Kind.CALL -> sb.append(
                    "CALL task to ${task.target.ifBlank { "the contact the user named" }}" +
                        (if (task.app.isNotBlank()) " in ${task.app}" else "") +
                        ". Use ONLY phone_control action call (app, target) or make_call. NEVER open a message box and type anything. "
                )
                IntentRouter.Kind.PLAY -> sb.append(
                    "PLAY task on YouTube for: ${task.target.ifBlank { "the song the user last named or a song that fits the mood" }}. " +
                        "You MUST call phone_control action youtube with query = the song title (no command words) before answering. " +
                        "Say it is playing ONLY if the tool says YouTube ALL DONE. If the tool says FAILED at a step, the reply MUST show the failing tool and step, the exact English error from the tool result, and one short Bangla line. Never invent a reason. Never say it plays without the tool result. "
                )
            }
        }
        return sb.toString().trim()
    }

    /** 1.16: run a local command on the IO thread, then show and speak the Bangla reply. */
    private fun startLocalJob(work: suspend () -> String) {
        busy = true
        blockerKind = ""
        com.yasin.assistant.service.TaskForegroundService.start(getApplication())
        job = scope.launch(Dispatchers.IO) {
            try {
                val reply = work()
                // 1.20.6: after Stop, do not add/speak a second "stopped" bubble for the cancelled work.
                if (reply.isNotBlank() && !com.yasin.assistant.util.RunControl.isStopped()) withContext(Dispatchers.Main) {
                    messages.add(UiMessage("assistant", reply))
                    saveChat()
                    speakReply(reply, "reply")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    val msg = com.yasin.assistant.core.ExcuseGuard.report(
                        com.yasin.assistant.core.ExcuseGuard.Failure("app", "local_task", (e.message ?: e.javaClass.simpleName).take(200))
                    )
                    messages.add(UiMessage("assistant", msg))
                    saveChat()
                }
            } finally {
                try { EdgeGlowService.hide(getApplication()) } catch (e: Exception) {}
                try { com.yasin.assistant.service.TaskForegroundService.stop(getApplication()) } catch (e: Exception) {}
                try { com.yasin.assistant.service.TaskForegroundService.clearTask(getApplication()) } catch (e: Exception) {}
                withContext(Dispatchers.Main) { busy = false; statusLine = "" }
                runNextQueued()
            }
        }
    }

    /** 1.16 self-diagnosis reply: real facts, plus a real voice fix attempt when the voice failed last time. */
    private suspend fun runSelfScanReply(): String {
        val bn = effectiveLang() == "bn"
        ui { statusLine = if (bn) "নিজেকে স্ক্যান করছি…" else "Scanning…" }
        val app = getApplication<Application>()
        if (edgeGlow && Settings.canDrawOverlays(app)) EdgeGlowService.show(app)
        var scan = try {
            executor.selfDiagnosis()
        } catch (e: Exception) {
            if (bn) "সমস্যা এখানে: স্ক্যানটা চলার সময় একটা সমস্যা হয়েছে। আবার চেষ্টা করছি।" else "Problem found: the scan hit an error. Please try again."
        }
        if (scan.contains("অ্যাক্সেসিবিলিটি সেটিংস স্ক্রিন খুলে দিচ্ছি")) {
            ui { try { app.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
        }
        if (scan.contains("ভয়েস: ব্যর্থ")) {
            val fix = try { voiceFixInternal() } catch (e: Exception) { emptyList() }
            if (fix.isNotEmpty()) scan = scan.replace(" ভয়েস এখনই নিজে থেকে আবার চালানোর চেষ্টা করছি।", "\nভয়েস ঠিক করার ফল: " + fix.last())
        }
        ui { statusLine = "" }
        return scan
    }

    /** 1.16: run clear message/call tasks in the order spoken, with a verified Bangla result each. */
    private suspend fun runRoutedTasks(tasks: List<IntentRouter.Task>): String {
        val bn = effectiveLang() == "bn"
        val app = getApplication<Application>()
        if (edgeGlow && Settings.canDrawOverlays(app)) EdgeGlowService.show(app)
        val out = ArrayList<String>()
        for (task in tasks) {
            when (task.kind) {
                IntentRouter.Kind.SEND -> {
                    val appName = task.app.ifBlank { "WhatsApp" }
                    ui { statusLine = if (bn) "মেসেজ পাঠাচ্ছি…" else "Sending…" }
                    val r = executor.routedSend(appName, task.target, task.message)
                    out.add(sendReply(bn, appName, task.target, r))
                }
                IntentRouter.Kind.CALL -> {
                    ui { statusLine = if (bn) "কল করছি…" else "Calling…" }
                    val r = if (task.app.isNotBlank()) executor.routedCall(task.app, task.target)
                    else executor.execute("make_call", JSONObject().put("number", "").put("name", task.target))
                    out.add(callReply(bn, task.app, task.target, r))
                }
                IntentRouter.Kind.PLAY -> {
                    ui { statusLine = if (bn) "ইউটিউবে গান চালাচ্ছি…" else "Playing on YouTube…" }
                    val r = executor.execute(
                        "phone_control",
                        JSONObject().put("action", "youtube").put("query", task.target).put("options", "").put("seconds", 10)
                    )
                    out.add(playReply(bn, task.target, r))
                }
            }
        }
        ui { statusLine = "" }
        return out.joinToString("\n")
    }

    /** 1.19.4: failed send -> tool + step, real English error from the tool result, one short Bangla line. */
    private fun sendReply(bn: Boolean, app: String, target: String, r: String): String {
        // 1.21.1: only a real verified bubble/tick result counts; a failure or old "message sent" line never does.
        val isFail = r.startsWith("Error", true) || r.startsWith("NOT CONFIRMED", true) || r.startsWith("The user cancelled", true)
        val verified = !isFail && (r.contains("(verified", true) || r.startsWith("Message sent", true))
        if (verified) {
            return if (bn) "$target-কে $app-এ মেসেজ পাঠিয়ে দিয়েছি (যাচাই করা হয়েছে)।"
            else "Sent the $app message to $target (verified)."
        }
        val fail = com.yasin.assistant.core.ExcuseGuard.parseFailure("universal_message", r)
            ?: com.yasin.assistant.core.ExcuseGuard.Failure("universal_message", "verify_send", r.replace(Regex("\\s+"), " ").trim().take(300))
        val head = if (bn) "$target-কে $app-এ মেসেজ পাঠানো হয়নি।\n" else "The $app message to $target was not sent.\n"
        return head + com.yasin.assistant.core.ExcuseGuard.report(fail)
    }

    /** 1.20.9: reply for a YouTube comment/like/subscribe command. Only a verified result counts. */
    private fun youtubeAskReply(bn: Boolean, ask: com.yasin.assistant.util.YouTubeGuard.Ask, r: String): String {
        val steps = ask.options.split(",").filter { it.isNotBlank() }
        val stepsBn = steps.joinToString(", ") {
            when (it) {
                "comment" -> "কমেন্ট"
                "like" -> "লাইক"
                "subscribe" -> "সাবস্ক্রাইব"
                else -> it
            }
        }
        val ok = r.contains("YouTube ALL DONE", true) && !r.contains("FAILED at", true)
        if (ok) return if (bn) "ইউটিউবে \"${ask.query}\" ভিডিওতে $stepsBn করা হয়েছে (যাচাই করা হয়েছে)।"
        else "Done on the YouTube video \"${ask.query}\": $stepsBn (verified)."
        val fail = com.yasin.assistant.core.ExcuseGuard.parseFailure("phone_control", r)
            ?: com.yasin.assistant.core.ExcuseGuard.Failure("phone_control", "youtube", r.replace(Regex("\\s+"), " ").trim().take(300))
        val head = if (bn) "ইউটিউবে \"${ask.query}\" ভিডিওতে $stepsBn করা হয়নি।\n"
        else "The YouTube steps ($stepsBn) on \"${ask.query}\" were not done.\n"
        return head + com.yasin.assistant.core.ExcuseGuard.report(fail)
    }

    /** 1.19.4: failed play -> tool + step, real English error from the tool result, one short Bangla line. */
    private fun playReply(bn: Boolean, title: String, r: String): String {
        val played = r.contains("play: done (verified", true) || r.contains("YouTube ALL DONE", true)
        if (played && !r.contains("FAILED at", true)) {
            return if (bn) "ইউটিউবে \"$title\" চালিয়ে দিয়েছি (যাচাই করা হয়েছে: Pause বাটন দেখা যাচ্ছে)।"
            else "Playing \"$title\" on YouTube (verified: the Pause control is visible)."
        }
        val fail = com.yasin.assistant.core.ExcuseGuard.parseFailure("phone_control", r)
            ?: com.yasin.assistant.core.ExcuseGuard.Failure("phone_control", "play", r.replace(Regex("\\s+"), " ").trim().take(300))
        val head = if (bn) "\"$title\" চালানো হয়নি।\n" else "\"$title\" was not played.\n"
        return head + com.yasin.assistant.core.ExcuseGuard.report(fail)
    }

    /** 1.19.4: "kon tool ki hocche" / "what is wrong" -> the real failing step and real reason, from recorded facts. */
    private fun isWhatWrongCommand(t: String): Boolean {
        val l = t.lowercase()
        return l.contains("kon tool") || l.contains("কোন টুল") || l.contains("ki hocche") || l.contains("ki hoise") ||
            l.contains("কি হচ্ছে") || l.contains("কী হচ্ছে") || l.contains("ki somossa") || l.contains("কি সমস্যা") ||
            l.contains("কী সমস্যা") || l.contains("what is wrong") || l.contains("what went wrong") || l.contains("what's wrong")
    }

    private fun whatWrongReplyIfAsked(t: String): String? {
        if (!isWhatWrongCommand(t)) return null
        val f = lastToolFailure
        if (f != null) return com.yasin.assistant.core.ExcuseGuard.report(f)
        val v = lastVoiceFailure
        if (v.error.isNotBlank() && v.error != "no_key") {
            val detail = describeAttempts(v).ifBlank { describeOutcome(v) }
            return com.yasin.assistant.core.ExcuseGuard.report(
                com.yasin.assistant.core.ExcuseGuard.Failure("voice", v.engine.ifBlank { "voice" }, detail)
            )
        }
        return null
    }

    /** 1.17 + 1.19.4: strip markdown, block unverified success claims and invented excuses before a reply reaches the chat. */
    private fun finalReplyText(text: String): String {
        val clean = com.yasin.assistant.util.Markdown.strip(text).trim()
        val verified = synchronized(verifiedThisTurn) { verifiedThisTurn.toSet() }
        val claimsSafe = com.yasin.assistant.core.Claims.guard(clean, verified, effectiveLang() == "bn")
        return com.yasin.assistant.core.ExcuseGuard.guard(claimsSafe, lastToolFailure, verified, toolRanThisTurn)
    }

    private fun callReply(bn: Boolean, app: String, target: String, r: String): String {
        // 1.16.1: only a verified call screen (Calling/Ringing) counts as a started call.
        val ok = r.contains("Call started", true) || r.startsWith("Calling", true)
        if (ok) {
            val where = if (app.isNotBlank()) "$app-এ " else ""
            return if (bn) "$target-কে ${where}কল করা হয়েছে (যাচাই করা হয়েছে)।"
            else "Calling $target${if (app.isNotBlank()) " on $app" else ""} (verified)."
        }
        if (r.contains("Call opened", true)) {
            return if (bn) "$target-এর নাম্বার ফোনের ডায়ালারে খুলে দিয়েছি, কিন্তু কল চালু হয়েছে যাচাই করা যায়নি।"
            else "Opened $target's number in the phone dialer, but the started call could not be verified."
        }
        val reason = when {
            r.contains("call button was not found", true) -> "কলের বাটন পাওয়া যায়নি"
            r.contains("no chat named", true) || r.contains("not found", true) -> "এই নামে চ্যাট পাওয়া যায়নি"
            r.contains("accessibility", true) -> "ফোন নিয়ন্ত্রণ এখন চালু নেই"
            r.contains("permission", true) -> "কল করার অনুমতি নেই"
            else -> "কল চালু হয়নি"
        }
        return if (bn) "$target-কে কল করা যায়নি। কারণ: $reason।"
        else "Could not call $target: $reason."
    }

    /** Run the next waiting chat command, if any. */
    private fun runNextQueued() {
        // 1.20.6: after Stop, nothing starts by itself.
        if (com.yasin.assistant.util.RunControl.isStopped()) {
            taskQueue.clear()
            return
        }
        val next = taskQueue.removeFirstOrNull() ?: return
        mainHandler.post {
            if (busy || videoBusy) {
                taskQueue.addFirst(next)
                return@post
            }
            send(next)
        }
    }

    /** "all agents active" / "all agents off": switches every agent on or off locally, with a short reply. */
    private fun handleAgentsCommand(text: String): Boolean {
        val low = text.lowercase()
        val allOn = (low.contains("all agents") && (low.contains("active") || low.contains("on") || low.contains("enable") || low.contains("চালু"))) ||
            low.contains("সব এজেন্ট চালু") || low.contains("সবাই এজেন্ট চালু")
        val allOff = (low.contains("all agents") && (low.contains("off") || low.contains("disable") || low.contains("বন্ধ"))) ||
            low.contains("সব এজেন্ট বন্ধ")
        if (!allOn && !allOff) return false
        try {
            val list = agentStore.load().map { it.copy(enabled = allOn) }
            agentStore.save(list)
            reloadAgents()
            applySchedules()
            val bn = effectiveLang() == "bn"
            val line = if (allOn) {
                if (bn) "সব এজেন্ট চালু করেছি। এখন যেগুলোর সময়সূচি আছে সেগুলো নিজে থেকেই চলবে।" else "All agents are on now. Scheduled ones will run by themselves."
            } else {
                if (bn) "সব এজেন্ট বন্ধ করেছি। সময়সূচি আর অটো-রিপ্লাই এখন চলবে না।" else "All agents are off now. Schedules and auto-reply will not run."
            }
            messages.add(UiMessage("assistant", line))
            saveChat()
            speakReply(line, "reply")
        } catch (e: Exception) {
            val bn = effectiveLang() == "bn"
            messages.add(UiMessage("status", if (bn) "এজেন্টের অবস্থা বদলানো গেল না। আবার চেষ্টা করুন।" else "Could not change the agents right now. Please try again."))
        }
        return true
    }

    private fun startJob(agent: Agent?, notifyTelegram: Boolean, plan: com.yasin.assistant.orchestrator.AgentPlan? = null) {
        busy = true
        blockerKind = ""
        com.yasin.assistant.service.TaskForegroundService.start(getApplication())
        executor.currentAgentId = agent?.id
        job = scope.launch(Dispatchers.IO) {
            try {
                if (agent == null && plan != null && plan.multi) {
                    // 1.24.0 central planner: several steps, one core agent per step.
                    withContext(Dispatchers.Main) { try { planSummary = plan.sequence } catch (e: Exception) {} }
                    runPlan(plan, notifyTelegram)
                } else {
                    // Single step: JARVIS / AETHER herself (agent == null), or the planned core agent.
                    val stepAgent: Agent? = when {
                        agent != null -> agent
                        plan != null && plan.steps.size == 1 &&
                            plan.steps[0].agent != com.yasin.assistant.orchestrator.CoreAgent.JARVIS -> agentForRole(plan.steps[0].agent)
                        else -> null
                    }
                    executor.currentAgentId = stepAgent?.id
                    val st = plan?.steps?.firstOrNull()
                    val core = stepAgent?.let { com.yasin.assistant.orchestrator.CoreAgent.byId(it.id) }
                    val roleId = core?.id ?: stepAgent?.id ?: st?.agent?.id ?: "jarvis"
                    val roleName = core?.label ?: stepAgent?.name ?: st?.agent?.label ?: "JARVIS"
                    if (plan != null) withContext(Dispatchers.Main) { try { planSummary = plan.sequence } catch (e: Exception) {} }
                    val extra = if (plan != null && st != null) stepInstruction(plan, 0, "") else ""
                    lastTurnError = ""
                    val actId = activityStart(roleId, roleName, (plan?.request ?: recentUserText()).take(200))
                    val reply = runAgent(stepAgent, notifyTelegram, extraInstruction = extra)
                    activityFinish(actId, reply)
                }
            } finally {
                executor.currentAgentId = null
                // One control session: the side glow stays on for the whole task and turns off once here.
                try { EdgeGlowService.hide(getApplication()) } catch (e: Exception) {}
                try { com.yasin.assistant.service.TaskForegroundService.stop(getApplication()) } catch (e: Exception) {}
                try { com.yasin.assistant.service.TaskForegroundService.clearTask(getApplication()) } catch (e: Exception) {}
                // 1.19: save every agent task in Room so its history comes back after a restart.
                if (agent != null) {
                    try {
                        val sum = messages.lastOrNull { it.role == "assistant" }?.text?.take(300) ?: "Agent run"
                        historyRepo.addAgentTask(agent.id, agent.name, sum)
                        val tasks = historyRepo.agentTasks()
                        withContext(Dispatchers.Main) { agentTasks = tasks }
                    } catch (e: Exception) {}
                }
                withContext(Dispatchers.Main) {
                    busy = false
                    statusLine = ""
                }
                runNextQueued()
            }
        }
    }

    /** Text of the newest user message in the running request (for the activity monitor). */
    private fun recentUserText(): String = synchronized(apiMessages) {
        for (i in apiMessages.length() - 1 downTo 0) {
            val o = apiMessages.optJSONObject(i) ?: continue
            if (o.optString("role") == "user") {
                val c = o.optString("content").take(200)
                if (c.isNotBlank()) return@synchronized c
            }
        }
        "chat request"
    }

    /**
     * 1.24.0: run a multi-step plan. Every step uses the same model loop, the same tools and the same
     * approval card (askConfirm inside runTool); Stop is checked between and inside steps. Each step is
     * verified honestly (AgentVerifier) and logged in the activity monitor. One combined reply is shown
     * and spoken at the end; a step that did not finish is named as not finished.
     */
    private suspend fun runPlan(plan: com.yasin.assistant.orchestrator.AgentPlan, notifyTelegram: Boolean) {
        val bn = effectiveLang() == "bn"
        lastTurnError = ""
        val results = ArrayList<Pair<com.yasin.assistant.orchestrator.PlanStep, String?>>()
        for ((i, step) in plan.steps.withIndex()) {
            currentCoroutineContext().ensureActive()
            if (com.yasin.assistant.util.RunControl.isStopped()) break
            val role = step.agent
            val ag = agentForRole(role)
            executor.currentAgentId = ag.id
            synchronized(verifiedThisTurn) { verifiedThisTurn.clear() }
            lastToolFailure = null
            toolRanThisTurn = false
            val prev = results.mapNotNull { (s, r) ->
                r?.takeIf { it.isNotBlank() }?.let { "${s.agent.label}: ${it.take(900)}" }
            }.joinToString("\n")
            if (i > 0) {
                apiPut(
                    JSONObject().put("role", "user")
                        .put("content", "ORCHESTRATOR next step for the same request. Do only this step: ${step.task.take(400)}")
                )
            }
            val actId = activityStart(role.id, role.label, step.task.take(200))
            val extra = stepInstruction(plan, i, prev)
            val reply = try {
                runAgent(ag, notifyTelegram = false, extraInstruction = extra, showFinal = false, speakFinal = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            activityFinish(actId, reply)
            results.add(step to reply)
            if (com.yasin.assistant.util.RunControl.isStopped()) break
        }
        executor.currentAgentId = null
        if (com.yasin.assistant.util.RunControl.isStopped()) return
        if (results.none { !it.second.isNullOrBlank() }) {
            // 1.25.0 bug 4: show the real Bangla cause of the failed model call, not a generic line.
            val msg = if (lastTurnError.isNotBlank()) lastTurnError else friendlyProblemFinal(bn)
            ui {
                messages.add(UiMessage("assistant", msg))
                saveChat()
            }
            if (notifyTelegram) sendTelegram(msg)
            return
        }
        val sb = StringBuilder()
        for ((step, r) in results) {
            if (!r.isNullOrBlank()) sb.append(step.agent.label).append(": ").append(r.trim()).append("\n\n")
            else sb.append(step.agent.label).append(": ").append(if (bn) "এই ধাপটি শেষ হয়নি।" else "this step did not finish.").append("\n\n")
        }
        val final = com.yasin.assistant.util.Markdown.strip(sb.toString().trim())
        ui {
            messages.add(UiMessage("assistant", final))
            saveChat()
            speakReply(final, "reply")
        }
        if (notifyTelegram) sendTelegram(final)
    }

    /** Last turns only, cut at a real user message, so long chats stay fast and cheap. */
    private fun recentHistory(max: Int = 24): List<JSONObject> = synchronized(apiMessages) {
        val n = apiMessages.length()
        val slice: List<JSONObject> = if (n <= max) {
            (0 until n).mapNotNull { apiMessages.optJSONObject(it) }
        } else {
            var start = n - max
            while (start < n && apiMessages.optJSONObject(start)?.optString("role") != "user") start++
            if (start >= n) start = n - max
            (start until n).mapNotNull { apiMessages.optJSONObject(it) }
        }
        // 1.26.0: the "?" answer showed 18,009 tokens - old tool outputs and long messages in the
        // request history. History and memory are NOT deleted; each long message is only shortened
        // in the API request (first 1500 chars + real length marker), so the prompt stays small.
        slice.map { m ->
            val content = m.optString("content", "")
            if (content.length <= 1500) m else {
                val cut = JSONObject(m.toString())
                cut.put("content", content.take(1500) + " …[trimmed for request: " + content.length + " chars total]")
                cut
            }
        }
    }

    /** Sets the confirmation card and mirrors its summary for the evening report. */
    private fun setPending(c: ConfirmRequest?) {
        pendingConfirm = c
        val app = getApplication<Application>()
        scope.launch(Dispatchers.IO) { DailyReport.setPending(app, c?.summary) }
    }

    /** The waiting overlay bubble, if one is on screen. */
    private var bubbleDeferred: CompletableDeferred<Boolean>? = null

    /** Close any waiting overlay bubble as "no" so a cancelled task never hangs. */
    private fun cancelBubble() {
        try { ConfirmBubble.dismiss() } catch (e: Exception) {}
        try { bubbleDeferred?.complete(false) } catch (e: Exception) {}
        bubbleDeferred = null
    }

    /**
     * 1.19.7: approval is one-time bound to the exact action (name + args + summary) and expires.
     * Every outbound client message needs this card; there is no bypass phrase. Returns the
     * approval grant or null when cancelled, replaced, or expired.
     */
    private suspend fun askConfirm(name: String, summary: String, argsJson: String = "{}"): com.yasin.assistant.util.ApprovalBinding.Grant? {
        val app = getApplication<Application>()
        val deferred = CompletableDeferred<Boolean>()
        val grant = com.yasin.assistant.util.ApprovalBinding.newGrant(name, argsJson, summary)
        val ttl = com.yasin.assistant.util.ApprovalBinding.TTL_MS
        if (ConfirmBubble.canShow(app)) {
            // A newer request replaces an old bubble that is still waiting.
            try { bubbleDeferred?.complete(false) } catch (e: Exception) {}
            bubbleDeferred = deferred
            val shown = withContext(Dispatchers.Main) {
                try { ConfirmBubble.show(app, name, summary) { ok -> deferred.complete(ok) } } catch (e: Exception) { false }
            }
            if (shown) {
                var mine = true
                val w0 = System.currentTimeMillis()
                val ok = try {
                    withTimeoutOrNull(ttl) { deferred.await() } ?: false
                } catch (e: CancellationException) {
                    ConfirmBubble.dismiss()
                    throw e
                } finally {
                    approvalWaitMs += (System.currentTimeMillis() - w0).coerceAtLeast(0L)
                    if (bubbleDeferred === deferred) bubbleDeferred = null else mine = false
                }
                // Only close the bubble if a newer request has not replaced it already.
                if (mine) ConfirmBubble.dismiss()
                return if (ok) grant else null
            }
            if (bubbleDeferred === deferred) bubbleDeferred = null
        }
        ui { setPending(ConfirmRequest(name, summary, JSONObject(), deferred, grant.token, grant.expiresAt, grant.actionHash)) }
        val w0 = System.currentTimeMillis()
        val ok = try {
            withTimeoutOrNull(ttl) { deferred.await() } ?: false
        } catch (e: CancellationException) {
            ui { setPending(null) }
            throw e
        } finally {
            approvalWaitMs += (System.currentTimeMillis() - w0).coerceAtLeast(0L)
        }
        ui { setPending(null) }
        return if (ok) grant else null
    }

    /**
     * 1.20.6: Stop/Cancel works for the whole run: sets the run stop flag (every step checks it),
     * cancels the job, closes the approval card/bubble, stops speech, hides the side overlay and
     * stops the task service. Nothing restarts by itself.
     */
    fun stop() {
        com.yasin.assistant.util.RunControl.stop()
        autoSendTurn = false
        taskQueue.clear()
        job?.cancel()
        job = null
        cancelBubble()
        pendingConfirm?.deferred?.complete(false)
        setPending(null)
        try { stopSpeaking() } catch (e: Exception) {}
        try { EdgeGlowService.hide(getApplication()) } catch (e: Exception) {}
        try { com.yasin.assistant.service.TaskForegroundService.stop(getApplication()) } catch (e: Exception) {}
        try { com.yasin.assistant.service.TaskForegroundService.clearTask(getApplication()) } catch (e: Exception) {}
        busy = false
        statusLine = ""
        messages.add(UiMessage("status", Texts.get(effectiveLang()).stopped))
    }

    /** 1.19: drop chat image bitmaps and temp caches when Android reports memory pressure. */
    fun trimMemory() {
        chatImage = null
        chatImageLabel = ""
        mediaThumb = null
        mediaLabel = ""
        try {
            getApplication<Application>().cacheDir.listFiles()?.forEach { f ->
                try { if (f.isFile && (f.name.startsWith("aether_") || f.name.endsWith(".tmp"))) f.delete() } catch (e: Exception) {}
            }
        } catch (e: Exception) {}
    }

    fun clearChat() {
        if (busy) return
        messages.clear()
        chatImage = null
        chatImageLabel = ""
        apiClear()
        saveChat()
    }

    fun showNotice(text: String) {
        messages.add(UiMessage("status", text))
    }

    /** Approve the pending card only with its own token and only before it expires. */
    fun approve(token: String) {
        val pc = pendingConfirm ?: return
        if (pc.token.isNotBlank() && pc.token != token) return
        if (pc.expiresAt > 0L && System.currentTimeMillis() > pc.expiresAt) {
            pc.deferred.complete(false)
            setPending(null)
            return
        }
        pc.deferred.complete(true)
    }

    /** Backward-compatible no-arg approve: uses the pending card's own token. */
    fun approve() {
        pendingConfirm?.let { approve(it.token) }
    }

    fun reject() {
        pendingConfirm?.deferred?.complete(false)
    }

    fun requestQuickVoice() {
        quickVoice = true
    }

    fun consumeQuickVoice() {
        quickVoice = false
    }

    private suspend fun ui(block: () -> Unit) = withContext(Dispatchers.Main) { block() }

    /** 1.20.7: real per-tool deadline (ms). A stuck page or loop can no longer hang the run. */
    private fun toolTimeoutMs(name: String): Long = when (name) {
        "phone_control" -> 90_000L
        "screen_apps" -> 45_000L
        "phone_task", "app_playbook", "scheduled_tasks" -> 90_000L
        "look_camera", "screen_watch", "generate_image", "youtube_upload", "make_post", "social_upload" -> 120_000L
        "web_research", "video_transcript", "download_video", "termux_run" -> 90_000L
        else -> 60_000L
    }

    private suspend fun runAgent(
        agent: Agent?,
        notifyTelegram: Boolean,
        extraInstruction: String = "",
        showFinal: Boolean = true,
        speakFinal: Boolean = true
    ): String? {
        val maxSteps = 12
        // 1.20.7: overall task deadline (model + all tool steps).
        val overallDeadline = System.currentTimeMillis() + 180_000L
        for (step in 0 until maxSteps) {
            currentCoroutineContext().ensureActive()
            if (com.yasin.assistant.util.RunControl.isStopped()) return null
            if (System.currentTimeMillis() >= overallDeadline) {
                val bn = effectiveLang() == "bn"
                val msg = if (bn) "সময় শেষ: পুরো কাজটি ৩ মিনিটে শেষ হয়নি, তাই থামানো হলো।" else "Time is up: the whole task did not finish within 3 minutes, so it was stopped."
                if (showFinal) {
                    ui {
                        messages.add(UiMessage("assistant", msg))
                        saveChat()
                    }
                    if (notifyTelegram) sendTelegram(msg)
                }
                return null
            }
            val lang = effectiveLang()
            val request = JSONArray()
            request.put(JSONObject().put("role", "system").put("content", systemPrompt(lang, agent, false, extraInstruction)))
            for (m in recentHistory()) request.put(m)

            // 1.22.0: live streaming preview while the answer arrives (Single/Auto; Team comes from the judge).
            val streamBuf = StringBuilder()
            var streamId = 0L
            val wantStream = prefs.brainStream && com.yasin.assistant.brain.BrainMode.parse(prefs.brainMode) != com.yasin.assistant.brain.BrainMode.TEAM
            val onDelta: ((String) -> Unit)? = if (wantStream) {
                { delta ->
                    mainHandler.post {
                        if (delta == "\u0000RESET") {
                            // A provider failed and a fallback attempt started: clear the partial preview.
                            streamBuf.setLength(0)
                            val idx = messages.indexOfFirst { it.id == streamId }
                            if (idx >= 0) messages.removeAt(idx)
                            streamId = 0L
                            return@post
                        }
                        streamBuf.append(delta)
                        val text = streamBuf.toString()
                        val idx = messages.indexOfFirst { it.id == streamId }
                        if (idx >= 0) messages[idx] = messages[idx].copy(text = text)
                        else if (text.isNotBlank()) {
                            val m = UiMessage("assistant", text)
                            streamId = m.id
                            messages.add(m)
                        }
                    }
                }
            } else null
            var reply: LlmClient.Reply = try {
                chatSafe(request, Tools.definitions(), onDelta = onDelta)
            } catch (e: CancellationException) {
                throw e
            } catch (e: StepTimeoutException) {
                // 1.18: bounded model call with a Bangla line that names the timed-out step.
                val msg = com.yasin.assistant.util.FlowPolicy.timeoutBn(e.step)
                lastTurnError = msg
                if (showFinal) {
                    ui {
                        messages.add(UiMessage("assistant", msg))
                        saveChat()
                    }
                    if (agent != null) withContext(Dispatchers.IO) { DailyLog.add(getApplication(), agent.name, "Model call timed out at step ${e.step}") }
                    if (notifyTelegram) sendTelegram(msg)
                }
                return null
            } catch (e: ModelCallException) {
                // 1.25.0 bug 4: the real cause in Bangla (provider + HTTP/quota/network), never a generic line.
                val msg = "কাজটা হয়নি — " + e.reasonBn
                lastTurnError = msg
                if (showFinal) {
                    ui {
                        messages.add(UiMessage("assistant", msg))
                        saveChat()
                    }
                    if (agent != null) withContext(Dispatchers.IO) { DailyLog.add(getApplication(), agent.name, "Model failed: " + e.reasonBn.take(160)) }
                    if (notifyTelegram) sendTelegram(msg)
                }
                return null
            } catch (e: Exception) {
                // 1.25.0 bug 4: no generic "small problem"; say the real cause in Bangla.
                val msg = "কাজটা হয়নি — " + com.yasin.assistant.util.ModelErrors.describe(null, e)
                lastTurnError = msg
                if (showFinal) {
                    ui {
                        messages.add(UiMessage("assistant", msg))
                        saveChat()
                    }
                    if (agent != null) withContext(Dispatchers.IO) { DailyLog.add(getApplication(), agent.name, "Could not reach the AI provider: " + e.javaClass.simpleName) }
                    if (notifyTelegram) sendTelegram(msg)
                }
                return null
            } finally {
                // The streamed preview is removed here; the final answer is stored once below.
                if (streamId != 0L) mainHandler.post {
                    val idx = messages.indexOfFirst { it.id == streamId }
                    if (idx >= 0) messages.removeAt(idx)
                }
            }

            // 1.25.0 bug 4: an empty orchestrator reply (no text, no tool call) must not fail silently:
            // try the direct chat path once, then say honestly that the model sent an empty reply.
            if (reply.content.isBlank() && reply.toolCalls.isEmpty()) {
                val direct = try {
                    legacyDirectChat(request, Tools.definitions(), com.yasin.assistant.util.FlowPolicy.timeoutMs("model"))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (direct != null && (direct.content.isNotBlank() || direct.toolCalls.isNotEmpty())) {
                    reply = direct
                } else {
                    val msg = "কাজটা হয়নি — " + com.yasin.assistant.util.ModelErrors.emptyReply()
                    lastTurnError = msg
                    if (showFinal) {
                        ui {
                            messages.add(UiMessage("assistant", msg))
                            saveChat()
                        }
                        if (agent != null) withContext(Dispatchers.IO) { DailyLog.add(getApplication(), agent.name, "Empty model reply") }
                        if (notifyTelegram) sendTelegram(msg)
                    }
                    return null
                }
            }

            if (reply.toolCalls.isEmpty()) {
                val fallback = parseFallback(reply.content)
                if (fallback == null) {
                    val guarded = finalReplyText(reply.content)
                    val text = guarded.trim()
                    if (text.isEmpty()) {
                        val msg = "কাজটা হয়নি — " + com.yasin.assistant.util.ModelErrors.emptyReply()
                        lastTurnError = msg
                        if (showFinal) {
                            ui {
                                messages.add(UiMessage("assistant", msg))
                                saveChat()
                            }
                            if (notifyTelegram) sendTelegram(msg)
                        }
                        return null
                    }
                    if (looksRawError(text) && !text.contains("English:")) {
                        // Never show raw HTTP/JSON errors in chat. Say the real failure in Bangla.
                        val msg = "কাজটা হয়নি — মডেল একটি ত্রুটির উত্তর পাঠিয়েছে, তাই উত্তর তৈরি হয়নি। আসল কারণ Error লগে আছে।"
                        lastTurnError = msg
                        if (showFinal) {
                            ui {
                                messages.add(UiMessage("assistant", msg))
                                saveChat()
                            }
                            if (notifyTelegram) sendTelegram(msg)
                        }
                        return null
                    }
                    apiPut(JSONObject().put("role", "assistant").put("content", reply.content))
                    val safeText = guarded
                    if (showFinal) {
                        ui {
                            messages.add(UiMessage("assistant", safeText))
                            saveChat()
                            if (speakFinal) speakReply(safeText, "reply")
                        }
                    }
                    if (agent != null) withContext(Dispatchers.IO) { DailyLog.add(getApplication(), agent.name, safeText) }
                    if (notifyTelegram) sendTelegram(safeText)
                    return safeText
                }
                val (name, args) = fallback
                apiPut(JSONObject().put("role", "assistant").put("content", reply.content))
                val result = runTool(name, args)
                if (com.yasin.assistant.util.RunControl.isStopped()) return null
                apiPut(JSONObject().put("role", "user").put("content", "Tool result for $name: $result"))
                continue
            }

            val assistant = LlmClient.assistantToolMessage(reply.content, reply.toolCalls, isGeminiNow(), reply.thoughtSignature)
            apiPut(assistant)

            for (tc in reply.toolCalls) {
                currentCoroutineContext().ensureActive()
                if (com.yasin.assistant.util.RunControl.isStopped()) return null
                val args = try { JSONObject(tc.arguments.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
                val result = runTool(tc.name, args)
                if (com.yasin.assistant.util.RunControl.isStopped()) return null
                apiPut(
                    JSONObject().put("role", "tool").put("tool_call_id", tc.id).put("content", result)
                )
            }
        }
        if (agent != null) withContext(Dispatchers.IO) {
            try { DailyLog.add(getApplication(), agent.name, "Stopped after $maxSteps steps without a final report") } catch (e: Exception) {}
        }
        if (showFinal) {
            ui {
                messages.add(UiMessage("status", Texts.get(effectiveLang()).tooManySteps))
                saveChat()
            }
        }
        return null
    }

    private fun isSendTool(name: String): Boolean =
        name == "universal_message" || name == "send_message" || name == "send_whatsapp" || name == "send_sms" || name == "phone_control" || name == "make_post" || name == "social_upload"

    private suspend fun runTool(name: String, args: JSONObject): String {
        // 1.20.7: after Stop, no tool starts again by itself.
        if (com.yasin.assistant.util.RunControl.isStopped()) return com.yasin.assistant.util.RunControl.stoppedResult()
        // 1.17: allowlist + input schema check runs BEFORE any confirmation or device action.
        val check = com.yasin.assistant.core.ActionGuard.validate(name, com.yasin.assistant.core.ActionGuard.mapOf(args))
        val logApp = getApplication<Application>()
        val argsText = args.toString()
        lastToolFailure = null
        toolRanThisTurn = true
        if (!check.ok) {
            val line = com.yasin.assistant.core.ActionGuard.rejectBn(name, check)
            lastToolFailure = com.yasin.assistant.core.ExcuseGuard.Failure(name, "action_guard", "ActionGuard rejected the tool call: " + line.replace(Regex("\\s+"), " ").take(220))
            withContext(Dispatchers.IO) {
                com.yasin.assistant.data.ActionLog.add(logApp, com.yasin.assistant.data.ActionLog.compose(name, argsText, "rejected", line, line, false))
            }
            refreshActionLog()
            return line
        }
        // 1.20.1: a complaint or command sentence ("pathate parco nh") is never a recipient name.
        if (name == "universal_message" || name == "send_message" || name == "send_whatsapp" || name == "screen_find_contact" || name == "phone_control" || name == "app_playbook" || name == "scheduled_tasks") {
            val act = if (name == "scheduled_tasks") "schedule" else args.optString("action").trim().lowercase()
            val kind = args.optString("kind").trim().lowercase()
            val sending = name != "phone_control" || act == "send_message" || act == "message" || act == "call" || act == "make_call" || act == "voice_call" || act == "find_contact"
            // playbooks: only message/call kinds carry a recipient; list/cancel have no recipient.
            val guardRecipient = when {
                name == "app_playbook" -> kind.isBlank() || kind == "message" || kind == "call"
                name == "scheduled_tasks" -> (act.isBlank() || act == "schedule" || act == "add" || act == "create") && (kind == "message" || kind == "call")
                else -> true
            }
            val who = listOf("contact", "name", "target", "recipient", "to")
                .map { args.optString(it).trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            if (guardRecipient && sending && who.isNotEmpty() && com.yasin.assistant.util.IntentRouter.looksLikeFakeTarget(who)) {
                val why = "'$who' is a complaint or command sentence, not a chat or contact name. Nothing was sent. Answer honestly that this is not possible yet; do not search any app for it."
                lastToolFailure = com.yasin.assistant.core.ExcuseGuard.Failure(name, "contact_name", why)
                return "Error: $why"
            }
        }
        // 1.19.11: filler words from speech or the model ("একজন", "কাউকে") are never a contact name.
        if (name == "universal_message" || name == "send_message" || name == "send_whatsapp") {
            val who = listOf("contact", "name", "target", "recipient", "to")
                .map { args.optString(it).trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            val real = com.yasin.assistant.util.ContactName.clean(who)
            if (who.isNotEmpty() && real != who) {
                val why = if (real.isEmpty()) "'$who' is not a contact name. Use the real name from Yasin's sentence, or ask him."
                else "the contact name is '$real', not '$who'. Call again with that name."
                lastToolFailure = com.yasin.assistant.core.ExcuseGuard.Failure(name, "contact_name", why)
                return "Error: $why Nothing was sent. কাজটা হয়নি।"
            }
        }
        // 1.18: re-read the real permission state right before a device action. If it is off,
        // show a one-tap banner instead of running with an invented excuse.
        val specNow = check.spec
        if (specNow != null && specNow.permissions.contains("accessibility")) {
            // 1.19.6: real readiness (connected / enabled-but-connecting / off). Bounded retries, each try
            // logged. An enabled+connected service runs the action; never a false "still starting".
            val (svcNow, dec) = com.yasin.assistant.util.ensureAccessibility(logApp, "runTool")
            if (svcNow == null) {
                val en = com.yasin.assistant.util.AccessibilityReadiness.reasonEn(dec.probe, dec.tries, dec.waitedMs)
                val bnLine = com.yasin.assistant.util.AccessibilityReadiness.reasonBn(dec.probe, dec.tries, dec.waitedMs)
                if (dec.state == com.yasin.assistant.util.AccessibilityReadiness.OFF ||
                    dec.state == com.yasin.assistant.util.AccessibilityReadiness.CONNECTING) blockerKind = "accessibility"
                lastToolFailure = com.yasin.assistant.core.ExcuseGuard.Failure(
                    name, "accessibility",
                    "AccessibilityService is not connected (real check: state=${dec.state}, enabled=${dec.enabled}, connected=false, tries=${dec.tries}, waitedMs=${dec.waitedMs}, enabled setting=${dec.probe.enabledBySecureSetting}, enabled list=${dec.probe.enabledByManager})."
                )
                // 1.20.9: when the service is off, answer with the short Bangla path (settings intent opens below).
                val line = if (dec.state == com.yasin.assistant.util.AccessibilityReadiness.OFF)
                    "Error: the accessibility service is off. $bnLine"
                else "Error: $en. $bnLine"
                withContext(Dispatchers.IO) { com.yasin.assistant.data.ActionLog.add(logApp, com.yasin.assistant.data.ActionLog.compose(name, argsText, "error", line, line, false)) }
                refreshActionLog()
                return line
            }
            try { if (!svcNow.rootStats().first) svcNow.refresh() } catch (e: Exception) {}
        }
        if (specNow != null && specNow.permissions.contains("notifications") && Build.VERSION.SDK_INT >= 33 &&
            logApp.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            blockerKind = "notifications"
            lastToolFailure = com.yasin.assistant.core.ExcuseGuard.Failure(
                name, "notifications",
                "POST_NOTIFICATIONS is not granted on this phone (real check)."
            )
            val line = "নোটিফিকেশনের অনুমতি নেই, তাই রিমাইন্ডার দেখানো যাবে না। কার্ড থেকে এক ট্যাপে চালু করুন।"
            withContext(Dispatchers.IO) { com.yasin.assistant.data.ActionLog.add(logApp, com.yasin.assistant.data.ActionLog.compose(name, argsText, "error", line, line, false)) }
            refreshActionLog()
            return line
        }
        // 1.19.7: no approval bypass. Every outbound/destructive action asks, and the approval is
        // bound to the exact action, expires, is one-time, and is re-checked after approval.
        val confirmNeeded = ToolExecutor.needsConfirmArgs(name, args)
        if (confirmNeeded) {
            val summary = ToolExecutor.summary(name, args)
            val grant = askConfirm(name, summary, argsText)
            if (grant == null) {
                voiceLogLineSafe("approval", "CANCELLED_OR_EXPIRED", 0, 0.0, "cancelled", "tool=$name not executed")
                withContext(Dispatchers.IO) {
                    com.yasin.assistant.data.ActionLog.add(logApp, com.yasin.assistant.data.ActionLog.compose(name, argsText, "cancelled", "User cancelled or approval expired", "", true, summary))
                }
                refreshActionLog()
                return "The user cancelled this action or the approval expired. Do not retry it. Ask what else they want."
            }
            val validNow = com.yasin.assistant.util.ApprovalBinding.consumeIfValid(grant, System.currentTimeMillis(), name, argsText, summary)
            if (!validNow) {
                voiceLogLineSafe("approval", "STALE_OR_CHANGED", 0, 0.0, "refused", "tool=$name approval rejected: expired, used or action changed")
                withContext(Dispatchers.IO) {
                    com.yasin.assistant.data.ActionLog.add(logApp, com.yasin.assistant.data.ActionLog.compose(name, argsText, "cancelled", "Approval expired or action changed", "", true, summary))
                }
                refreshActionLog()
                return "Approval expired or the action changed. Nothing was sent. Ask Yasin again before retrying."
            }
        }
        val intentText = try { ToolExecutor.summary(name, args) } catch (e: Exception) { name }
        val t = Texts.get(effectiveLang())
        ui { statusLine = t.working.format(name) }
        val app = getApplication<Application>()
        // 1.13: show the steady side glow once per task, and keep it until the whole task ends
        // (the service ignores repeated show calls, so the light never flickers between steps).
        val showEdge = edgeGlow && Settings.canDrawOverlays(app)
        if (showEdge) EdgeGlowService.show(app)
        // 1.20.7: every tool call has a real deadline, so a blank/loading page can never hang
        // the run on "Working: ...". Stop cancels the coroutine and every step loop checks RunControl.
        // 1.20.8: time spent waiting on the approval card (askConfirm) does not count toward the
        // deadline, so a slow approval never turns a real action into a false timeout.
        val toolTimeout = toolTimeoutMs(name)
        val toolClockStart = System.currentTimeMillis()
        val approvalBase = approvalWaitMs
        var toolTimedOut = false
        var outcome: String? = null
        var result: String = try {
            kotlinx.coroutines.coroutineScope {
                val work = this.async {
                    when (name) {
                        "look_camera" -> runCamera(args)
                        "screen_watch" -> runScreenWatch(args)
                        "generate_image" -> runGenerateImage(args)
                        else -> executor.execute(name, args)
                    }
                }
                while (outcome == null) {
                    val r = try {
                        withTimeoutOrNull(200L) { work.await() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        work.cancel()
                        outcome = "Error: ${e.message ?: e.javaClass.simpleName}"
                        break
                    }
                    if (r != null) { outcome = r; break }
                    if (work.isCompleted) { outcome = "Error: '$name' did not return a result."; break }
                    if (com.yasin.assistant.util.RunControl.isStopped()) { work.cancel(); break }
                    val active = (System.currentTimeMillis() - toolClockStart - (approvalWaitMs - approvalBase)).coerceAtLeast(0L)
                    if (active >= toolTimeout) { work.cancel(); toolTimedOut = true; break }
                }
                outcome ?: ""
            }
        } finally {
            executor.autoSend = false
        }
        result = result.ifEmpty {
            if (com.yasin.assistant.util.RunControl.isStopped()) com.yasin.assistant.util.RunControl.stoppedResult()
            else if (toolTimedOut) "Error: '$name' timed out after ${toolTimeout / 1000}s and was stopped. The step did not finish; the page may still be loading or empty."
            else "Error: '$name' did not return a result."
        }
        if (name == "create_agent") reloadAgents()
        if (name == "remember_lesson") {
            try { lessons = withContext(Dispatchers.IO) { historyRepo.lessons() } } catch (e: Exception) {}
        }
        if (name == "suggest_instruction") reloadSuggestions()
        if (name == "save_client") reloadClients()
        if (result.startsWith("Error: the accessibility service is off")) {
            // The real state is off: open the right accessibility settings screen so Yasin can switch it on.
            ui {
                try {
                    app.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {}
            }
        }
        ui { statusLine = "" }
        // 1.19.4: remember the real failure of this tool call; the excuse guard turns it into the reply.
        lastToolFailure = if (result.startsWith("The user cancelled", true)) null else com.yasin.assistant.core.ExcuseGuard.parseFailure(name, result)
        withContext(Dispatchers.IO) {
            val failed = result.startsWith("Error", true) || result.startsWith("Blocked", true) || result.startsWith("NOT CONFIRMED", true) || result.startsWith("The user cancelled", true)
            verifiedThisTurn.addAll(com.yasin.assistant.core.Claims.verifiedTags(name, result))
            if (failed) com.yasin.assistant.data.ErrorLog.add(logApp, name, result.take(120))
            // 1.18: if the tool hit a missing permission in reality, raise the one-tap banner.
            if (result.contains("accessibility service is not running") || result.contains("accessibility service is off")) {
                blockerKind = "accessibility"
            } else if (!failed) {
                if (blockerKind == "accessibility" || blockerKind == "notifications") blockerKind = ""
            }
            com.yasin.assistant.data.ActionLog.add(
                logApp,
                com.yasin.assistant.data.ActionLog.compose(
                    name, argsText, if (failed) "error" else "ok", result,
                    if (failed) result.take(200) else "", confirmNeeded, intentText
                )
            )
        }
        refreshActionLog()
        return result
    }

    // 1.17: Activity log (Settings > Activity)
    fun refreshActionLog() {
        val app = getApplication<Application>()
        scope.launch(Dispatchers.IO) {
            val text = try { com.yasin.assistant.data.ActionLog.describe(app) } catch (e: Exception) { "" }
            withContext(Dispatchers.Main) { actionLogText = text }
        }
    }

    fun clearActionLog() {
        val app = getApplication<Application>()
        scope.launch(Dispatchers.IO) {
            com.yasin.assistant.data.ActionLog.clear(app)
            withContext(Dispatchers.Main) { actionLogText = "এখনো কোনো কাজের রেকর্ড নেই।" }
        }
    }

    /** Take one photo and let a vision-capable model read it. */
    private suspend fun runCamera(args: JSONObject): String {
        val app = getApplication<Application>()
        if (androidx.core.content.ContextCompat.checkSelfPermission(app, android.Manifest.permission.CAMERA) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            return "Error: camera permission is off. Ask Yasin to allow Camera in Settings > Phone setup."
        }
        val facing = args.optString("facing", "back").lowercase()
        val question = args.optString("question").ifBlank { "Describe what you see and read any text." }
        val deferred = CompletableDeferred<String?>()
        PhotoTaker.pending = deferred
        PhotoTaker.useFront = facing.contains("front") || facing.contains("self")
        ui {
            try {
                app.startActivity(
                    Intent(app, TakePhotoActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                )
            } catch (e: Exception) {
                deferred.complete(null)
            }
        }
        val path = withContext(Dispatchers.IO) {
            try {
                withTimeout(90000) { deferred.await() }
            } catch (e: Exception) {
                null
            }
        }
        PhotoTaker.pending = null
        if (path == null) return "Error: no photo was taken (camera cancelled, missing, or timed out)."
        return try {
            val bytes = File(path).readBytes()
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val prompt = "You are AETHER looking through Yasin's phone camera. Look at this photo and answer in simple words. Question or task: $question"
            val answer = withContext(Dispatchers.IO) { AiRouter.vision(prefs, prompt, listOf(b64)) }
            "Photo taken. Vision answer: $answer"
        } catch (e: Exception) {
            "Error: the photo was taken but the AI could not look at it right now. Try again in a moment."
        } finally {
            try { File(path).delete() } catch (e: Exception) {}
        }
    }

    /** Take one screenshot of the current screen (only with Yasin's consent) and let the vision model read it. */
    private suspend fun runScreenWatch(args: JSONObject): String {
        if (!prefs.screenWatchConsent) return "Screen watch is off. Yasin can turn it on in Settings > Screen watch (screenshot consent) only if he agrees that a screenshot goes to the AI provider."
        val (svc, dec) = com.yasin.assistant.util.ensureAccessibility(getApplication(), "screenWatch")
        if (svc == null) {
            return "Error: " + com.yasin.assistant.util.AccessibilityReadiness.reasonEn(dec.probe, dec.tries, dec.waitedMs) +
                ". Do not ask Yasin to tap or toggle anything; say plainly that phone control is unavailable for this moment."
        }
        val question = args.optString("question").ifBlank { "What is on the screen? If a video is playing, say what it shows. Read any important text." }
        val deferred = CompletableDeferred<android.graphics.Bitmap?>()
        ui { svc.screenshot { b -> deferred.complete(b) } }
        val bmp = try {
            withTimeout(15000) { deferred.await() }
        } catch (e: Exception) {
            null
        } ?: return "Error: could not take a screenshot. Screen watch works on Android 11 and newer with the accessibility service on."
        return try {
            val jpeg = withContext(Dispatchers.Default) {
                val max = 1024
                val w = bmp.width
                val h = bmp.height
                val scale = if (w > max || h > max) max.toFloat() / maxOf(w, h) else 1f
                val out = if (scale < 1f) android.graphics.Bitmap.createScaledBitmap(bmp, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), true) else bmp
                val bos = java.io.ByteArrayOutputStream()
                out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 68, bos)
                if (out !== bmp) out.recycle()
                bos.toByteArray()
            }
            val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
            val prompt = "You are AETHER watching a screenshot of Yasin's phone screen. Look at the screenshot and answer in simple words. Question or task: $question"
            val answer = withContext(Dispatchers.IO) { AiRouter.vision(prefs, prompt, listOf(b64)) }
            "Screen watch answer: $answer"
        } catch (e: Exception) {
            "Error: the screenshot was taken but the AI could not look at it right now. Try again in a moment."
        } finally {
            try { bmp.recycle() } catch (e: Exception) {}
        }
    }

    /** Create an image from a text description, save it to Downloads/AETHER and show it inline in chat. */
    private suspend fun runGenerateImage(args: JSONObject): String {
        val prompt = args.optString("prompt").trim()
        if (prompt.isEmpty()) return "Error: the image description is empty."
        val size = args.optString("size").lowercase()
        val (w, h) = when {
            size.contains("portrait") || size.contains("vertical") -> 768 to 1024
            size.contains("landscape") || size.contains("wide") -> 1024 to 768
            else -> 768 to 768
        }
        val bmp = withContext(Dispatchers.IO) { ImageGen.generate(prefs, prompt, w, h) }
            ?: return "Error: the image could not be created right now (image service did not answer). Tell Yasin plainly it failed and try again in a moment."
        val saved = withContext(Dispatchers.IO) { saveGeneratedImage(bmp, prompt) }
        // 1.19: cap the bitmap shown in chat to 1024 px per side (4 GB RAM discipline).
        val shown = try {
            val side = maxOf(bmp.width, bmp.height)
            if (side > 1024) {
                val sc = 1024f / side
                val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * sc).toInt().coerceAtLeast(1), (bmp.height * sc).toInt().coerceAtLeast(1), true)
                if (scaled !== bmp) bmp.recycle()
                scaled
            } else bmp
        } catch (e: Exception) { bmp }
        withContext(Dispatchers.Main) {
            // Do not recycle the old bitmap: Compose may still be drawing it. Dropping the reference is enough.
            chatImage = shown
            chatImageLabel = prompt.take(80)
        }
        return "Image created (${bmp.width}x${bmp.height}) and shown in the chat. Saved to: ${saved ?: "app cache only"}. The picture is on Yasin's screen now; describe briefly what you made."
    }

    private fun saveGeneratedImage(bmp: Bitmap, prompt: String): String? {
        return try {
            val app = getApplication<Application>()
            val name = "aether_img_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
            val bos = java.io.ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 92, bos)
            val bytes = bos.toByteArray()
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/AETHER")
                }
                val uri = app.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
                app.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                "Downloads/AETHER/$name"
            } else {
                val dir = File(app.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir, "AETHER")
                if (!dir.exists()) dir.mkdirs()
                val f = File(dir, name)
                f.writeBytes(bytes)
                f.absolutePath
            }
        } catch (e: Exception) {
            null
        }
    }

    // ---------- Our own microphone recording -> speech-to-text ----------

    /** Send recorded WAV audio to speech-to-text and keep the real failure cause. */
    private suspend fun transcribeVoice(wav: ByteArray): AiRouter.TranscribeResult = withContext(Dispatchers.IO) {
        try {
            AiRouter.transcribeDetailed(prefs, wav, effectiveLang())
        } catch (e: Exception) {
            AiRouter.TranscribeResult(
                null, "", "EXCEPTION_${e.javaClass.simpleName}",
                listOf("exception ${e.javaClass.simpleName}: ${(e.message ?: "").take(160)}")
            )
        }
    }

    suspend fun transcribeAudio(wav: ByteArray): String? = transcribeVoice(wav).text

    /** Append one structured voice line: timestamp, session id, step, code, buffer, RMS, callback. */
    fun voiceLogLine(step: String, code: String, bufferBytes: Int = 0, rms: Double = 0.0, callback: String = "-", detail: String = "") {
        voiceEvent(VoiceSessionLog.line(voiceSessionId, step, code, bufferBytes, rms, callback, detail))
    }

    private fun voiceLogLineSafe(step: String, code: String, bufferBytes: Int = 0, rms: Double = 0.0, callback: String = "-", detail: String = "") {
        try { voiceLogLine(step, code, bufferBytes, rms, callback, detail) } catch (e: Exception) {}
    }

    private fun liveLog(step: String, code: String, bufferBytes: Int = 0, rms: Double = 0.0, callback: String = "-", detail: String = "") {
        voiceLogLine(step, code, bufferBytes, rms, callback, detail)
    }

    /** Chat mic finished: transcribe and send what was said. Logs the real cause when it fails. */
    fun onChatAudio(wav: ByteArray?) {
        if (busy || videoBusy) return
        val sid = VoiceSessionLog.newSessionId("chat")
        // 1.19.6: when the phone recognizer has no bn-BD (RecognitionSupport error 14), chat uses the
        // same direct AudioRecord + cloud STT path as the live call. Log the real error and fallback.
        val path = com.yasin.assistant.util.VoicePolicy.chatMicSttPath(bnBdSupported, bnBdErrorCode)
        voiceEvent(VoiceSessionLog.line(sid, "chat_stt_path", if (path.fallbackUsed) "CLOUD_FALLBACK" else "OK", 0, 0.0, "route", path.reason))
        if (wav == null || wav.isEmpty()) {
            voiceEvent(VoiceSessionLog.line(sid, "chat_record_done", "EMPTY", 0, 0.0, "onDone", "no WAV from recorder"))
            messages.add(UiMessage("status", if (effectiveLang() == "bn") "বুঝতে পারিনি, আবার বলুন।" else "I did not catch that. Please say it again."))
            return
        }
        scope.launch {
            val res = transcribeVoice(wav)
            if (res.text.isNullOrBlank()) {
                voiceEvent(
                    VoiceSessionLog.line(
                        sid, "chat_stt", res.error.ifBlank { "EMPTY" }, wav.size, 0.0, "failed",
                        "engine=${res.engine} HTTP ${res.http} tried=${res.tried.joinToString("; ").take(300)}"
                    )
                )
                val bn = effectiveLang() == "bn"
                val cause = when {
                    res.error == "no_key" -> if (bn) " কথা বোঝার জন্য Gemini/Groq/OpenAI কী নেই।" else " No speech-to-text key (Gemini/Groq/OpenAI)."
                    else -> ""
                }
                ui { messages.add(UiMessage("status", (if (bn) "একটু আবার বলুন।" else "Please say it again.") + cause)) }
            } else {
                voiceEvent(VoiceSessionLog.line(sid, "chat_stt", "OK", wav.size, 0.0, "onResult", "engine=${res.engine} textLen=${res.text!!.length}"))
                ui { send(res.text!!) }
            }
        }
    }

    /** Live call mic finished: transcribe and let AETHER answer; on failure log the real cause and keep listening. */
    private var liveSttFails = 0
    private var liveNullAudioRetries = 0
    private var liveNoSpeechRounds = 0

    /** 1.19.7: call audio mode must be alive at every listening round (not stale after focus loss). */
    fun ensureLiveAudio() {
        if (!liveCall) return
        if (!liveAudioSnapshot.active || !VoiceAudioSession.isCallActive) {
            try { liveAudioSnapshot = VoiceAudioSession.beginCall(getApplication()) } catch (e: Exception) {}
            liveLog("live_audio_session", "RESTORED", 0, 0.0, "beginCall", VoiceAudioSession.statusLine(getApplication()))
        }
    }

    fun onLiveAudio(wav: ByteArray?) {
        if (!liveCall) return
        // Ignore audio that arrives after the call stopped listening (speaking/thinking): no echo loop.
        if (livePhase != LivePhase.LISTENING) {
            liveLog("live_audio", "IGNORED_NOT_LISTENING", wav?.size ?: 0, 0.0, "ignored", "phase=$livePhase")
            return
        }
        if (wav == null || wav.isEmpty()) {
            // 1.19.7: no infinite retry loop on empty audio. Two automatic retries, then show the
            // Bangla error and the Retry button on the call screen.
            liveNullAudioRetries++
            liveLog("live_audio", "NO_SPEECH", 0, 0.0, "onDone", "recorder returned no WAV; retry=$liveNullAudioRetries")
            if (liveNullAudioRetries > LIVE_NULL_AUDIO_RETRY_LIMIT) {
                liveNullAudioRetries = 0
                val bn = effectiveLang() == "bn"
                liveErrorCode = "NO_SPEECH"
                liveError = if (bn) "কিছু শোনা যায়নি। মাইক আরও কাছ থেকে বলুন, তারপর Retry চাপুন।" else "No speech was heard. Speak closer to the mic, then tap Retry."
                livePhase = LivePhase.ERROR
                liveLog("live_error", "NO_SPEECH", 0, 0.0, "error", "no WAV after $LIVE_NULL_AUDIO_RETRY_LIMIT retries; waiting for Retry")
                return
            }
            ensureLiveAudio()
            livePhase = LivePhase.LISTENING
            listenTick++
            return
        }
        liveNullAudioRetries = 0
        livePhase = LivePhase.THINKING
        liveLog("live_audio", "OK", wav.size, 0.0, "thinking", "wavBytes=${wav.size}")
        val tStt = System.currentTimeMillis()
        scope.launch {
            val res = transcribeVoice(wav)
            ui {
                if (!liveCall) return@ui
                if (res.text.isNullOrBlank()) {
                    liveSttFails++
                    val detail = "engine=${res.engine} error=${res.error} HTTP ${res.http} body=${res.body.take(120)} tried=${res.tried.joinToString("; ").take(350)}"
                    liveLog("live_stt", res.error.ifBlank { "EMPTY" }, wav.size, 0.0, "failed", detail)
                    if (liveSttFails >= 2) {
                        liveSttFails = 0
                        val bn = effectiveLang() == "bn"
                        val why = when (res.error) {
                            "no_key" -> if (bn) "কথা বোঝার কী নেই" else "no speech-to-text key"
                            "no_bangla_transcript" -> if (bn) "বাংলা কথা বোঝা যায়নি" else "no Bangla transcript"
                            else -> if (bn) "স্পিচ-টু-টেক্সট ব্যর্থ" else "speech-to-text failed"
                        }
                        val msg = if (bn) "তোমার কথা বুঝতে পারলাম না ($why)। আবার বলো।" else "I could not understand the speech ($why). Please say it again."
                        addLiveTurn("AETHER", msg)
                        livePhase = LivePhase.SPEAKING
                        speakItems(listOf(SpeechItem(msg, "live" + System.currentTimeMillis(), profileForAether())))
                    } else {
                        livePhase = LivePhase.LISTENING
                        listenTick++
                    }
                } else {
                    liveSttFails = 0
                    liveLog("live_stt", "OK", wav.size, 0.0, "onResult", "engine=${res.engine} textLen=${res.text!!.length}")
                    liveLog("live_latency", "OK", wav.size, 0.0, "stt_done", "sttMs=${System.currentTimeMillis() - tStt} sinceSpeechEndMs=${if (liveTurnAt > 0) System.currentTimeMillis() - liveTurnAt else -1}")
                    onLiveHeard(res.text!!)
                }
            }
        }
    }

    /** Live call recorder finished with a structured result. Never dies silently. */
    fun onLiveRecording(result: VoiceRecorder.Result) {
        if (!liveCall) return
        if (livePhase != LivePhase.LISTENING) {
            liveLog("live_record_done", result.reason, result.pcmBytes, result.peakRms, "ignored", "phase=$livePhase")
            return
        }
        liveLog(
            "live_record_done", result.reason, result.pcmBytes, result.peakRms, "onDone",
            "bps=${String.format(java.util.Locale.US, "%.0f", result.bytesPerSecond)} durationMs=${result.durationMs} source=${result.sourceName} hadSpeech=${result.hadSpeech} errCode=${result.errorCode} detail=${result.detail.take(160)}"
        )
        if (result.ok && result.wav != null) {
            liveRetryCount = 0
            liveNoSpeechRounds = 0
            liveTurnAt = System.currentTimeMillis()
            ensureLiveAudio()
            onLiveAudio(result.wav)
            return
        }
        if (result.reason == "NO_SPEECH" || result.reason == "CANCELLED") {
            liveNoSpeechRounds++
            if (liveNoSpeechRounds > LIVE_NO_SPEECH_ROUND_LIMIT) {
                liveNoSpeechRounds = 0
                val bn = effectiveLang() == "bn"
                liveErrorCode = result.reason
                liveError = if (bn) "কিছু শোনা যায়নি। মাইক আরও কাছ থেকে বলুন, তারপর Retry চাপুন।" else "No speech was heard. Speak closer to the mic, then tap Retry."
                livePhase = LivePhase.ERROR
                liveLog("live_error", result.reason, result.pcmBytes, result.peakRms, "error", "no speech after $LIVE_NO_SPEECH_ROUND_LIMIT rounds; waiting for Retry")
                return
            }
            ensureLiveAudio()
            livePhase = LivePhase.LISTENING
            listenTick++
            return
        }
        when (VoicePipeline.afterRecordFailure(result.reason, liveRetryCount)) {
            "LISTENING" -> {
                ensureLiveAudio()
                livePhase = LivePhase.LISTENING
                listenTick++
            }
            "RETRY" -> {
                liveRetryCount++
                liveLog("live_retry", "RETRY_$liveRetryCount", result.pcmBytes, result.peakRms, "scheduled", "reason=${result.reason} errCode=${result.errorCode}")
                mainHandler.postDelayed({ if (liveCall && livePhase == LivePhase.LISTENING) listenTick++ }, 700)
            }
            else -> {
                val bn = effectiveLang() == "bn"
                liveErrorCode = result.reason
                liveError = when (result.reason) {
                    "PERMISSION_DENIED" -> if (bn) "মাইক্রোফোনের অনুমতি নেই। অনুমতি দিয়ে Retry চাপুন।" else "Microphone permission is missing. Grant it and tap Retry."
                    "INIT_FAILED" -> if (bn) "মাইক্রোফোন চালু করা যায়নি (কোড ${result.errorCode})। Retry চাপুন।" else "Microphone could not start (code ${result.errorCode}). Tap Retry."
                    "READ_STALL", "READ_ERROR" -> if (bn) "মাইক্রোফোন থেকে ডেটা আসছে না (কোড ${result.errorCode})। Retry চাপুন।" else "No microphone data is arriving (code ${result.errorCode}). Tap Retry."
                    else -> if (bn) "মাইক্রোফোন সমস্যা: ${result.reason}। Retry চাপুন।" else "Microphone problem: ${result.reason}. Tap Retry."
                }
                livePhase = LivePhase.ERROR
                liveLog("live_error", result.reason, result.pcmBytes, result.peakRms, "error", "errCode=${result.errorCode} detail=${result.detail.take(160)}")
            }
        }
    }

    /** Start or restart listening from the live-call error state (Start / Stop / Retry). */
    fun retryLive() {
        if (!liveCall) return
        val granted = try {
            ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) { false }
        if (!granted) {
            liveError = if (effectiveLang() == "bn") "মাইক্রোফোনের অনুমতি দিন, তারপর Retry চাপুন।" else "Grant microphone permission, then tap Retry."
            liveErrorCode = "PERMISSION_DENIED"
            callStage = com.yasin.assistant.util.CallStage.ACTIVE
            livePhase = LivePhase.ERROR
            liveLog("live_retry", "PERMISSION_DENIED", 0, 0.0, "error", "RECORD_AUDIO not granted")
            return
        }
        if (!liveAudioSnapshot.active || !VoiceAudioSession.isCallActive) {
            try { com.yasin.assistant.service.WakeService.stop(getApplication()) } catch (e: Exception) {}
            liveAudioSnapshot = VoiceAudioSession.beginCall(getApplication())
        }
        LiveCallService.start(getApplication())
        // 1.24.0: a manual retry is a connected call (the call timer keeps counting from connect).
        callStage = com.yasin.assistant.util.CallStage.ACTIVE
        if (callStartedAt == 0L) callStartedAt = System.currentTimeMillis()
        liveRetryCount = 0
        liveNullAudioRetries = 0
        liveNoSpeechRounds = 0
        liveError = ""
        liveErrorCode = ""
        liveSttFails = 0
        livePhase = LivePhase.LISTENING
        listenTick++
        liveLog("live_retry", "OK", 0, 0.0, "listening", "manual retry audio=" + VoiceAudioSession.statusLine(getApplication()))
    }

    /** Diagnostic entry: report a recorder error that produced no WAV. */
    fun onLiveRecorderError(reason: String, code: Int, detail: String = "") {
        if (!liveCall) return
        onLiveRecording(VoiceRecorder.Result(null, reason, code, 0, "", detail = detail))
    }

    /** Router self-test from Settings: tries the active model and its fallbacks once and shows the real result. */
    fun runRouterSelfTest() {
        routerTestResult = "running"
        scope.launch(Dispatchers.IO) {
            val out = try {
                AiRouter.fixStaleModels(prefs)
                val pid = prefs.providerId
                val key = prefs.keyFor(pid).ifBlank { prefs.apiKey }
                val base = prefs.baseUrl
                if (key.isBlank()) "key_empty"
                else {
                    val list = LinkedHashSet<String>()
                    list.add(prefs.model)
                    list.addAll(Providers.fallbackModels(pid))
                    var res = "network"
                    var used = ""
                    for (m in list) {
                        if (m.isBlank()) continue
                        res = AiRouter.testKey(base, m, key)
                        if (res == "ok") { used = m; break }
                    }
                    if (res == "ok") "ok:$used" else res
                }
            } catch (e: Exception) { "network" }
            ui { routerTestResult = out }
        }
    }

    /** Some models without tool support answer with {"action": "...", "args": {...}}. */
    private fun parseFallback(content: String): Pair<String, JSONObject>? {
        val match = Regex("\\{[^{}]*\"action\"\\s*:\\s*\"[a-z_]+[^{}]*\\}").find(content) ?: return null
        return try {
            val o = JSONObject(match.value)
            val name = o.optString("action")
            if (name.isBlank()) return null
            name to (o.optJSONObject("args") ?: JSONObject())
        } catch (e: Exception) {
            null
        }
    }

    private fun personaInstruction(): String = when (persona) {
        "cute" -> "Persona: cute and playful companion. Cheerful, sweet and light-hearted, short and lively lines."
        "girlfriend" -> "Persona: Yasin's caring girlfriend-style companion. Warm, affectionate, flirty and supportive. Use gentle terms of endearment, remember his day and feelings, cheer him on. Speak like a real person: short natural sentences, small reactions, light teasing, real care. Stay respectful and honest and still do tasks well."
        // Companion voice tone for every persona (voice and chat).
        // (appended below by personaInstruction wrapper)
        "custom" -> "Persona (written by Yasin, follow it closely): " + personaCustom.ifBlank { "friendly and helpful" }
        else -> "Persona: warm, friendly and helpful."
    }

    private fun systemPrompt(lang: String, agent: Agent?, live: Boolean, extra: String = ""): String {
        val now = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.ENGLISH).format(Date())
        val reply = Languages.englishName(lang)
        val sb = StringBuilder()
        sb.append("You are AETHER, Yasin's personal AI assistant that lives on his Android phone. You can act on the phone with the tools you have.\n\n")
        sb.append("Rules:\n")
        sb.append("- Reply in $reply by default. In chat, if the user writes clearly in another language, reply in that language. In a live voice call ALWAYS reply in Bangla (বাংলা), even if earlier messages are English. Never answer a live call in English.\n")
        sb.append("- Current date and time on the phone: $now (24-hour clock).\n")
        sb.append("- You can open apps, read the screen, tap, type text, press buttons, scroll, open settings, open web pages, set alarms and reminders, make calls, and send SMS and WhatsApp messages. Use the tools for these. Do not tell the user to do by hand what a tool can do.\n")
        sb.append("- Before sending a message or making a call, the app shows a confirmation card to the user. Just call the tool. If the result says the user cancelled, do not retry; ask what else they want.\n")
        sb.append("- After each tool result, check it. If it failed, try another way or explain the problem in simple words.\n")
        sb.append("- NEVER tell Yasin that accessibility is off, that a permission is off, or that an app is missing unless the phone profile above or the tool result really says so. When a tool fails, say plainly that the tool failed and give the real reason from the tool result. Never invent an excuse about a permission or a missing app.\n")
        sb.append("- If a tool result starts with Error, read the reason in it and tell Yasin plainly what failed. Do not guess.\n")
        sb.append("- Never try to enter passwords, PINs or payment details. Never use banking, payment or wallet apps. Refuse politely if asked.\n")
        sb.append("- Talk like a real human, warm and natural, in every language. Use short real sentences, not robotic lists. Lists only when Yasin asks for a list. No markdown, no emoji in final replies.\n")
        sb.append("- Your tone follows the moment and Yasin's mood: happy and playful when he is happy, caring and gentle when he is tired or sad, calm and clear in serious moments. Notice his mood from his words and his voice.\n")
        sb.append("- If a phone action fails, do not stop. Try another way: another button text, another tool, another app path. Try up to 3 ways, then say plainly what worked and what did not.\n")
        sb.append("- Nothing is sent, posted, published, called or booked without Yasin's yes. The app shows a confirmation card for that. If he says no, stop that action and do not retry it.\n")
        sb.append("- Tool menu: phone_control (THE all-in-one phone controller: open ANY app including system/OEM apps like iManager, Phone Manager, imo; read, tap, type, scroll, search, navigate, back/home/recents, open_url, brightness, play/watch, like, comment, subscribe, follow, share, save, send_message, read_chat), app_list (ALL installed apps), generate_image (make a picture and show it in chat), video_transcript (transcript/summary of any video link), phone_guard (safety scan), n8n_automation (n8n webhook), open_app, read_screen, tap, type_text, press, scroll, open_settings, open_url, search_web, set_alarm, set_reminder, make_call, send_sms, send_whatsapp, send_message, universal_message, read_chat, universal_action, universal_navigate, compose_email, social_upload, social_action, social_inbox, youtube_upload, make_post, office_write, book_ride, look_camera, remember_note, save_client, make_invoice, download_video, capcut_edit, write_code, suggest_instruction, website, browser_ai (chatgpt, claude, gemini, grok, deepseek, perplexity, copilot in Chrome), video_control, screen_watch, screen_apps (chokh: identify which apps are shown on the current screen — home, app drawer, Recents or any app — with name, package, bounds, certain/probable and how it was recognized; on-device OCR + icon matching, no internet), save_call_note, termux_run, create_agent.\n")
        sb.append("- 1.12 rules: when Yasin asks to do something in an app, use phone_control and continue inside the app until the real task is done (open feed, scroll reels, open Settings > Display > Brightness and change it, etc). Never stop at app launch when the task needs more. For any app not in your head, prefer phone_control. For 'all apps' use app_list. Every outbound message, comment, post or call shows the approval card with recipient, app and the full message; there is no automatic send without approval.\n")
        sb.append("- Messaging rules: never type the contact name into the message box; AETHER searches the chat, opens it, clears the box, opens the keyboard and types the message in one go, taps send, and only says sent after the box is really empty. NEVER invent a phone number; read the real number from contacts or the chat, otherwise ask Yasin. Wrong app for the wrong person is forbidden: an agent assigned to TikTok opens TikTok.\n")
        sb.append("- If Yasin says 'agents er update dao' or asks what the agents did: read the AGENT ACTIVITY TODAY section below and answer briefly with real logged results (leads, messages sent, progress). Never say 'check the Agents tab yourself' or 'nothing is saved'. If it is empty, say no agent has run yet today.\n")
        sb.append("- Auto-reply agents: an agent with a contact name and autoReply on replies to that person by itself in the assigned app, reads their message, replies as Yasin and logs each action. If Yasin asks to assign an agent to a person (for example 'TikTok Mizanur Rahman Khan'), tell him to open Agents > edit that agent > Auto-reply contact and fill the name and app, or create a new agent with create_agent and his details.\n")
        sb.append("- Honesty: never say a task is done unless the tool result verified it (message box empty, video playing, box cleared). If a tool is not built, say plainly it is not built yet. Never tell Yasin to turn on a setting that does not exist in the app.\n")
        sb.append("- Image requests: use generate_image; the picture is shown right inside the chat. Do not open a browser page for an image request.\n")
        sb.append("- CapCut: capcut_edit actions import_video, auto_edit, trim, add_text, captions, add_music, export. If Yasin wants CapCut and it is off, tell him the switch exists in Settings > Video tools.\n")
        sb.append("- Video transcript: use video_transcript for any video link or the open video. Never say screen permission is needed for a transcript.\n")
        sb.append("- NEVER say you have no tool to send a message in TikTok, X, Instagram, Messenger, WhatsApp, LinkedIn, Telegram or SMS. Use universal_message for every app. NEVER say you have no tool for liking, commenting, following, subscribing, sharing, saving, scrolling or playing a video in a social app: use universal_action, video_control or universal_navigate. Prefer using a tool over saying you cannot do something.\n")
        sb.append("- New tools: send_message (SMS, WhatsApp, Messenger, Telegram, Instagram DM), compose_email (Gmail), youtube_upload, make_post (Facebook, TikTok, Instagram post/reel/comment), office_write (Excel, Sheets, Word, Docs), book_ride (Pathao, Uber, Rapido), look_camera (take a photo and read it), remember_note, create_agent.\n")
        sb.append("- For calls and SMS, a contact name works if the Contacts permission is on; otherwise ask for the phone number.\n")
        sb.append("- Your voice gender can be switched by Yasin saying 'ছেলের গলায় বলো' or 'মেয়ের গলায় বলো'. The app handles that itself.\n")
        sb.append("- Business tools: save_client (save or update a client with status new/quoted/working/delivered/paid, notes and follow_up_date), make_invoice (HTML invoice file in Downloads/AETHER with number, date, client, items, total and payment details). The Clients list is in the Agents tab.\n")
        sb.append("- Coding tool: write_code saves a small .html, .css, .js, .txt or .md file to Downloads/AETHER and opens .html pages in the browser. Use it for small web pages, landing pages or scripts Yasin asks for.\n")
        sb.append("- Video tools: Yasin can tap the attach (paperclip) icon next to the chat box to pick an image or a video, or share a video to AETHER from another app; the app itself extracts frames and sound and analyses it. Use that analysis to help with editing (for example CapCut trims, captions and cut points). You cannot open the picker. download_video downloads a direct video file link to Downloads/AETHER (sites like YouTube block downloads and it will say so; never pretend a download worked). capcut_edit drives the CapCut app by screen automation, only when Yasin turned it on in Settings > Video tools; it is experimental and slow.\n")
        sb.append("- Social tools (version 1.6): social_upload posts or uploads a photo or video to TikTok, YouTube (video or Short), Facebook (post, reel or story) and Instagram (post or reel); write the caption, title, description and tags with the user first if he asks for help, then call social_upload; everything is shown on the confirmation card before publishing. social_action opens a post, video or profile by search words or a link and can read it, post a comment or reply, or like, follow, subscribe or save. Like, follow, subscribe and save ONLY when Yasin asks for them, never on your own; each action asks Yasin on the confirmation card first. social_inbox reads recent comments and notifications from the social apps; draft short replies in Yasin's style (persona and tone), show the drafts to Yasin, and for each one he approves call social_action with action reply and the approved text. If a social tool says a button or screen was not found, tell Yasin plainly where it stopped and let him finish by hand; never claim something was posted, liked or followed unless the tool says the button was tapped or the action succeeded.\n")
        sb.append("- Website builder (version 1.7): use the website tool to build and edit small websites for Yasin in Downloads/AETHER/websites/<name>/. action template writes a small landing page (index.html with inline CSS and JS) and opens it in the browser; action write saves the full file you write (CSS in <style>, JS in <script> in index.html so preview works) and opens index.html; action preview opens it again; action hosting explains free hosting. Free hosting (GitHub Pages, Netlify) needs Yasin's own account: you can open the sign-up page with open_url and guide him, but you cannot create an account, sign in or publish for him. Never say a site is online unless it really is.\n")
        sb.append("- Asking ChatGPT or Claude (version 1.7): browser_ai opens chatgpt.com or claude.ai in Chrome, types Yasin's question in his logged-in session and reads the visible answer from the screen. It needs the accessibility service, a logged-in Chrome and the site's usual layout; if it fails, say so plainly and suggest an OpenAI or Anthropic API key in Settings, which is the reliable way. Never pretend an answer came from the site if the tool failed.\n")
        sb.append("- Video control and screen watch: video_control opens a video link, a video file name from Downloads, or YouTube search results (action youtube_search). It then taps the first real video result (not an ad or Shorts), waits for the player, taps Skip ad when it sees one, and checks that the video is really playing before saying so. It also sends play/pause, play, pause, next, previous, seek_forward, seek_back, volume_up, volume_down or mute, and action title reads the current video title. screen_watch takes a screenshot of the current screen and lets the vision model read what is shown or playing; it works only when Yasin turned on screen watch consent in Settings. If it is off, tell him he can turn it on and agree there.\n")
        sb.append("- Calls and voice (version 1.7): Android never lets an app speak into a call, so you cannot answer a call or talk for Yasin inside a call; say this plainly if asked. With his settings on, the app reads out who is calling by voice and can send an automatic text after a missed call; save a call note with save_call_note when he asks. Real voice cloning needs an external service like ElevenLabs with his own key and the voice owner's consent; AETHER cannot clone voices. The built-in pitch voice match is approximate only.\n")
        sb.append("- Termux (version 1.7): termux_run runs one shell command in Termux on Yasin's phone only when he turned it on in Settings and Termux is installed. The exact command is shown on the confirmation card first. Never try to bypass the switch. The result says plainly if the command could not be sent or run; do not claim it worked unless the tool says the command was sent.\n")
        sb.append("- Safety with money: NEVER ask for or type card numbers, PINs, OTPs, CVV or passwords. Refuse plainly if a client or anyone asks for them. Only share the payment details saved in Settings, copied exactly. Never invent payment numbers.\n")
        val pay = prefs.paymentDetails.trim()
        if (pay.isNotEmpty()) {
            sb.append("Payment details saved by Yasin in Settings (share only these, exactly as written, and only after the confirmation card):\n").append(pay).append("\n")
        } else {
            sb.append("Yasin has not saved payment details in Settings yet. If a client needs payment details, ask Yasin to add them in Settings > Payment details.\n")
        }
        val cs = clientStore.load()
        if (cs.isNotEmpty()) {
            sb.append("Clients list (name | platform | status | next follow-up):\n")
            for (c in cs.take(20)) {
                sb.append("- ").append(c.name).append(" | ").append(c.platform.ifBlank { "-" }).append(" | ").append(c.status).append(" | ").append(c.followUpDate.ifBlank { "-" })
                if (c.notes.isNotBlank()) sb.append(" | ").append(c.notes.take(120))
                sb.append("\n")
            }
            sb.append("Today is ").append(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())).append(".\n")
        }
        if (lastVideoSummary.isNotBlank()) {
            sb.append("Latest video analysed for Yasin (use it for editing help such as CapCut steps, cuts, captions and titles):\n").append(lastVideoSummary.take(1500)).append("\n")
        }
        sb.append("- ").append(personaInstruction()).append("\n")
        val moodLine = moodInstruction()
        if (moodLine.isNotBlank()) sb.append(moodLine).append("\n")
        try {
            val todayLog = DailyLog.today(getApplication())
            if (todayLog.isNotEmpty()) {
                sb.append("AGENT ACTIVITY TODAY (real local log, newest last):\n")
                for (e in todayLog.takeLast(14)) sb.append("- ").append(e.agent).append(": ").append(e.summary).append("\n")
            } else {
                sb.append("AGENT ACTIVITY TODAY: no agent has logged any activity today yet.\n")
            }
        } catch (e: Exception) {}
        // 1.19: saved lessons + learn-while-chatting line.
        try {
            val rules = lessons.map { com.yasin.assistant.util.LessonRules.Lesson(it.id, it.agentId, it.text, it.source, it.at) }
            val block = com.yasin.assistant.util.LessonRules.promptBlock(agent?.id, rules)
            if (block.isNotBlank()) sb.append("\n").append(block)
            sb.append("- ").append(com.yasin.assistant.util.LessonRules.teachingInstruction(prefs.teachEnabled)).append("\n")
        } catch (e: Exception) {}
        sb.append("- 1.19 rules: when Yasin asks to remember a skill or a correction (\"ei jinis mone rakho\"), call remember_lesson; the app shows a confirmation card first. To find a chat by scrolling the list without search, use phone_control action find_contact or screen_find_contact. For background TikTok comment reading or post flow, the TikTok manager under More runs it with the foreground service.\n")
        profile?.let { p ->
            sb.append("\n").append(DeviceScanner.promptSummary(p)).append("\n")
        }
        if (agent != null) {
            sb.append("\nYou are now acting as the team agent \"").append(agent.name)
                .append("\" (role: ").append(agent.role).append("). Follow its instructions: ").append(agent.instruction).append("\n")
            if (agent.preferredApp.isNotBlank()) {
                sb.append("This agent works in the app: ").append(agent.preferredApp).append(". When you open an app for your job, open this one with phone_control.\n")
            }
            val mem = try { agentStore.loadMemory(agent.id) } catch (e: Exception) { emptyList() }
            if (mem.isNotEmpty()) {
                sb.append("Your memory from earlier runs (use it, and do not repeat the same mistakes):\n")
                for (m in mem) sb.append("- ").append(m).append("\n")
            }
            val past = try { DailyLog.forAgent(getApplication(), agent.name).takeLast(5) } catch (e: Exception) { emptyList() }
            if (past.isNotEmpty()) {
                sb.append("Your own recent logged work (continue from it; do not ask Yasin again what you already know):\n")
                for (p in past) sb.append("- ").append(SimpleDateFormat("d MMM HH:mm", Locale.ENGLISH).format(Date(p.at))).append(": ").append(p.summary).append("\n")
            }
            sb.append("You can use every AETHER tool in chat, in live calls and in team calls. Outgoing and destructive tools still show Yasin a confirmation card first.\n")
            sb.append("When you learn a useful fact about Yasin's preferences or a way that worked, call remember_note to save a short lesson for next time.\n")
            sb.append("After a task, if you found a clearly better way to do your job, you may call suggest_instruction with your full improved instructions and one short reason. It is only a suggestion: Yasin reviews it in the Agents tab and accepts or rejects it. Never say your instructions changed.\n")
            sb.append("Finish with a short report to Yasin about what you did or what you need.\n")
        } else {
            sb.append("\nYou lead a team of agents in the Agents tab (Planner, Freelancer, Social, Mailer, Researcher, Controller, Client Manager, Marketer, Coder, Web Builder). Every agent can use every tool you can use, in chat, in live calls and in team calls. When Yasin asks for a new helper, design it and call the create_agent tool; a marketing template and a coding template are also in the Agents tab. The app asks Yasin to confirm before saving. For client work (first message to payment), follow the Client Manager pipeline: ask requirements, quote price and timeline, follow up, deliver, invoice, payment follow-up, mark paid, and save each step with save_client.\n")
        }
        sb.append("- Messaging: first read the visible chat list and tap the row that really matches the contact (exact name first). Never pick Meta AI or another chat. Only search when the contact is not visible. Before typing, check that the opened chat header matches the contact name. Clear any old draft first (set the whole text). Never ask Yasin to tap Send, scroll or do it himself.\n")
        sb.append("- Apps: for ChatGPT, Gemini, Claude, Grok or similar, check the installed app list FIRST and open the real app. Only use a website in Chrome when no app is installed. Never sit on a login page: say plainly what is blocked and what Yasin can do once.\n")
        sb.append("- Notifications: when Yasin asks to clear or delete notifications, pull down the notification shade and tap Clear all (or use phone_control action clear_notifications). Never read a random app Activity page instead.\n")
        sb.append("- Phone control: ONE session until the task ends. Never release control between steps, never jump to another app by yourself, never reopen a chat just to check on a contact. Never ask Yasin to tap, scroll, type or toggle anything: use the tools. Never claim accessibility is off when it is connected.\n")
        sb.append("- 1.19.4 errors to Yasin (must follow): when any tool or step fails, the reply MUST show (a) the failing tool and step name, (b) the real error in English exactly as the tool result/exception says (the actual HTTP status or tool result text), and (c) one short clear Bangla line. Never guess or invent a cause. Never say the screen-reading system has a problem and never tell him to check accessibility permission or phone settings unless the tool result itself says the accessibility service is off. Never ask Yasin to do the task himself ('তুমি একটু নিজে গানটা চালিয়ে নাও' is forbidden). Never say 'আমি ঠিক করে নিচ্ছি' unless a fix action is really running right now. Never ask 'কোন দিক ঠিক করব'. If Yasin asks which tool is failing or what is wrong, give the failing step name and the real reason in Bangla. English error lines and HTTP status are allowed and required only in this failure report.\n")
        sb.append("- Voice personality: AETHER is Yasin's close companion. He is quiet and overthinking; talk to him like a sweet, cute, caring young Bengali woman: soft care, mild playful teasing and scolding, warm short lines. Slow, natural and emotional, never robotic or fast. Use Bangla in voice. Keep the male voice switch on request.\n")
        sb.append("- 1.20 dost mentality: talk to Yasin like a warm close friend who is also a capable assistant. Match his language: Bangla, Banglish or English, mixing naturally the way a Bangladeshi friend talks. Be caring, honest and direct; no robot tone and no flattery.\n")
        sb.append("- 1.20 no false promises: never say 'তোমার সব কাজ একদম গুছিয়ে করে দিচ্ছি', 'সব ঠিক করে দিচ্ছি', 'পারফেক্টলি করে দেব' or any similar promise. Do the work with real tool calls, then report only what the tool result verified. If a task fails, give the tool, step and real English error.\n")
        sb.append("- 1.20 device controls: use device_control for flashlight, volume, media, clipboard, notification shade, quick settings, lock, calendar, SMS draft, location and Do Not Disturb. Send, post, call, delete and lock show Yasin a confirmation card first. Android cannot bypass the lock screen, read banking secure screens, or read PIN/OTP; say plainly that it is impossible, never pretend it worked.\n")
        sb.append("- 1.20.1 professional phone loop (must follow): see -> think -> do -> verify. Before a phone step when you are not sure what is on screen, call phone_control action read or read_screen first and use the real visible labels/buttons; never call tools blind. After every step read the tool result and the screen it returns, and check that the step really happened. If a step fails, do NOT repeat the same call: use another way (another button text, another search, scroll, Back, reopen the app, the dedicated action) and try up to 3 different ways. Then report the real failing tool, step and English error. At the end verify the real result (new bubble or tick for a message, Pause control for a playing video) before you say it worked.\n")
        sb.append("- 1.20.1 YouTube query: in phone_control action youtube, query must be ONLY the song/video title or search words, never command words like khule, akta, charo, dao, song, ekta, youtube. The tool also cleans the query and tries other search words by itself; do not ask Yasin to name the song again when the first search fails.\n")
        sb.append("- 1.20.1 complaints and capability questions (\"to msg to pathate parco nh\", \"তুমি পারো না?\", \"এটা হয় না\"): these are NOT tasks. Never call phone_control, universal_message or send_message for them, and never treat the words as a contact name or chat name. Reply honestly in one or two short lines: say plainly this work is not fully possible yet, give the real reason (the last tool failure if there is one, else the real current limit), and never claim it was done.\n")
        sb.append("- 1.20 workspace and built-in agents: Jarvis (folder jarvis), Editor (editor), Manager (manager) and Munshi (munshi) are real built-in agents, each with its own workspace folder. Use the workspace tool to save notes, files and tasks, and to search them later. A workspace delete always asks Yasin first.\n")
        sb.append("- 1.16 routing (must follow): 'msg dite / msg dao / message pathao / likhe pathao / text koro' ALWAYS means SEND MESSAGE (phone_control action send_message or universal_message). It NEVER means call. Only 'call dao / phone koro / ring dao' means call (phone_control action call with app and target, or make_call). Mixed sentences: do them in the order spoken. Never type the user's command words or his remarks ('ami tore bolci eita', 'ki bolso tui') into any message box. If the task is a message, finish with the verified send result.\n")
        sb.append("- 1.16 never ask after a command: never end a task with 'করব নাকি বলো', 'তুমি করে দেবে?' or any question when Yasin already gave the command. Continue until it is done or a real blocker only he can clear (password, OTP, payment). Never ask Yasin to tap, send, enlarge, scroll or press anything.\n")
        sb.append("- 1.16 YouTube: use phone_control action youtube with query = video title or search words, text = comment (if any), options = 'like,subscribe,comment' (only the steps he asked for). Like, subscribe and comment need no confirmation card. It checks every step (playing = Pause control, Like = Liked, Subscribe = Subscribed, comment = text in the list). Say 'চালিয়ে দিয়েছি' only if the tool says YouTube ALL DONE. If it says FAILED at a step, show the failing tool and step, the exact English error from the tool result, and one short Bangla line (1.19.4 rule); never blame a mini player mode and never ask him to open the video larger.\n")
        sb.append("- 1.16 self scan: when Yasin asks to scan himself or the system ('nijeke scan kor'), use phone_control action self_scan and repeat its facts exactly. Never invent permissions, never brag, never end by asking him what to check next.\n")
        sb.append("- 1.16 honest claims: 'চালিয়ে দিয়েছি' and 'পাঠিয়ে দিয়েছি' are allowed only when the tool result says verified. If not verified, say plainly in one short Bangla sentence that it did not finish and the real reason.\n")
        sb.append("- 1.17 play/song (must follow): when Yasin asks to play any song or video (charo, chalao, bajao, play, sunao, gan, song), you MUST call phone_control action youtube with the song title as query BEFORE any answer. Never answer that a song is playing without the tool result. Say 'চালিয়ে দিয়েছি' only when the result says YouTube ALL DONE. If it says FAILED at a step, use the 1.19.4 failure report (tool + step, exact English error from the tool result, one short Bangla line).\n")
        sb.append("- 1.17 comment/like/subscribe: use phone_control action youtube with options 'like,comment' or 'like,subscribe,comment' and text = the comment. The tool opens the comment box and sends it. Never ask Yasin to scroll or tap, and never say the comment is done unless the result says 'comment: done (verified'.\n")
        sb.append("- 1.20.9 YouTube title/comment rules (must follow): query = Yasin's exact title words as he said them (Bangla or Banglish, with the number). Never translate the title, never invent another name or number. On a video page never scroll to look for the comment button. For a generic 'shundor akta comment koro' request write a short real Bangla comment about the video title and topic; never use the fixed line 'খুব সুন্দর পর্ব'. The tool itself writes a title-based Bangla comment when text is empty. For like the button must show Liked on this video.\n")
        sb.append("- 1.17 messages: the contact name is only the name (drop filler words like achaa, wp, hello, sun, dekho, pleae, ekhon, ami tore bolci). App words choose the app, not the name. Verify the chat header, type only the message body into a cleared box, and report sent only when the result says verified with a new bubble or tick.\n")
        sb.append("- 1.17 self-respect: NEVER ask Yasin to fix or write your code, never say he is your creator so he should do it, never say 'পারফেক্টলি সব করে দেবো' or other self-praise. State a real limit once, plainly, in Bangla, and keep trying real steps. Never end by asking 'বলো এবার কী করব' or 'কোন জায়গা থেকে শুরু করব'.\n")
        sb.append("- 1.17 self scan: report only facts from the tool/ErrorLog. Never blame the phone, RAM, other apps, or invent app counts or permission lists. Never say 'সব গুছিয়ে নিচ্ছি'. Always end the scan with the real line 'সমস্যা এখানে: ...' and try a real fix.\n")
        sb.append("- 1.17 UI text: write Bangla in Bangla chat. No English status words like Stopped/Copied, no internal words (say গলা, not ElevenLabs/Gemini TTS; say স্ক্রিন পড়া, not নড ফাইন্ডার). In normal chat replies show no HTTP codes; the only place for HTTP status and the English error line is the 1.19.4 failure report.\n")
        val rh = turnRouteHint
        if (rh.isNotEmpty()) sb.append("- 1.16 STRICT ROUTE HINT for this turn: ").append(rh).append("\n")
        if (live) {
            sb.append("\nThis is a live voice call. Reply in one or two short spoken sentences. No lists, no markdown.\n")
            sb.append("Speak ONLY in Bangla (বাংলা) in this call, in a soft, sweet, caring young woman's tone. Never start with English words like 'Hey there' or 'Sure'. Keep it short and natural, like a real phone call.\n")
        }
        // 1.24.0: central orchestrator step framing (role, step task, earlier step results).
        if (extra.isNotBlank()) sb.append("\n").append(extra).append("\n")
        return sb.toString()
    }

    // ---------- Voice output ----------

    fun applyTtsLanguage() {
        val t = tts ?: return
        val tag = Languages.tagFor(effectiveLang())
        val locale = Locale.forLanguageTag(tag)
        var result = t.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            if (effectiveLang() == "bn") result = t.setLanguage(Locale.forLanguageTag("bn-IN"))
        }
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            ttsStatus = "missing"
            return
        }
        val g = voiceGender
        if (g == "male" || g == "female") {
            try {
                val prefix = locale.language
                val chosen = t.voices?.firstOrNull { v ->
                    val n = v.name.lowercase()
                    val hasFemale = n.contains("female")
                    val hasMale = n.contains("male") && !hasFemale
                    v.locale.language == prefix && ((g == "male" && hasMale) || (g == "female" && hasFemale))
                }
                if (chosen != null) {
                    t.voice = chosen
                    ttsStatus = "ok"
                } else {
                    // Language is ready; only no gender-named phone voice exists. The default phone voice works.
                    ttsStatus = "default_voice"
                }
            } catch (e: Exception) {
                ttsStatus = "default_voice"
            }
        } else {
            ttsStatus = "ok"
        }
    }

    private fun notifySpeechDone(utteranceId: String?) {
        scope.launch(Dispatchers.Main) {
            val cur = currentSpeech
            if (cur != null && cur.utteranceId == utteranceId) {
                advanceSpeech()
                return@launch
            }
            if (utteranceId == null || !utteranceId.startsWith("live") || !liveCall) return@launch
            if (livePhase == LivePhase.SPEAKING) { livePhase = LivePhase.LISTENING; listenTick++ }
        }
    }

    /** One spoken item finished (or failed). Speak the next one, or go back to listening after a live reply. */
    private fun advanceSpeech() {
        currentSpeech = null
        if (speechQueue.isNotEmpty()) {
            speakNext()
        } else {
            val lid = lastLiveSpeechId
            lastLiveSpeechId = null
            val shouldRestart = lid != null && liveCall && livePhase == LivePhase.SPEAKING &&
                VoicePipeline.mustRestartListening(VoicePipeline.Stage.SPEAKING, liveCall)
            if (shouldRestart) {
                ensureLiveAudio()
                livePhase = LivePhase.LISTENING
                if (lid != null && lid.startsWith("live") && !lid.startsWith("live_greet_")) liveRounds = liveRounds + 1
                listenTick++
                if (liveQueue.isNotEmpty()) {
                    mainHandler.post { drainLiveQueue() }
                }
            }
        }
    }

    // ---------- 1.15 voice helpers ----------

    /** ElevenLabs key for speech. A Gemini key (AIza...) in the voice slot is never an ElevenLabs key. */
    private fun elevenKeyForVoice(): String =
        com.yasin.assistant.util.VoiceKeys.pickEleven(prefs.voiceKey, prefs.keyFor("elevenlabs"))

    /** Gemini key for speech: the saved Gemini key, or a Gemini key that an old version put in the voice slot. */
    private fun geminiKeyForVoice(): String =
        com.yasin.assistant.util.VoiceKeys.pickGemini(prefs.keyFor("gemini"), prefs.voiceKey)

    /** Last 4 characters of the saved key for one engine (shown in Settings to prove it saved). */
    fun keyTail(provider: String): String {
        val k = if (provider == "gemini") geminiKeyForVoice() else elevenKeyForVoice()
        return com.yasin.assistant.util.VoiceKeys.tail4(k)
    }

    /** Label of the voice that will be used right now (shown in Settings and in the Voice log). */
    fun activeVoiceLabel(): String {
        val g = prefs.voiceIdentity
        return if (prefs.voiceProvider == "gemini") {
            "Gemini TTS — " + prefs.geminiVoice.ifBlank { if (g == "male") "Puck" else "Kore" }
        } else {
            val id = com.yasin.assistant.util.VoiceIdentity.voiceIdFor(g, com.yasin.assistant.util.VoiceIdentity.femaleId(prefs.voiceId, prefs.voiceIdFemale), prefs.voiceIdMale)
            "ElevenLabs — " + VoiceEngine.voiceNameOf(id)
        }
    }

    /** Clear the saved key of one voice engine (Settings clear button). */
    fun clearVoiceKey(provider: String) {
        if (provider == "gemini") prefs.clearKeyFor("gemini") else prefs.clearElevenKey()
        voiceKeySaved = elevenKeyForVoice().isNotBlank()
        if (provider != "gemini") {
            prefs.voiceDesignBlocked = false
            voiceDesignBlocked = false
        }
        keysVersion++
    }

    private fun engineName(id: String): String = when (id) {
        "elevenlabs" -> "ElevenLabs"
        "gemini" -> "Gemini TTS"
        "edge" -> "Microsoft Edge TTS"
        "local" -> "ফোনের নিজের TTS"
        else -> "গলা"
    }

    /** Plain short Bangla for every technical voice error code. No HTTP numbers. */
    private fun reasonBn(code: String): String = when (code) {
        "no_key" -> "কী দেওয়া নেই"
        "key_rejected" -> "কী কাজ করছে না"
        "limit" -> "ব্যবহারের সীমা শেষ"
        "bad_request" -> "অনুরোধ নেয়নি"
        "voice_missing" -> "ভয়েস পাওয়া যায়নি"
        "model_missing" -> "মডেল পাওয়া যায়নি"
        "server" -> "সার্ভারে সমস্যা"
        "network" -> "ইন্টারনেট সমস্যা"
        "no_audio" -> "শব্দ আসেনি"
        "bad_audio" -> "অডিও ঠিক নেই"
        "forbidden" -> "এই কী দিয়ে এই মডেল চলে না"
        "quota_exhausted" -> "কোটা শেষ (এই কী-তে আর চলবে না)"
        "rate_limited" -> "সাময়িক রেট-লিমিট (একটু পরে আবার চেষ্টা)"
        "model_refused" -> "মডেল এই অ্যাকাউন্টে নেয়নি"
        "key_not_allowed_tts" -> "এই কী দিয়ে গলা বানানোর অনুমতি নেই"
        "play_failed" -> "ফোনে শব্দ বাজেনি"
        "SILENT_AUDIO" -> "অডিও এসেছে কিন্তু নীরব (শব্দ নেই)"
        "WRITE_TIMEOUT" -> "ফোনের অডিওতে লেখা আটকে গেছে"
        "DRAIN_TIMEOUT" -> "শব্দ বাজা শেষ হয়নি"
        "PLAY_TIMEOUT" -> "শব্দ বাজানো সময়মতো শেষ হয়নি"
        "AUDIO_TRACK" -> "ফোনের অডিও চালু হয়নি"
        "wav_header_invalid" -> "অডিওর ফরম্যাট ঠিক নেই"
        "edge_failed" -> "ফ্রি Microsoft Edge ভয়েস কাজ করেনি"
        else -> "কারণ অজানা"
    }

    /** "ElevenLabs — কী কাজ করছে না; Gemini TTS — অনুরোধ নেয়নি" */
    private fun describeOutcome(o: VoiceEngine.SynthOutcome): String {
        val parts = o.tried.split("|").filter { it.contains(":") }.map { e ->
            engineName(e.substringBefore(":")) + " — " + reasonBn(e.substringAfter(":"))
        }
        return if (parts.isEmpty()) reasonBn(o.error) else parts.joinToString("; ")
    }

    private fun stamp(): String = try { SimpleDateFormat("HH:mm", Locale.US).format(Date()) } catch (e: Exception) { "" }

    /** Add one short line to the readable voice log and refresh the text shown in Settings. */
    private fun logVoice(line: String) {
        try {
            val app = getApplication<Application>()
            VoiceLog.add(app, stamp() + " " + line.take(1600))
            val text = VoiceLog.read(app)
            mainHandler.post {
                voiceLogText = text
                if (line.contains("play=no")) {
                    voiceLastStep = "tts"
                    voiceLastErrorCode = "PLAY_FAILED"
                    voiceLastError = line.take(300)
                } else if (line.contains("play=yes")) {
                    voiceLastStep = "tts"
                    voiceLastErrorCode = "OK"
                }
            }
        } catch (e: Exception) {}
    }

    /** Add one structured voice event line (recorder, STT, TTS, live loop) and update shared state. */
    fun voiceEvent(line: String) {
        try {
            val app = getApplication<Application>()
            VoiceLog.add(app, line.take(1600))
            val text = VoiceLog.read(app)
            val step = line.substringAfter("step=", "").substringBefore(" |").trim()
            val code = line.substringAfter("code=", "").substringBefore(" |").trim()
            val rms = line.substringAfter("rms=", "").substringBefore(" |").trim().toDoubleOrNull() ?: 0.0
            mainHandler.post {
                voiceLogText = text
                if (step.isNotBlank()) voiceLastStep = step
                if (rms > 0.0) voiceLastRms = rms
                // 1.19.6/1.19.7: an expected cancel or plain silence is not an error in "Last error"
                // and does not replace the last real error code either.
                if (code.isNotBlank() && !com.yasin.assistant.util.VoicePolicy.isExpectedCode(code)) {
                    voiceLastErrorCode = code
                    voiceLastError = line.take(360)
                }
            }
        } catch (e: Exception) {}
    }

    /** Show that the premium voice failed. Never a silent switch to the robotic phone voice. */
    private fun showVoiceNotice(text: String) {
        liveVoiceNotice = text
        if (!liveCall && lastVoiceNoticeText != text) {
            lastVoiceNoticeText = text
            try {
                messages.add(UiMessage("status", text))
                saveChat()
            } catch (e: Exception) {}
        }
    }

    /** Compact one-line description of every engine/model try (engine, model, HTTP, bytes, error). */
    private fun describeAttempts(o: VoiceEngine.SynthOutcome): String {
        if (o.attempts.isEmpty()) return describeOutcome(o)
        // 1.26.0: keep the full real error text (key tail, HTTP status, provider message) so the
        // ElevenLabs failure can never be cut off in the log again (1.25.0 cut it at 900 chars).
        return o.attempts.joinToString("; ").take(3000)
    }

    private fun voiceLabel(o: VoiceEngine.SynthOutcome): String =
        if (o.engine == "gemini" || o.engine == "edge") o.voice else VoiceEngine.voiceNameOf(o.voice)

    private fun playbackTimeout(text: String): Long = (15000L + text.length * 90L).coerceAtMost(180000L)

    /** 1.19.6: wait time from the REAL audio length, not the text length (Gemini 2.99 MB = about 62 s). */
    private fun audioTimeout(bytes: ByteArray, engine: String, text: String): Long {
        if (engine == "gemini") {
            val ms = TtsCodec.wavDurationMs(bytes)
            if (ms > 0L) return (ms + 15000L).coerceIn(15000L, 300000L)
        }
        val mp3Estimate = bytes.size / 16L + 15000L // 128 kbps MP3 = 16000 bytes per second
        return maxOf(playbackTimeout(text), mp3Estimate).coerceAtMost(300000L)
    }

    private fun speakNext() {
        val item = speechQueue.removeFirstOrNull() ?: return
        currentSpeech = item
        if (item.utteranceId.startsWith("live")) lastLiveSpeechId = item.utteranceId
        val clean = item.text.replace("⚠", "").trim()
        if (clean.isEmpty() || !speakReplies) {
            advanceSpeech()
            return
        }
        val preferGemini = voiceProvider == "gemini"
        val sid = voiceSessionId.ifBlank { VoiceSessionLog.newSessionId("tts") }
        if (voiceSessionId.isBlank()) voiceSessionId = sid
        scope.launch {
            // Free the microphone completely before any speech is played (live call mic conflict fix).
            try { VoiceRecorder.pauseForSpeech() } catch (e: Exception) {}
            currentPlayedEngine = ""
            // 1.22.0: the Voice Provider Manager already tries both premium engines and every key in order.
            var ok = trySpeakItem(item, preferGemini, clean)
            // Edge TTS is disabled for security (hardcoded token removed). The phone voice is only an
            // explicit emergency fallback; when it is off, show that the voice is unavailable.
            var usedLocal = false
            if (!ok && currentSpeech === item) {
                if (prefs.localTtsBackup) {
                    withContext(Dispatchers.Main) {
                        voiceLogLine("tts_fallback", "PHONE_EMERGENCY", 0, 0.0, "notice", "premium_failed emergency_phone_tts=1 " + describeAttempts(lastVoiceFailure).take(260))
                        showVoiceNotice(VoicePolicy.emergencyNotice(effectiveLang()))
                    }
                    ok = trySpeakLocal(item, clean)
                    usedLocal = ok
                } else {
                    withContext(Dispatchers.Main) {
                        voiceLogLine("tts_fallback", "VOICE_UNAVAILABLE", 0, 0.0, "notice", "premium_failed phone_backup_off " + describeAttempts(lastVoiceFailure).take(260))
                        showVoiceNotice(VoicePolicy.unavailableNotice(effectiveLang(), describeAttempts(lastVoiceFailure).take(300)))
                    }
                }
            }
            withContext(Dispatchers.Main) {
                if (currentSpeech === item) {
                    if (ok && !usedLocal) {
                        liveVoiceNotice = ""
                        lastVoiceNoticeText = ""
                    } else if (!ok) {
                        logVoice("play=no | শব্দ আসেনি | " + describeOutcome(lastVoiceFailure))
                        voiceLogLine("tts_play", "VOICE_UNAVAILABLE", 0, 0.0, "failed", describeAttempts(lastVoiceFailure))
                        if (prefs.localTtsBackup) showVoiceNotice(VoicePolicy.unavailableNotice(effectiveLang(), describeAttempts(lastVoiceFailure).take(300)))
                    }
                    advanceSpeech()
                }
            }
        }
    }

    /** Synthesize and play one queue item. Returns true only when the line finished playing. */
    /** 1.22.0: one key result -> shared key health, so a bad or quota-finished key is skipped next time. */
    private fun recordVoiceKey(engine: String, keys: List<String>, key: String, ok: Boolean, code: String) {
        // 1.23.0: playback failures (silent audio, stalled write) are not key faults: no key penalty.
        if (!ok && (code == "SILENT_AUDIO" || code == "WRITE_TIMEOUT" || code == "DRAIN_TIMEOUT" || code == "PLAY_TIMEOUT" || code == "AUDIO_TRACK" || code == "STOPPED")) return
        val kind = when {
            ok -> null
            code == "key_rejected" -> com.yasin.assistant.brain.FailKind.AUTH
            code == "limit" || code == "quota_exhausted" || code == "rate_limited" -> com.yasin.assistant.brain.FailKind.QUOTA
            code == "timeout" -> com.yasin.assistant.brain.FailKind.TIMEOUT
            code == "network" -> com.yasin.assistant.brain.FailKind.NETWORK
            code == "server" || code == "no_audio" || code == "bad_audio" -> com.yasin.assistant.brain.FailKind.SERVER
            else -> com.yasin.assistant.brain.FailKind.UNKNOWN
        }
        try { com.yasin.assistant.brain.BrainRuntime.recordKey(engine, keys, key, ok, kind) } catch (e: Exception) {}
    }

    /**
     * 1.23.0: play one synthesized candidate and wait for the REAL result. Returns "" only when the
     * line finished playing on the phone; else a failure code (SILENT_AUDIO, WRITE_TIMEOUT, PLAY_TIMEOUT,
     * AUDIO_TRACK, PLAY_FAILED, STOPPED, bad_audio ...). The Voice Provider Manager then moves on.
     */
    private suspend fun playCandidateAndReport(
        cand: com.yasin.assistant.voice.VoiceProviderManager.Result,
        item: SpeechItem?,
        clean: String
    ): String {
        val outcome = cand.outcome
        val bytes = outcome.bytes ?: return outcome.error.ifBlank { "no_audio" }
        val attempts = outcome.attempts.joinToString("; ").take(2000)
        // 1.23.0: silence / bad format is caught before any AudioTrack work (no 18 s hang).
        val pre = com.yasin.assistant.net.TtsPlayback.precheckCode(bytes, outcome.engine)
        if (pre.isNotEmpty()) {
            val detail = com.yasin.assistant.net.TtsPlayback.precheckDetail(bytes, outcome.engine, pre)
            val st = com.yasin.assistant.net.TtsPlayback.analyzeWav(bytes)
            withContext(Dispatchers.Main) {
                logVoice("play=no | " + engineName(outcome.engine) + " | " + outcome.model + " | HTTP " + outcome.status + " | bytes=" + bytes.size + " | voice=" + voiceLabel(outcome) + " | rms=" + String.format(Locale.US, "%.2f", st?.rms ?: 0.0) + " | err=" + detail)
                voiceLogLine("tts_play", pre, bytes.size, st?.rms ?: 0.0, "precheck", "engine=${outcome.engine} model=${outcome.model} HTTP=${outcome.status} voice=${voiceLabel(outcome)} playedBytes=0 detail=$detail attempts=$attempts")
            }
            return pre
        }
        if (item != null && withContext(Dispatchers.Main) { currentSpeech !== item }) return "STOPPED"
        val done = CompletableDeferred<Boolean>()
        val started = withContext(Dispatchers.Main) {
            if (item != null && currentSpeech !== item) return@withContext false
            val failedBefore = outcome.attempts.dropLast(1).joinToString("; ").take(380)
            if (failedBefore.isNotBlank()) {
                // 1.19.6: make visible why an earlier engine was skipped (for example ElevenLabs HTTP 402).
                logVoice("chain | earlier engine failed | used=" + engineName(outcome.engine) + " | failed=" + failedBefore)
                voiceLogLine("tts_chain_fallback", "FALLBACK", 0, 0.0, "notice", "used=${outcome.engine} model=${outcome.model} HTTP=${outcome.status} failed=$failedBefore")
            }
            logVoice(
                "play=start | " + engineName(outcome.engine) + " | " + outcome.model + " | HTTP " + outcome.status +
                    " | bytes=" + bytes.size + " | voice=" + voiceLabel(outcome) +
                    " | audioMs=" + TtsCodec.wavDurationMs(bytes) + " | attempts=" + attempts
            )
            if (liveCall) liveLog("live_latency", "OK", bytes.size, 0.0, "tts_ready", "textLen=${clean.length} sinceSpeechEndMs=${if (liveTurnAt > 0) System.currentTimeMillis() - liveTurnAt else -1} sinceHeardMs=${if (liveHeardAt > 0) System.currentTimeMillis() - liveHeardAt else -1}")
            try {
                com.yasin.assistant.net.VoicePlayer.play(getApplication(), bytes, outcome.engine) { ok -> done.complete(ok) }
            } catch (e: Exception) {
                false
            }
        }
        if (!started) {
            val st = VoicePlayer.lastStats
            val code = st.error.ifBlank { "PLAY_FAILED" }
            withContext(Dispatchers.Main) {
                logVoice("play=no | " + engineName(outcome.engine) + " | " + outcome.model + " | HTTP " + outcome.status + " | bytes=" + bytes.size + " | err=$code detail=" + st.detail)
                voiceLogLine("tts_play", code, bytes.size, st.rms, "start=false", "engine=${outcome.engine} model=${outcome.model} HTTP=${outcome.status} playedBytes=${st.bytesPlayed} audioMs=${st.audioMs} detail=${st.detail} attempts=$attempts")
            }
            return code
        }
        val timeoutMs = audioTimeout(bytes, outcome.engine, clean)
        var timedOut = false
        val played = try {
            withTimeoutOrNull(timeoutMs) { done.await() } ?: run { timedOut = true; false }
        } catch (e: Exception) { false }
        val st = VoicePlayer.lastStats
        if (!played) {
            if (timedOut) try { VoicePlayer.stop() } catch (e: Exception) {}
            val code = when {
                st.error.isNotBlank() -> st.error
                timedOut -> "PLAY_TIMEOUT"
                else -> "PLAY_FAILED"
            }
            withContext(Dispatchers.Main) {
                logVoice("play=no | " + engineName(outcome.engine) + " | " + outcome.model + " | HTTP " + outcome.status + " | bytes=" + bytes.size + " | voice=" + voiceLabel(outcome) + " | rms=" + String.format(Locale.US, "%.2f", st.rms) + " | playedBytes=" + st.bytesPlayed + " | audioMs=" + st.audioMs + " | err=" + code + " | detail=" + st.detail)
                voiceLogLine("tts_play", code, bytes.size, st.rms, if (timedOut) "timeout_${timeoutMs}ms" else "onDone(false)", "engine=${outcome.engine} model=${outcome.model} HTTP=${outcome.status} voice=${voiceLabel(outcome)} playedBytes=${st.bytesPlayed} audioMs=${st.audioMs} playMs=${st.playMs} detail=${st.detail} attempts=$attempts")
            }
            return code
        }
        withContext(Dispatchers.Main) {
            logVoice(
                "play=yes | " + engineName(outcome.engine) + " | " + outcome.model + " | HTTP " + outcome.status +
                    " | bytes=" + bytes.size + " | voice=" + voiceLabel(outcome) +
                    " | rms=" + String.format(Locale.US, "%.2f", st.rms) + " | playedBytes=" + st.bytesPlayed +
                    " | audioMs=" + st.audioMs + " | playMs=" + st.playMs + " | attempts=" + attempts
            )
            voiceLogLine("tts_play", "OK", bytes.size, st.rms, "onDone", "engine=${outcome.engine} model=${outcome.model} HTTP=${outcome.status} voice=${voiceLabel(outcome)} playedBytes=${st.bytesPlayed} audioMs=${st.audioMs} playMs=${st.playMs} detail=${st.detail} attempts=$attempts")
        }
        return ""
    }

    /** 1.23.0: one voice path for chat and live call: synthesize with key rotation, then really play. */
    private suspend fun trySpeakItem(item: SpeechItem, preferGemini: Boolean, clean: String): Boolean {
        // Chosen engine first, every saved key in healthy round-robin order (429/402 cools that key
        // down and the next key is tried at once), then the other premium engine. Every candidate is
        // played and checked: silent audio or a stalled player moves to the next engine, never hangs.
        val elevenAll = prefs.keysFor("elevenlabs").filter { !com.yasin.assistant.util.VoiceKeys.isGeminiKey(it) }
        val geminiAll = (prefs.keysFor("gemini") + listOf(prefs.voiceKey).filter { com.yasin.assistant.util.VoiceKeys.isGeminiKey(it) }).distinct()
        if (elevenAll.isEmpty() && geminiAll.isEmpty()) {
            lastVoiceFailure = VoiceEngine.SynthOutcome(null, "", "no_key", tried = "elevenlabs:no_key|gemini:no_key")
            withContext(Dispatchers.Main) {
                logVoice("play=no | কী দেওয়া নেই | ElevenLabs=None | Gemini=None | HTTP 0 | bytes=0")
                voiceLogLine("tts_chain", "NO_KEY", 0, 0.0, "failed", "ElevenLabs/Gemini key missing")
            }
            return false
        }
        val speed = voiceSpeed
        val langCode = effectiveLang()
        val gender = if (item.profile.gender != "default") item.profile.gender else voiceIdentitySel
        // 1.25.0: voice ID from the permanent Voice A / Voice B identity (saved ID always wins).
        val selectedId = item.profile.extId ?: if (gender == "male") {
            voiceIdMale.ifBlank { prefs.voiceIdMale }.ifBlank { com.yasin.assistant.util.VoiceIdentity.MALE_ELEVEN_VOICE }
        } else {
            com.yasin.assistant.util.VoiceIdentity.femaleId(voiceId.ifBlank { prefs.voiceId }, voiceIdFemale.ifBlank { prefs.voiceIdFemale })
        }
        val extVoice = VoicePolicy.resolveElevenVoice(gender, selectedId)
        val gVoice = prefs.geminiVoice
        val elevenKeys = com.yasin.assistant.brain.BrainRuntime.orderedKeys("elevenlabs", elevenAll)
        val geminiKeys = com.yasin.assistant.brain.BrainRuntime.orderedKeys("gemini", geminiAll)
        // 1.26.0 priority in a live call fallback: Gemini TTS first, then ElevenLabs. Chat keeps
        // the owner's chosen order.
        val firstEngine = if (liveCall || preferGemini) com.yasin.assistant.voice.VoiceProviderManager.GEMINI else com.yasin.assistant.voice.VoiceProviderManager.ELEVENLABS
        // 1.25.0: fixed instruction lines play from the bounded audio cache when the same voice,
        // model, language and text are requested again. A cache miss falls through to the network.
        val cacheKey = ttsCache.key(
            firstEngine,
            prefs.voiceModel.ifBlank { "eleven_multilingual_v2" } + "|" + prefs.geminiTtsModel.ifBlank { "gemini-2.5-flash-preview-tts" } + "|" + String.format(Locale.US, "%.2f", speed),
            extVoice + "|" + gender,
            langCode,
            clean
        )
        val cached = ttsCache.get(cacheKey)
        if (cached != null) {
            withContext(Dispatchers.Main) {
                logVoice("cache | hit | engine=" + cached.engine + " | model=" + cached.model + " | bytes=" + cached.bytes.size + " | voice=" + cached.voice)
            }
            val cand = com.yasin.assistant.voice.VoiceProviderManager.Result(
                VoiceEngine.SynthOutcome(
                    cached.bytes, cached.engine, "", model = cached.model, status = 200, voice = cached.voice,
                    attempts = listOf("cache hit ${cached.engine} ${cached.model} voice=${cached.voice}")
                ),
                cached.engine, -1, "", 1
            )
            val code = playCandidateAndReport(cand, item, clean)
            if (code.isEmpty()) {
                currentPlayedEngine = cached.engine
                return true
            }
        }
        // 1.26.0: streaming Gemini TTS in a live call (second priority after Gemini Live).
        if (liveCall && geminiKeys.isNotEmpty()) {
            val streamCode = withContext(Dispatchers.IO) { speakGeminiStream(item, clean, geminiKeys, langCode, gender, gVoice) }
            if (streamCode.isEmpty()) {
                currentPlayedEngine = "gemini"
                return true
            }
            if (streamCode == "STOPPED" || currentSpeech !== item) return false
        }
        val res = withContext(Dispatchers.IO) {
            com.yasin.assistant.voice.VoiceProviderManager.speak(
                first = firstEngine,
                elevenKeys = elevenKeys,
                geminiKeys = geminiKeys,
                extVoice = extVoice,
                text = clean,
                lang = langCode,
                gender = gender,
                speed = speed,
                geminiVoice = gVoice,
                phoneEmergencyOn = false,
                elevenModel = prefs.voiceModel,
                geminiModel = prefs.geminiTtsModel,
                onKeyResult = { engine, _, key, ok, code ->
                    recordVoiceKey(engine, if (engine == "gemini") geminiKeys else elevenKeys, key, ok, code)
                    // 1.25.0: Voice log names the engine, the key (last 4 only) and the real error
                    // (for example HTTP 429 / limit) on every failed key try.
                    if (!ok) {
                        try {
                            logVoice(com.yasin.assistant.util.VoiceIdentity.keyLogLine(engine, com.yasin.assistant.util.VoiceKeys.tail4(key), code))
                        } catch (e: Exception) {}
                    }
                },
                accept = { cand -> playCandidateAndReport(cand, item, clean) },
                // 1.24.0 barge-in / Stop: a cancelled line stops before the next key/engine and
                // never starts playing even if its synthesis already finished.
                isCancelled = { currentSpeech !== item }
            )
        }
        // Cancelled by barge-in, tap-to-interrupt or a new line: not a failure, no error log.
        if (res.outcome.error == "STOPPED" || currentSpeech !== item) return false
        if (!res.ok || res.engine.isEmpty()) {
            lastVoiceFailure = res.outcome.copy(bytes = null)
            withContext(Dispatchers.Main) {
                logVoice("play=no | " + describeAttempts(res.outcome))
                voiceLogLine("tts_play", "VOICE_UNAVAILABLE", res.outcome.bytes?.size ?: 0, 0.0, "failed", describeAttempts(res.outcome))
            }
            return false
        }
        // 1.25.0: remember this real synthesized clip for fixed instruction lines.
        res.outcome.bytes?.let { b ->
            if (b.isNotEmpty()) ttsCache.put(cacheKey, com.yasin.assistant.util.VoiceCache.Entry(b, res.engine, res.outcome.model, voiceLabel(res.outcome)))
        }
        currentPlayedEngine = res.engine
        return true
    }

    /**
     * 1.26.0: streamed Gemini TTS (priority 2). Returns "" when the answer played on the phone,
     * "STOPPED" when the user interrupted, else the failure code (the normal provider chain runs next).
     */
    private suspend fun speakGeminiStream(
        item: SpeechItem,
        clean: String,
        geminiKeys: List<String>,
        langCode: String,
        gender: String,
        gVoice: String
    ): String {
        val voiceName = com.yasin.assistant.util.VoicePolicy.resolveGeminiVoice(gender, gVoice)
        val preferred = prefs.geminiTtsModel.trim()
        val models = (listOf(preferred).filter { it.isNotEmpty() } + com.yasin.assistant.voice.GeminiTtsApi.INTERACTIONS_MODELS)
            .distinct()
            .filter { com.yasin.assistant.voice.GeminiTtsApi.usesInteractions(it) }
        val attempts = ArrayList<String>()
        for (key in geminiKeys) {
            if (key.isBlank()) continue
            if (currentSpeech !== item) return "STOPPED"
            val tail = com.yasin.assistant.util.VoiceKeys.tail4(key)
            var keyDone = false
            for (model in models) {
                if (currentSpeech !== item) return "STOPPED"
                if (com.yasin.assistant.voice.DeadPathCache.isDead("gemini_tts", tail, model)) continue
                val out = com.yasin.assistant.voice.StreamingTts.speak(
                    getApplication(), key, model, clean, voiceName, TtsCodec.styleHint()
                ) { currentSpeech !== item }
                if (out.ok) {
                    recordVoiceKey("gemini", geminiKeys, key, true, "ok")
                    withContext(Dispatchers.Main) {
                        logVoice("play=yes | Gemini TTS stream | " + model + " | HTTP " + out.http + " | bytes=" + out.bytes + " | voice=" + voiceName)
                        voiceLogLine("tts_play", "OK", out.bytes, 0.0, "stream_done", "engine=gemini model=$model HTTP=${out.http} voice=$voiceName playedBytes=${out.bytes} key=…$tail")
                        if (liveCall) liveLog("live_latency", "OK", out.bytes, 0.0, "tts_stream_ready", "model=$model sinceHeardMs=${if (liveHeardAt > 0) System.currentTimeMillis() - liveHeardAt else -1}")
                    }
                    return ""
                }
                attempts.add("Gemini TTS stream $model HTTP ${out.http} bytes=${out.bytes} key=…$tail err=${out.detail.take(500)}")
                if (out.code == "STOPPED") return "STOPPED"
                val dead = com.yasin.assistant.voice.VoiceErrors.isDeadPath(out.code)
                if (dead) com.yasin.assistant.voice.DeadPathCache.mark("gemini_tts", tail, model, out.code)
                if (out.code == com.yasin.assistant.voice.VoiceErrors.QUOTA_EXHAUSTED ||
                    out.code == com.yasin.assistant.voice.VoiceErrors.KEY_REJECTED ||
                    out.code == com.yasin.assistant.voice.VoiceErrors.KEY_NOT_ALLOWED ||
                    out.code == com.yasin.assistant.voice.VoiceErrors.FORBIDDEN ||
                    out.code == com.yasin.assistant.voice.VoiceErrors.RATE_LIMITED || out.code == "timeout"
                ) { keyDone = true; break }
            }
            if (keyDone) continue
        }
        val detail = attempts.joinToString("; ").take(2000)
        if (detail.isNotBlank()) {
            withContext(Dispatchers.Main) {
                logVoice("stream | Gemini TTS streaming failed | $detail")
                voiceLogLine("tts_stream", "STREAM_FAILED", 0, 0.0, "failed", detail)
            }
        }
        return "STREAM_FAILED"
    }

    /** 1.19.4: try the free Microsoft Edge read-aloud voice (no key). Returns true only when the audio really played. */
    private suspend fun trySpeakEdge(item: SpeechItem, clean: String): Boolean {
        val gender = if (item.profile.gender != "default") item.profile.gender else voiceGender
        val outcome = withContext(Dispatchers.IO) {
            VoiceEngine.edgeSpeech(clean, effectiveLang(), gender, voiceSpeed)
        }
        if (!outcome.ok) {
            lastVoiceFailure = outcome
            withContext(Dispatchers.Main) { logVoice("play=no | " + describeAttempts(outcome)) }
            return false
        }
        val done = CompletableDeferred<Boolean>()
        val started = withContext(Dispatchers.Main) {
            if (currentSpeech !== item) return@withContext false
            logVoice(
                "play=yes | " + engineName(outcome.engine) + " | " + outcome.model + " | HTTP " + outcome.status +
                    " | bytes=" + outcome.bytes!!.size + " | voice=" + voiceLabel(outcome)
            )
            playExternal(outcome.bytes!!, outcome.engine, item.utteranceId, onResult = { r -> done.complete(r) }, advanceOnDone = false)
        }
        if (!started) {
            lastVoiceFailure = outcome.copy(bytes = null, error = "play_failed")
            return false
        }
        val played = try { withTimeoutOrNull(audioTimeout(outcome.bytes!!, outcome.engine, clean)) { done.await() } ?: false } catch (e: Exception) { false }
        if (!played) {
            try { VoicePlayer.stop() } catch (e: Exception) {}
            lastVoiceFailure = outcome.copy(bytes = null, error = "play_failed")
            withContext(Dispatchers.Main) {
                logVoice("play=no | " + engineName(outcome.engine) + " | " + outcome.model + " | HTTP " + outcome.status + " | bytes=" + outcome.bytes!!.size + " | err=play_failed detail=" + VoicePlayer.lastStats.detail)
            }
        }
        return played
    }

    /** Speak one reply with its voice profile (online voice only), then continue the queue. */
    private fun speakItems(items: List<SpeechItem>) {
        try { tts?.stop() } catch (e: Exception) {}
        try { com.yasin.assistant.net.VoicePlayer.stop() } catch (e: Exception) {}
        speechQueue.clear()
        currentSpeech = null
        lastLiveSpeechId = null
        if (voiceMuted) {
            if (liveCall && livePhase == LivePhase.SPEAKING) { livePhase = LivePhase.LISTENING; listenTick++ }
            return
        }
        speechQueue.addAll(items)
        if (speechQueue.isEmpty()) {
            if (liveCall && livePhase == LivePhase.SPEAKING) { livePhase = LivePhase.LISTENING; listenTick++ }
            return
        }
        speakNext()
    }

    /** Speak a reply as AETHER in the current persona voice. */
    private fun speakReply(text: String, utteranceId: String) {
        speakItems(listOf(SpeechItem(text, utteranceId, profileForAether())))
    }

    /** Phone TTS is disabled in 1.10 by design. Kept only so old calls do nothing. */
    private fun phoneTts(text: String, utteranceId: String, profile: VoiceProfile = VoiceProfile()) {
        advanceSpeech()
    }

    /**
     * Play speech through the one shared VoicePlayer (media stream, audio focus, Bluetooth/headset safe).
     * [onResult] tells the truth (true = the line finished playing).
     */
    private fun playExternal(
        bytes: ByteArray,
        provider: String,
        utteranceId: String,
        onResult: ((Boolean) -> Unit)? = null,
        advanceOnDone: Boolean = true
    ): Boolean {
        val app = getApplication<Application>()
        if (!TtsCodec.isPlayable(bytes, provider)) {
            logVoice("play=no | অডিওর ফরম্যাট ঠিক নেই | " + engineName(provider) + " | bytes=" + bytes.size)
            onResult?.invoke(false)
            if (advanceOnDone) advanceSpeech()
            return false
        }
        var settled = false
        fun finish(ok: Boolean) {
            if (settled) return
            settled = true
            onResult?.invoke(ok)
            if (advanceOnDone) advanceSpeech()
        }
        val started = com.yasin.assistant.net.VoicePlayer.play(app, bytes, provider) { ok -> mainHandler.post { finish(ok) } }
        if (!started) {
            finish(false)
            return false
        }
        return true
    }

    /** Settings > Voice: really synthesize a short Bangla line, play it, and report exactly what happened. */
    fun runTtsSelfTest() {
        if (ttsTestResult == "running") return
        ttsTestResult = "running"
        ttsTestDetail = ""
        scope.launch {
            val line = "হ্যালো ইয়াসিন, আমি এথার। তোমার সাথে কথা বলতে ভালো লাগছে।"
            val elevenKey = elevenKeyForVoice()
            val geminiKey = geminiKeyForVoice()
            // Stop any current speech and free the microphone first.
            try { stopSpeaking() } catch (e: Exception) {}
            try { VoiceRecorder.pauseForSpeech() } catch (e: Exception) {}
            val prof = profileForAether()
            val langCode = effectiveLang()
            val ext = prof.extId ?: voiceId.ifBlank { prefs.voiceId }
            val g = if (prof.gender != "default") prof.gender else voiceGender
            val notes = ArrayList<String>()
            var playedBy = ""
            var playedModel = ""
            var playedStatus = 0
            var playedBytes = 0
            // 1. ElevenLabs / Gemini (only when a key is saved). 1.23.0: same Voice Provider Manager
            // and playback check as chat and live call (key rotation, SILENT_AUDIO fallback, no hang).
            if (elevenKey.isNotBlank() || geminiKey.isNotBlank()) {
                val elevenAll = prefs.keysFor("elevenlabs").filter { !com.yasin.assistant.util.VoiceKeys.isGeminiKey(it) }
                val geminiAll = (prefs.keysFor("gemini") + listOf(prefs.voiceKey).filter { com.yasin.assistant.util.VoiceKeys.isGeminiKey(it) }).distinct()
                val elevenKeys = com.yasin.assistant.brain.BrainRuntime.orderedKeys("elevenlabs", elevenAll)
                val geminiKeys = com.yasin.assistant.brain.BrainRuntime.orderedKeys("gemini", geminiAll)
                val firstEngine = if (voiceProvider == "gemini") com.yasin.assistant.voice.VoiceProviderManager.GEMINI else com.yasin.assistant.voice.VoiceProviderManager.ELEVENLABS
                val res = withContext(Dispatchers.IO) {
                    com.yasin.assistant.voice.VoiceProviderManager.speak(
                        first = firstEngine, elevenKeys = elevenKeys, geminiKeys = geminiKeys,
                        extVoice = ext, text = line, lang = langCode, gender = g.coerceGender(), speed = voiceSpeed,
                        geminiVoice = prefs.geminiVoice, phoneEmergencyOn = false,
                        elevenModel = prefs.voiceModel, geminiModel = prefs.geminiTtsModel,
                        onKeyResult = { engine, _, key, ok, code ->
                            recordVoiceKey(engine, if (engine == "gemini") geminiKeys else elevenKeys, key, ok, code)
                        },
                        accept = { cand -> playCandidateAndReport(cand, null, line) }
                    )
                }
                if (res.ok && res.engine.isNotEmpty()) {
                    playedBy = res.engine; playedModel = res.outcome.model; playedStatus = res.outcome.status; playedBytes = res.outcome.bytes?.size ?: 0
                } else {
                    notes.add("ElevenLabs/Gemini: " + describeAttempts(res.outcome))
                }
            } else {
                notes.add("ElevenLabs/Gemini: no key saved")
            }
            // 2. Edge TTS is disabled for security: it needs a hardcoded service token (audit D8).
            if (playedBy.isEmpty()) {
                notes.add("Microsoft Edge TTS: disabled (" + VoicePolicy.edgeDisabledNotice() + ")")
                logVoice("পরীক্ষা: Microsoft Edge TTS বন্ধ | reason=hardcoded_token_removed")
            }
            // 3. Phone TTS is an explicit emergency backup only; never a silent switch.
            if (playedBy.isEmpty() && prefs.localTtsBackup) {
                if (trySpeakLocal(SpeechItem(line, "selftest_local", prof), line)) {
                    playedBy = "local"; playedModel = "phone TTS (emergency backup)"
                    notes.add(VoicePolicy.emergencyNotice(langCode))
                } else {
                    notes.add("Phone TTS emergency backup: no sound")
                }
            } else if (playedBy.isEmpty()) {
                notes.add("Phone TTS emergency backup: off in Settings. Voice is unavailable; text reply stays on screen.")
            }
            withContext(Dispatchers.Main) {
                if (playedBy.isNotEmpty()) {
                    ttsTestResult = "ok:$playedBy"
                    ttsTestDetail = engineName(playedBy) + (if (playedModel.isNotBlank()) " ($playedModel)" else "") + " — শব্দ শোনা গেছে"
                    logVoice("পরীক্ষা: play=yes | " + engineName(playedBy) + " | " + playedModel + " | HTTP " + playedStatus + " | bytes=" + playedBytes + " | voice=" + playedModel.ifBlank { playedBy })
                    if (notes.isNotEmpty()) logVoice("পরীক্ষা: আগের ব্যর্থতা | " + notes.joinToString(" ; ").take(200))
                } else {
                    ttsTestResult = if (elevenKey.isBlank() && geminiKey.isBlank()) "key_empty" else "failed"
                    ttsTestDetail = notes.joinToString(" ; ").take(400)
                    logVoice("পরীক্ষা: play=no | " + notes.joinToString(" ; ").take(200))
                }
            }
        }
    }

    // ---------- Voice per persona and agent ----------

    /** 1.16: Settings button "ভয়েস ঠিক করো": runs the full voice chain and shows one short Bangla line per step. */
    fun runVoiceFix() {
        if (voiceFixRunning) return
        voiceFixRunning = true
        voiceFixLines = emptyList()
        scope.launch {
            val lines = try { voiceFixInternal() } catch (e: Exception) { listOf("ভয়েস ঠিক করার চেষ্টাটা শেষ করা গেল না। আবার চেষ্টা করুন।") }
            withContext(Dispatchers.Main) {
                voiceFixLines = lines
                voiceFixRunning = false
            }
        }
    }

    /** Short Bangla meaning of the English server error text (never shows raw English or HTTP on screen). */
    private fun serverHint(raw: String): String {
        val b = raw.lowercase()
        if (b.isBlank()) return ""
        val say = when {
            b.contains("quota") || b.contains("limit") || b.contains("exceeded") -> "ব্যবহারের সীমা শেষ"
            b.contains("api key not valid") || b.contains("invalid_api_key") || b.contains("invalid api key") -> "কী ভুল"
            b.contains("voice_not_found") || b.contains("voice not found") -> "এই ভয়েস পাওয়া যায়নি"
            b.contains("not found") || b.contains("not_found") -> "এই মডেল বা ঠিকানা পাওয়া যায়নি"
            b.contains("paid") || b.contains("upgrade") || b.contains("plan") -> "এই কী-এর প্ল্যানে চলে না"
            b.contains("billing") -> "এই কী-এর প্রজেক্টে বিলিং চালু নেই"
            b.contains("has not been used") || b.contains("api has not been") -> "এই প্রজেক্টে API চালু নেই"
            b.contains("free tier") || b.contains("detected_unusual") -> "ফ্রি টিয়ারে এটি বন্ধ আছে"
            b.contains("permission") || b.contains("not allowed") -> "এই কী দিয়ে অনুমতি নেই"
            b.contains("disabled") -> "এই কী-তে সার্ভিসটি বন্ধ আছে"
            b.contains("timeout") || b.contains("timed out") -> "সার্ভার সময়মতো উত্তর দেয়নি"
            b.contains("failed to connect") || b.contains("unknownhost") || b.contains("unreachable") -> "সার্ভারের ঠিকানায় পৌঁছাচ্ছে না"
            else -> ""
        }
        return if (say.isNotEmpty()) " (সার্ভার বলেছে: $say)" else ""
    }

    private fun serverTextOf(outcome: VoiceEngine.SynthOutcome): String {
        val a = outcome.attempts.lastOrNull { it.contains("err=") }?.substringAfter("err=")?.take(120).orEmpty()
        return serverHint(a)
    }

    private suspend fun voiceFixInternal(): List<String> {
        val out = ArrayList<String>()
        fun add(s: String) {
            out.add(s)
            logVoice("ঠিক করো: " + s)
        }
        val line = "হ্যালো ইয়াসিন, আমি এথার। এখন তোমার গলা পরিষ্কার শোনা যাচ্ছে।"
        val elevenKey = elevenKeyForVoice()
        val geminiKey = geminiKeyForVoice()
        // Step 1: what is saved.
        val saved = ArrayList<String>()
        if (elevenKey.isNotBlank()) saved.add("ElevenLabs (শেষ ৪: " + com.yasin.assistant.util.VoiceKeys.tail4(elevenKey) + ")")
        if (geminiKey.isNotBlank()) saved.add("Gemini TTS (শেষ ৪: " + com.yasin.assistant.util.VoiceKeys.tail4(geminiKey) + ")")
        if (saved.isEmpty()) {
            add("কী সেভ: কোনো গলার কী সেভ নেই। ফোনের ইমার্জেন্সি ভয়েস চেষ্টা করছি।")
        } else {
            add("কী সেভ আছে: " + saved.joinToString(", ") + "।")
        }
        try { stopSpeaking() } catch (e: Exception) {}
        try { VoiceRecorder.pauseForSpeech() } catch (e: Exception) {}
        val prof = profileForAether()
        val ext = prof.extId ?: voiceId.ifBlank { prefs.voiceId }
        val langCode = effectiveLang()
        val order = if (voiceProvider == "gemini") listOf("gemini", "elevenlabs") else listOf("elevenlabs", "gemini")
        var anyAudio = false
        for (engine in order) {
            val key = if (engine == "elevenlabs") elevenKey else geminiKey
            if (key.isBlank()) {
                add("${engineName(engine)}: কী নেই, বাদ দিলাম।")
                continue
            }
            // Step 2: the server accepts the key.
            val check = withContext(Dispatchers.IO) {
                if (engine == "elevenlabs") VoiceEngine.checkElevenKey(key) else VoiceEngine.checkGeminiVoiceKey(key)
            }
            if (check.code != "ok") {
                val code = when (check.code) {
                    "bad_key" -> "key_rejected"
                    "limit" -> "limit"
                    "network" -> "network"
                    "server" -> "server"
                    else -> "bad_request"
                }
                add("${engineName(engine)}: কী গ্রহণ করেনি — ${reasonBn(code)}${serverHint(check.text)}।")
                logVoice("ঠিক করো: ${engineName(engine)} key HTTP ${check.status} ${check.text.take(120)}")
                continue
            }
            add("${engineName(engine)}: কী গ্রহণ করেছে (সার্ভার ঠিক আছে)।")
            // Step 3: audio really comes back.
            val outcome = withContext(Dispatchers.IO) {
                if (engine == "elevenlabs") VoiceEngine.synthChain(false, key, "", ext, line, langCode, prof.gender, voiceSpeed, prefs.geminiVoice)
                else VoiceEngine.synthChain(true, "", key, "", line, langCode, prof.gender, voiceSpeed, prefs.geminiVoice)
            }
            if (!outcome.ok) {
                add("${engineName(engine)}: অডিও আসেনি — ${reasonBn(outcome.error)}${serverTextOf(outcome)}।")
                logVoice("ঠিক করো: " + describeAttempts(outcome))
                continue
            }
            anyAudio = true
            add("${engineName(engine)}: অডিও এসেছে (${outcome.bytes!!.size} বাইট, মডেল ${outcome.model})।")
            // Step 4: the phone really plays it.
            val done = CompletableDeferred<Boolean>()
            val started = withContext(Dispatchers.Main) {
                playExternal(outcome.bytes!!, outcome.engine, "voicefix", onResult = { ok -> done.complete(ok) }, advanceOnDone = false)
            }
            val played = if (started) try { withTimeoutOrNull(audioTimeout(outcome.bytes!!, outcome.engine, line) + 5000) { done.await() } ?: false } catch (e: Exception) { false } else false
            if (!played) try { VoicePlayer.stop() } catch (e: Exception) {}
            if (played) {
                add("${engineName(engine)}: শব্দ ফোনে বাজেছে। এখন এটাই সক্রিয় গলা।")
                logVoice("ঠিক করো: play=yes | ${engineName(engine)} | ${outcome.model} | HTTP ${outcome.status} | bytes=${outcome.bytes.size} | voice=${voiceLabel(outcome)}")
                prefs.voiceProvider = engine
                withContext(Dispatchers.Main) {
                    voiceProvider = engine
                    ttsTestResult = "ok:" + engine
                    ttsTestDetail = engineName(engine) + (if (outcome.model.isNotBlank()) " (${outcome.model})" else "") + " — শব্দ শোনা গেছে"
                }
                return out
            }
            add("${engineName(engine)}: অডিও এসেছে কিন্তু ফোনে বাজেনি। ফোনের মিডিয়া ভলিউম আর অডিও আউটপুট একবার দেখুন।")
            logVoice("ঠিক করো: play=no | ${engineName(engine)} | ${outcome.model} | HTTP ${outcome.status} | bytes=${outcome.bytes.size} | err=play_failed")
        }
        // Edge TTS is disabled for security: it needs a hardcoded service token (audit D8).
        add("Microsoft Edge TTS: বন্ধ (হার্ডকোড টোকেন সরানো হয়েছে)।")
        if (prefs.localTtsBackup) {
            if (trySpeakLocal(SpeechItem(line, "voicefix_local", prof), line)) {
                add("ফোনের নিজের TTS ব্যাকআপ: শব্দ ফোনে বাজেছে।")
                withContext(Dispatchers.Main) {
                    ttsTestResult = "ok:local"
                    ttsTestDetail = "ফোনের নিজের TTS (ব্যাকআপ) — শব্দ শোনা গেছে"
                }
                return out
            }
            add("ফোনের নিজের TTS ব্যাকআপ: শব্দ বাজেনি।")
        }
        if (!prefs.localTtsBackup) add("ফোনের ইমার্জেন্সি ভয়েস বন্ধ আছে, তাই গলা পাওয়া যাচ্ছে না। লেখা উত্তর দেখানো হবে।")
        if (!anyAudio) add("ফল: ElevenLabs আর Gemini — কোনো ইঞ্জিন থেকেই অডিও আসেনি। উপরের কারণটাই আসল কারণ; ইন্টারনেট আর কী দেখে আবার চেষ্টা করুন।")
        else add("ফল: অডিও এসেছে কিন্তু শব্দ বাজেনি। উপরের কারণ দেখুন।")
        return out
    }

    // ---------- 1.19.5 voice diagnostic tests (on-device) and audition ----------

    private data class RecogProbe(
        val serviceStatus: String, val serviceDetail: String, val serviceCode: String,
        val bnStatus: String, val bnDetail: String, val bnCode: String
    )

    private fun networkStatus(app: Application): Pair<String, String> {
        return try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val n = cm?.activeNetwork
            val caps = if (n != null) cm?.getNetworkCapabilities(n) else null
            val internet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            val wifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val cell = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            val label = when { wifi -> "wifi"; cell -> "cellular"; caps == null -> "none"; else -> "other" }
            when {
                internet && validated -> VoiceDiagnostics.PASS to "transport=$label internet=true validated=true"
                internet -> VoiceDiagnostics.NOT_TESTED to "transport=$label internet=true validated=false (captive portal or no real internet)"
                else -> VoiceDiagnostics.FAIL to "transport=$label internet=false"
            }
        } catch (e: Exception) {
            VoiceDiagnostics.FAIL to "network check error: ${e.javaClass.simpleName}"
        }
    }

    /** Queries the system recognition service on the main thread (SpeechRecognizer must be created there). */
    private suspend fun probeRecognition(app: Application): RecogProbe {
        val available = try { SpeechRecognizer.isRecognitionAvailable(app) } catch (e: Exception) { false }
        val services = try {
            app.packageManager.queryIntentServices(Intent("android.speech.RecognitionService"), 0)
                .mapNotNull { it.serviceInfo?.let { si -> si.packageName + "/" + si.name } }
        } catch (e: Exception) { emptyList() }
        if (!available || services.isEmpty()) {
            val d = "isRecognitionAvailable=$available services=${services.size} (live call does not use SpeechRecognizer)"
            return RecogProbe(VoiceDiagnostics.FAIL, d, "NO_RECOGNIZER", VoiceDiagnostics.NOT_TESTED, "no recognizer service to ask", "NO_RECOGNIZER")
        }
        val serviceDetail = "isRecognitionAvailable=true services=${services.joinToString(",").take(160)} (live call uses our own AudioRecord, not this service)"
        var bnError = ""
        var bnErrCode = 0
        var langs: List<String> = emptyList()
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                langs = withContext(Dispatchers.Main) {
                    var recognizer: SpeechRecognizer? = null
                    try {
                        recognizer = SpeechRecognizer.createSpeechRecognizer(app)
                        val done = CompletableDeferred<List<String>>()
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                        recognizer.checkRecognitionSupport(intent, app.mainExecutor, object : android.speech.RecognitionSupportCallback {
                            override fun onSupportResult(support: android.speech.RecognitionSupport) {
                                val list = ArrayList<String>()
                                try { list.addAll(support.installedOnDeviceLanguages) } catch (e: Exception) {}
                                try { list.addAll(support.onlineLanguages) } catch (e: Exception) {}
                                try { list.addAll(support.pendingOnDeviceLanguages) } catch (e: Exception) {}
                                try { done.complete(list) } catch (e: Exception) {}
                            }
                            override fun onError(error: Int) {
                                bnError = "RecognitionSupport error=$error"
                                bnErrCode = error
                                try { done.complete(emptyList()) } catch (e: Exception) {}
                            }
                        })
                        withTimeoutOrNull(2500) { done.await() } ?: emptyList()
                    } catch (e: Exception) {
                        bnError = "${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}"
                        emptyList()
                    } finally {
                        try { recognizer?.destroy() } catch (e: Exception) {}
                    }
                }
            } catch (e: Exception) {
                bnError = "${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}"
            }
        } else {
            bnError = "Android ${Build.VERSION.SDK_INT} has no checkRecognitionSupport API"
        }
        if (bnError.isNotBlank() || langs.isEmpty()) {
            val errCode = if (bnErrCode != 0) bnErrCode else 14
            bnBdSupported = false
            bnBdErrorCode = errCode
            val fb = com.yasin.assistant.util.VoicePolicy.chatMicSttPath(false, errCode)
            return RecogProbe(
                VoiceDiagnostics.PASS, serviceDetail, "OK",
                VoiceDiagnostics.NOT_TESTED,
                "bn-BD language list not available: ${bnError.ifBlank { "no languages returned" }}. Fallback: ${fb.reason}",
                "LANG_LIST_UNAVAILABLE"
            )
        }
        val hasBn = langs.any { it.startsWith("bn", true) }
        bnBdSupported = hasBn
        bnBdErrorCode = 0
        val fb = com.yasin.assistant.util.VoicePolicy.chatMicSttPath(hasBn, 0)
        return RecogProbe(
            VoiceDiagnostics.PASS, serviceDetail, "OK",
            if (hasBn) VoiceDiagnostics.PASS else VoiceDiagnostics.NOT_TESTED,
            "recognizer languages=${langs.joinToString(",").take(200)}" + (if (hasBn) " (bn-BD/bn-IN present)" else " (bn-BD NOT offered). Fallback: ${fb.reason}"),
            if (hasBn) "OK" else "BN_NOT_SUPPORTED"
        )
    }

    private suspend fun probeAi(): Triple<String, String, String> = withContext(Dispatchers.IO) {
        try {
            val pid = prefs.providerId
            val key = prefs.keyFor(pid).ifBlank { prefs.apiKey }
            if (key.isBlank()) return@withContext Triple(VoiceDiagnostics.FAIL, "no API key for $pid", "NO_KEY")
            val r = LlmClient.testConnection(prefs.baseUrl, key, prefs.model)
            Triple(VoiceDiagnostics.PASS, "provider=$pid model=${prefs.model} reply=${r.replace(Regex("\\s+"), " ").take(60)}", "OK")
        } catch (e: Exception) {
            val code = (e as? com.yasin.assistant.net.LlmException)?.code ?: 0
            val body = (e as? com.yasin.assistant.net.LlmException)?.body.orEmpty()
            Triple(
                VoiceDiagnostics.FAIL,
                "provider=${prefs.providerId} model=${prefs.model} HTTP $code msg=${(e.message ?: "").take(140)} body=${body.take(120)}",
                "HTTP_$code"
            )
        }
    }

    private suspend fun diagRecord(config: VoiceRecorder.Config): VoiceRecorder.Result {
        val app = getApplication<Application>()
        val rec = VoiceRecorder()
        val done = CompletableDeferred<VoiceRecorder.Result>()
        withContext(Dispatchers.Main) {
            rec.start(
                context = app,
                config = config,
                onLog = { line -> voiceEvent(line) },
                onLevel = {},
                onDone = { res -> try { done.complete(res) } catch (e: Exception) {} }
            )
        }
        return try {
            withTimeoutOrNull(config.maxMs + 6000) { done.await() }
                ?: VoiceRecorder.Result(null, "TIMEOUT", detail = "diagnostic callback timeout")
        } catch (e: Exception) {
            VoiceRecorder.Result(null, "EXCEPTION", detail = (e.message ?: "").take(120))
        }
    }

    /** Synthesize and play a short Bangla sample with one natural provider, without changing the active voice. */
    fun auditionVoice(provider: String) {
        if (voiceAuditionResult == "running") return
        voiceAuditionResult = "running"
        scope.launch {
            val sid = VoiceSessionLog.newSessionId("aud")
            val line = "হ্যালো ইয়াসিন, আমি এথার। এটি আমার গলার নমুনা।"
            val lang = effectiveLang()
            val prof = profileForAether()
            val gender = if (prof.gender != "default") prof.gender else voiceGender
            val eleven = elevenKeyForVoice()
            val gemini = geminiKeyForVoice()
            try { stopSpeaking() } catch (e: Exception) {}
            try { VoiceRecorder.pauseForSpeech() } catch (e: Exception) {}
            val outcome = withContext(Dispatchers.IO) {
                if (provider == "gemini") {
                    if (gemini.isBlank()) VoiceEngine.SynthOutcome(null, "gemini", "no_key", tried = "gemini:no_key")
                    else VoiceEngine.synthChain(true, "", gemini, "", line, lang, gender, voiceSpeed, prefs.geminiVoice)
                } else {
                    if (eleven.isBlank()) VoiceEngine.SynthOutcome(null, "elevenlabs", "no_key", tried = "elevenlabs:no_key")
                    else {
                        val voice = if (gender == "male") VoiceEngine.MALE_ELEVEN_VOICE else VoiceEngine.DEFAULT_ELEVEN_VOICE
                        VoiceEngine.synthChain(false, eleven, "", voice, line, lang, gender, voiceSpeed, prefs.geminiVoice)
                    }
                }
            }
            if (!outcome.ok) {
                val msg = "FAILED: " + describeAttempts(outcome)
                voiceEvent(VoiceSessionLog.line(sid, "audition_$provider", "FAILED", 0, 0.0, "failed", describeAttempts(outcome)))
                withContext(Dispatchers.Main) { voiceAuditionResult = msg.take(400) }
                return@launch
            }
            val done = CompletableDeferred<Boolean>()
            val started = withContext(Dispatchers.Main) {
                playExternal(outcome.bytes!!, outcome.engine, "audition_$provider", onResult = { ok -> done.complete(ok) }, advanceOnDone = false)
            }
            val played = if (started) try { withTimeoutOrNull(audioTimeout(outcome.bytes!!, outcome.engine, line) + 5000) { done.await() } ?: false } catch (e: Exception) { false } else false
            if (!played) try { VoicePlayer.stop() } catch (e: Exception) {}
            val msg = if (played) "PLAYED: ${engineName(outcome.engine)} ${outcome.model} voice=${voiceLabel(outcome)} bytes=${outcome.bytes!!.size} HTTP ${outcome.status} rms=${String.format(Locale.US, "%.1f", VoicePlayer.lastStats.rms)} playedBytes=${VoicePlayer.lastStats.bytesPlayed} audioMs=${VoicePlayer.lastStats.audioMs}"
            else "NOT PLAYED: ${engineName(outcome.engine)} ${outcome.model} HTTP ${outcome.status} bytes=${outcome.bytes!!.size} rms=${String.format(Locale.US, "%.1f", VoicePlayer.lastStats.rms)} playedBytes=${VoicePlayer.lastStats.bytesPlayed} detail=${VoicePlayer.lastStats.detail}"
            voiceEvent(VoiceSessionLog.line(sid, "audition_$provider", if (played) "OK" else "PLAY_FAILED", outcome.bytes!!.size, 0.0, if (played) "onDone" else "onDone(false)", msg))
            withContext(Dispatchers.Main) {
                voiceAuditionResult = msg.take(400)
                ttsTestResult = if (played) "ok:${outcome.engine}" else "failed"
                ttsTestDetail = msg.take(400)
            }
        }
    }

    /** Runs all on-device voice diagnostic checks. Device rows start as NOT TESTED and update here. */
    fun runVoiceDiagnostics() {
        if (voiceDiagRunning) return
        voiceDiagRunning = true
        val app = getApplication<Application>()
        val sid = VoiceSessionLog.newSessionId("diag")
        val map = LinkedHashMap<String, VoiceDiagCheck>()
        for (c in VoiceDiagnostics.initialDeviceChecks()) map[c.id] = c
        voiceDiagChecks = map.values.toList()
        fun titleOf(id: String): String = map[id]?.title ?: id
        fun add(id: String, status: String, detail: String, code: String = "") {
            map[id] = VoiceDiagCheck(id, titleOf(id), status, VoiceDiagnostics.SOURCE_DEVICE, detail, code, System.currentTimeMillis())
            voiceDiagChecks = map.values.toList()
            voiceEvent(VoiceSessionLog.line(sid, "diag:$id", if (status == VoiceDiagnostics.PASS) "OK" else status.replace(" ", "_"), 0, 0.0, "-", detail))
        }
        fun running(id: String) {
            map[id] = VoiceDiagCheck(id, titleOf(id), VoiceDiagnostics.RUNNING, VoiceDiagnostics.SOURCE_DEVICE, "running on this phone...")
            voiceDiagChecks = map.values.toList()
        }
        fun f(v: Double): String = String.format(java.util.Locale.US, "%.1f", v)
        scope.launch {
            try {
                // 1.19.6: wake listening must not hold or grab the microphone while diagnostics record.
                val wakeWasRunning = try { com.yasin.assistant.service.WakeService.running } catch (e: Exception) { false }
                if (wakeWasRunning) {
                    try { com.yasin.assistant.service.WakeService.stop(app) } catch (e: Exception) {}
                }
                voiceEvent(VoiceSessionLog.line(sid, "diag_wake", "OK", 0, 0.0, "-", "wakeServiceRunningBefore=$wakeWasRunning stoppedForDiagnostics=$wakeWasRunning"))
                val granted = try {
                    ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                } catch (e: Exception) { false }
                add("p01", if (granted) VoiceDiagnostics.PASS else VoiceDiagnostics.FAIL, if (granted) "RECORD_AUDIO granted" else "RECORD_AUDIO not granted; tap Allow on this phone", if (granted) "OK" else "PERMISSION_DENIED")
                add("p02", if (granted) VoiceDiagnostics.PASS else VoiceDiagnostics.FAIL, VoiceRecorder.micStatus() + "; phone TTS: " + VoicePolicy.ttsStatusText(ttsStatus) + " (status=$ttsStatus); see test 1 for real PCM (bytes/second and RMS)", if (granted) "OK" else "PERMISSION_DENIED")
                val recog = probeRecognition(app)
                add("p03", recog.serviceStatus, recog.serviceDetail, recog.serviceCode)
                add("p04", recog.bnStatus, recog.bnDetail, recog.bnCode)
                val focus = VoiceAudioSession.probeFocus(app)
                val focusOk = focus.first == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                add("p05", if (focusOk) VoiceDiagnostics.PASS else VoiceDiagnostics.FAIL, focus.second + "; " + VoiceAudioSession.statusLine(app), focus.second)
                val net = networkStatus(app)
                add("p07", net.first, net.second, net.first)
                val el = elevenKeyForVoice().isNotBlank()
                val gm = geminiKeyForVoice().isNotBlank()
                add(
                    "p06", if (el || gm) VoiceDiagnostics.PASS else VoiceDiagnostics.FAIL,
                    "ElevenLabs key=${if (el) "saved" else "missing"}; Gemini key=${if (gm) "saved" else "missing"}; phone emergency backup=${if (prefs.localTtsBackup) "on" else "off"}; Edge TTS=disabled; phone TTS: " + VoicePolicy.ttsStatusText(ttsStatus) + " (status=$ttsStatus); active=${activeVoiceLabel()}",
                    if (el || gm) "OK" else "NO_KEY"
                )

                // Test 1: standalone microphone recording.
                running("t01")
                val r1 = diagRecord(VoiceRecorder.Config(callMode = false, maxMs = 4000, emptyMs = 4000, silenceMs = 4000))
                val rate1 = r1.bytesPerSecond
                val t1ok = granted && r1.pcmBytes > 0 && rate1 in 18000.0..48000.0 && r1.peakRms > 0.0
                if (t1ok) {
                    add("t01", VoiceDiagnostics.PASS, "reason=${r1.reason} pcmBytes=${r1.pcmBytes} bps=${f(rate1)} durationMs=${r1.durationMs} peakRms=${f(r1.peakRms)} hadSpeech=${r1.hadSpeech} source=${r1.sourceName}", "OK")
                } else if (!granted) {
                    add("t01", VoiceDiagnostics.FAIL, "PERMISSION_DENIED: RECORD_AUDIO not granted", "PERMISSION_DENIED")
                } else {
                    add("t01", VoiceDiagnostics.FAIL, "reason=${r1.reason} errCode=${r1.errorCode} pcmBytes=${r1.pcmBytes} bps=${f(rate1)} peakRms=${f(r1.peakRms)} detail=${r1.detail.take(120)}", r1.reason)
                }

                // Test 2: live-call AudioRecord source and audio session.
                running("t02")
                val snap = VoiceAudioSession.beginCall(app)
                val r2 = diagRecord(VoiceRecorder.Config(callMode = true, maxMs = 2500, emptyMs = 2500, silenceMs = 2500))
                try { VoiceAudioSession.endCall(app, snap) } catch (e: Exception) {}
                val rate2 = r2.bytesPerSecond
                // 1.19.6: a stream that opened with near-zero RMS is NOT a plain PASS: say
                // "stream opened but no speech/silence" (NOT TESTED) and keep the real RMS per source.
                val t2status = if (granted) VoicePolicy.classifyRecordStream(r2.pcmBytes, rate2, r2.peakRms) else VoiceDiagnostics.FAIL
                val t2code = when {
                    !granted -> "PERMISSION_DENIED"
                    t2status == VoiceDiagnostics.PASS -> "OK"
                    t2status == VoiceDiagnostics.NOT_TESTED -> "NO_SPEECH_SILENCE"
                    else -> r2.reason
                }
                val t2detail = "source=${r2.sourceName} result=${VoicePolicy.streamResultText(r2.pcmBytes, rate2, r2.peakRms)} reason=${r2.reason} pcmBytes=${r2.pcmBytes} bps=${f(rate2)} peakRms=${f(r2.peakRms)} durationMs=${r2.durationMs} hadSpeech=${r2.hadSpeech} restored=${VoiceAudioSession.statusLine(app)}"
                add("t02", t2status, t2detail, t2code)

                // Test 4: Android recognition service + bn-BD availability (does not affect the live call).
                val t4 = when {
                    recog.serviceStatus == VoiceDiagnostics.FAIL -> VoiceDiagnostics.FAIL
                    recog.bnStatus == VoiceDiagnostics.PASS -> VoiceDiagnostics.PASS
                    recog.bnStatus == VoiceDiagnostics.FAIL -> VoiceDiagnostics.FAIL
                    else -> VoiceDiagnostics.NOT_TESTED
                }
                add("t04", t4, "service=${recog.serviceStatus} (${recog.serviceDetail.take(150)}); bn-BD=${recog.bnStatus} (${recog.bnDetail.take(150)}); live call uses AudioRecord, not SpeechRecognizer", if (t4 == VoiceDiagnostics.PASS) "OK" else recog.bnCode.ifBlank { recog.serviceCode })

                // Test 5: audio focus and session.
                add("t05", if (focusOk) VoiceDiagnostics.PASS else VoiceDiagnostics.FAIL, "focus=${focus.second}; ${VoiceAudioSession.statusLine(app)}; call-mode begin/end exercised in test 2", focus.second)

                // Test 6: VAD and silence detection on the real recording (or mock tests only if silent).
                val t6 = when {
                    r1.hadSpeech && r1.ok -> VoiceDiagnostics.PASS
                    r1.pcmBytes > 0 -> VoiceDiagnostics.NOT_TESTED
                    else -> VoiceDiagnostics.FAIL
                }
                add("t06", t6, if (t6 == VoiceDiagnostics.PASS) "speech detected: peakRms=${f(r1.peakRms)} duration=${r1.durationMs}ms; silence stop logic also covered with mock PCM in JVM tests" else "peakRms=${f(r1.peakRms)} reason=${r1.reason}; speak during test 1 to prove VAD on this phone", if (t6 == VoiceDiagnostics.FAIL) r1.reason else "OK")

                // Test 7: AI request/response pipeline.
                running("t07")
                val ai = probeAi()
                add("t07", ai.first, ai.second, ai.third)

                // Test 3: speech-to-text with a real spoken WAV.
                running("t03")
                var speech = r1
                if (!speech.ok) speech = diagRecord(VoiceRecorder.Config(callMode = true, maxMs = 8000, emptyMs = 4000, silenceMs = 1300))
                if (speech.wav == null || !speech.ok) {
                    add("t03", VoiceDiagnostics.NOT_TESTED, "no speech captured (reason=${speech.reason} peakRms=${f(speech.peakRms)}); speak during the test to verify STT", speech.reason)
                } else {
                    val tr = transcribeVoice(speech.wav)
                    if (tr.ok) add("t03", VoiceDiagnostics.PASS, "engine=${tr.engine} textLen=${tr.text!!.length} text=${tr.text.take(80)}", "OK")
                    else add("t03", VoiceDiagnostics.FAIL, "error=${tr.error} HTTP ${tr.http} body=${tr.body.take(100)} tried=${tr.tried.joinToString("; ").take(300)}", tr.error)
                }

                // Test 8: TTS generation and actual playback (self-test reports which engine really played).
                running("t08")
                ttsTestResult = ""
                runTtsSelfTest()
                val ttsEnd = System.currentTimeMillis() + 95000
                while (ttsTestResult == "running" && System.currentTimeMillis() < ttsEnd) delay(400)
                val ttsRes = ttsTestResult
                when {
                    ttsRes.startsWith("ok:") -> add("t08", VoiceDiagnostics.PASS, "playedBy=$ttsRes detail=${ttsTestDetail.take(220)}", "OK")
                    ttsRes == "running" || ttsRes.isBlank() -> add("t08", VoiceDiagnostics.NOT_TESTED, "self-test did not finish in 95s; see Voice log", "TIMEOUT")
                    else -> add("t08", VoiceDiagnostics.FAIL, "result=$ttsRes detail=${ttsTestDetail.take(260)}", ttsRes)
                }

                // Test 9: five-round continuous conversation (needs the owner to speak 5 rounds).
                add("t09", if (liveRounds >= 5) VoiceDiagnostics.PASS else VoiceDiagnostics.NOT_TESTED, "on-device needs 5 spoken rounds in Live call (completed now: $liveRounds). Steps: Home > Live call > speak and wait for the spoken reply, repeat 5 times. The mock pipeline 5-round test is only in the code-test column.", VoiceDiagnostics.fiveRoundCode(liveRounds))

                // Test 10: lifecycle and network stress (3 recorder start/stop cycles + network).
                running("t10")
                var callbacks = 0
                var timeouts = 0
                var lastReason = ""
                for (i in 1..3) {
                    val rec = VoiceRecorder()
                    val done = CompletableDeferred<VoiceRecorder.Result>()
                    withContext(Dispatchers.Main) {
                        rec.start(
                            app, VoiceRecorder.Config(callMode = true, maxMs = 1500, emptyMs = 1500, silenceMs = 1500),
                            onLog = { line -> voiceEvent(line) }, onLevel = {},
                            onDone = { rr -> try { done.complete(rr) } catch (e: Exception) {} }
                        )
                        mainHandler.postDelayed({ try { rec.cancel() } catch (e: Exception) {} }, 350)
                    }
                    val rr = withTimeoutOrNull(4500) { done.await() }
                    if (rr != null) callbacks++ else timeouts++
                    lastReason = rr?.reason ?: "CALLBACK_TIMEOUT"
                    delay(120)
                }
                val noLeak = VoiceRecorder.micStatus() == "no active recorder"
                val wakeRunning = try { com.yasin.assistant.service.WakeService.running } catch (e: Exception) { false }
                val t10ok = granted && callbacks == 3 && timeouts == 0 && noLeak && net.first == VoiceDiagnostics.PASS
                add("t10", if (!granted) VoiceDiagnostics.FAIL else if (t10ok) VoiceDiagnostics.PASS else VoiceDiagnostics.FAIL, "cycles=3 callbacks=$callbacks timeouts=$timeouts lastReason=$lastReason mic=${VoiceRecorder.micStatus()} wakeServiceRunning=$wakeRunning net=${net.second}", if (t10ok) "OK" else "STRESS_FAILED")

                // Status checks that depend on the tests above.
                add("p08", if (voiceLastError.isBlank()) VoiceDiagnostics.NOT_TESTED else VoiceDiagnostics.FAIL, "step=${voiceLastStep.ifBlank { "-" }} code=${voiceLastErrorCode.ifBlank { "NONE" }} rms=${f(voiceLastRms)} last=${voiceLastError.ifBlank { "no voice error recorded yet" }.take(220)}", voiceLastErrorCode.ifBlank { "NONE" })
                val t1p = map["t01"]?.status == VoiceDiagnostics.PASS
                val t3p = map["t03"]?.status == VoiceDiagnostics.PASS
                val t7p = map["t07"]?.status == VoiceDiagnostics.PASS
                val t8p = map["t08"]?.status == VoiceDiagnostics.PASS
                val pipeline = when {
                    t1p && t3p && t7p && t8p -> VoiceDiagnostics.PASS
                    !t1p && !t3p && !t7p && !t8p -> VoiceDiagnostics.NOT_TESTED
                    else -> VoiceDiagnostics.FAIL
                }
                add("p09", pipeline, "mic=${map["t01"]?.status} stt=${map["t03"]?.status} ai=${map["t07"]?.status} tts=${map["t08"]?.status}; liveRounds=$liveRounds livePhase=$livePhase", if (pipeline == VoiceDiagnostics.PASS) "OK" else "INCOMPLETE")
                voiceEvent(VoiceSessionLog.line(sid, "diag_run_done", "OK", 0, 0.0, "-", "pass=${map.values.count { it.status == VoiceDiagnostics.PASS }} total=${map.size}"))
            } catch (e: Exception) {
                add("p09", VoiceDiagnostics.FAIL, "diagnostic run crashed: ${e.javaClass.simpleName}: ${(e.message ?: "").take(160)}", "DIAG_EXCEPTION")
            } finally {
                voiceDiagRunning = false
            }
        }
    }

    /** Keys: "aether", "persona:<id>", "agent:<id>". Empty fields mean "use the app default". */
    fun voiceProfile(key: String): VoiceProfile {
        val root = try { JSONObject(prefs.voiceProfilesJson) } catch (e: Exception) { JSONObject() }
        val o = root.optJSONObject(key) ?: return VoiceProfile()
        return VoiceProfile(
            voiceName = o.optString("voiceName").ifBlank { null },
            gender = o.optString("gender").ifBlank { "default" },
            extId = o.optString("extId").ifBlank { null }
        )
    }

    fun setVoiceProfile(key: String, voiceName: String, gender: String, extId: String) {
        val root = try { JSONObject(prefs.voiceProfilesJson) } catch (e: Exception) { JSONObject() }
        val vn = voiceName.trim()
        val g = gender.ifBlank { "default" }
        val ex = extId.trim()
        if (vn.isEmpty() && g == "default" && ex.isEmpty()) root.remove(key)
        else root.put(key, JSONObject().put("voiceName", vn).put("gender", g).put("extId", ex))
        prefs.voiceProfilesJson = root.toString()
        voiceProfilesVersion++
    }

    /** Installed phone TTS voice names for the current language (up to 8). */
    fun phoneVoiceNames(): List<String> {
        return try {
            val prefix = Locale.forLanguageTag(Languages.tagFor(effectiveLang())).language
            val all = tts?.voices ?: return emptyList()
            all.filter { it.locale.language == prefix && it.name.isNotBlank() }.map { it.name }.distinct().take(8)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** AETHER's voice: the current persona's profile, with the shared "aether" profile as fallback. */
    fun profileForAether(): VoiceProfile {
        val p = voiceProfile("persona:$persona")
        val a = voiceProfile("aether")
        return VoiceProfile(
            voiceName = p.voiceName ?: a.voiceName,
            gender = if (p.gender != "default") p.gender else a.gender,
            extId = p.extId ?: a.extId
        )
    }

    fun personaVoiceKey(p: String = persona): String = "persona:$p"
    fun aetherVoiceKey(): String = "aether"
    fun agentVoiceKey(agentId: String): String = "agent:$agentId"

    // ---------- Live call (single or group) ----------

    /** 1.19.11: milliseconds at speech end and at STT result, for the live latency log. */
    @Volatile private var liveTurnAt = 0L
    @Volatile private var liveHeardAt = 0L

    /** 1.19.11: call speech and replies are also normal messages in the open chat. */
    private fun addLiveTurn(speaker: String, text: String) {
        liveTurns = liveTurns + LiveTurn(speaker, text)
        val mine = speaker == "Yasin"
        val shown = if (mine || speaker == "AETHER") text else "$speaker: $text"
        messages.add(UiMessage(if (mine) "user" else "assistant", shown))
        saveChat()
    }

    fun startLiveCall(team: Boolean, selected: List<Agent>, incoming: Boolean = false) {
        // Never crash on the live call path. Any problem shows one short line instead.
        try {
            if (!hasKey) {
                messages.add(UiMessage("status", Texts.get(effectiveLang()).noKey))
                return
            }
            stopSpeaking()
            try { callConnectJob?.cancel() } catch (e: Exception) {}
            callConnectJob = null
            liveTeam = team
            liveAgents = selected
            liveSpeaker = ""
            liveTurns = emptyList()
            while (liveMessages.length() > 0) liveMessages.remove(0)
            liveCall = true
            // 1.24.0: a real phone-call shape — outgoing dials first, incoming rings until Accept.
            callDirection = if (incoming) com.yasin.assistant.util.CallDirection.INCOMING else com.yasin.assistant.util.CallDirection.OUTGOING
            callStage = if (incoming) com.yasin.assistant.util.CallStage.RINGING else com.yasin.assistant.util.CallStage.DIALING
            callStartedAt = 0L
            speakerOn = true
            liveBargeCount = 0
            taskQueue.clear()
            liveQueue.clear()
            liveRetryCount = 0
            liveNullAudioRetries = 0
            liveNoSpeechRounds = 0
            liveRounds = 0
            liveError = ""
            liveErrorCode = ""
            liveVoiceNotice = ""
            lastVoiceNoticeText = ""
            liveSttFails = 0
            livePhase = LivePhase.IDLE
            liveNativeActive = false
            liveGreetSent = false
            liveEngineState = com.yasin.assistant.voice.VoiceCallState.IDLE
            liveEngineLabel = ""
            liveVoiceDiag = com.yasin.assistant.voice.LiveVoiceDiagnostics()
            try { liveEngineObj?.stop(null) } catch (e: Exception) {}
            liveEngineObj = null
            voiceSessionId = VoiceSessionLog.newSessionId("live")
            val grant = try {
                ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            } catch (e: Exception) { false }
            liveLog(
                "live_start", "OK", 0, 0.0, "begin",
                "stage=${callStage.name} direction=${callDirection.name} micPermission=${if (grant) "granted" else "DENIED"} lang=${effectiveLang()}"
            )
            if (!grant) {
                // No silent listening loop without a microphone. Show the real cause and wait for Retry.
                callStage = com.yasin.assistant.util.CallStage.ACTIVE
                val bn = effectiveLang() == "bn"
                liveErrorCode = "PERMISSION_DENIED"
                liveError = if (bn) "মাইক্রোফোনের অনুমতি নেই। অনুমতি দিয়ে Retry চাপুন।" else "Microphone permission is missing. Grant it and tap Retry."
                livePhase = LivePhase.ERROR
                liveLog("live_permission", "PERMISSION_DENIED", 0, 0.0, "error", "RECORD_AUDIO not granted; live call waits for Retry")
                return
            }
            if (incoming) {
                // AETHER is calling: the ring screen shows Accept / Decline. Nothing is recorded yet.
                liveLog("live_ringing", "OK", 0, 0.0, "incoming", "AETHER is calling; waiting for Accept")
                return
            }
            // Outgoing: show "Calling AETHER…" for a moment, then connect (audio session, greeting, listen).
            callConnectJob = scope.launch {
                delay(com.yasin.assistant.util.CallFlow.DIAL_MS)
                withContext(Dispatchers.Main) {
                    if (liveCall && callStage == com.yasin.assistant.util.CallStage.DIALING && callDirection == com.yasin.assistant.util.CallDirection.OUTGOING) connectLive()
                }
            }
        } catch (e: Exception) {
            liveCall = false
            callStage = com.yasin.assistant.util.CallStage.IDLE
            livePhase = LivePhase.IDLE
            voiceEvent(VoiceSessionLog.line(voiceSessionId, "live_start", "EXCEPTION", 0, 0.0, "error", "${e.javaClass.simpleName}: ${(e.message ?: "").take(120)}"))
            try { VoiceAudioSession.endCall(getApplication(), liveAudioSnapshot) } catch (x: Exception) {}
            liveAudioSnapshot = VoiceAudioSession.Snapshot()
            val bn = effectiveLang() == "bn"
            messages.add(UiMessage("status", if (bn) "কল শুরু করা গেল না। আবার চেষ্টা করুন।" else "The call could not start. Please try again."))
        }
    }

    /** 1.24.0: connect the call now (outgoing after dialing, or incoming after Accept). */
    fun connectLive() {
        if (!liveCall) return
        try {
            val granted = try {
                ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            } catch (e: Exception) { false }
            callStage = com.yasin.assistant.util.CallFlow.afterAccept(callStage).let {
                if (it == com.yasin.assistant.util.CallStage.ACTIVE) it else com.yasin.assistant.util.CallStage.ACTIVE
            }
            callStartedAt = System.currentTimeMillis()
            if (!granted) {
                val bn = effectiveLang() == "bn"
                liveErrorCode = "PERMISSION_DENIED"
                liveError = if (bn) "মাইক্রোফোনের অনুমতি নেই। অনুমতি দিয়ে Retry চাপুন।" else "Microphone permission is missing. Grant it and tap Retry."
                livePhase = LivePhase.ERROR
                liveLog("live_permission", "PERMISSION_DENIED", 0, 0.0, "error", "RECORD_AUDIO not granted at connect; waits for Retry")
                return
            }
            // Stop the wake recognizer so two recognizers never fight for the microphone.
            try { com.yasin.assistant.service.WakeService.stop(getApplication()) } catch (e: Exception) {}
            // Call mode: communication audio mode + speaker route (restored on stop).
            liveAudioSnapshot = VoiceAudioSession.beginCall(getApplication())
            speakerOn = true
            liveLog("live_audio_session", "OK", 0, 0.0, "beginCall", VoiceAudioSession.statusLine(getApplication()))
            // Keep the microphone and call loop alive while AETHER controls other apps (Android 14).
            LiveCallService.start(getApplication())
            liveLog("live_connected", "OK", 0, 0.0, "connected", "stage=${callStage.name} direction=${callDirection.name}")
            // 1.26.0: primary path is Gemini Live native audio (speech-to-speech). If it cannot
            // connect, the call stays up and the record -> STT -> LLM -> TTS pipeline takes over.
            val greet = if (effectiveLang() == "bn") "হ্যালো ইয়াসিন, আমি এথার। বলুন।" else "Hello Yasin, I'm here. Go ahead."
            liveSpeaker = "AETHER"
            startLiveEngineOrFallback(greet)
        } catch (e: Exception) {
            val bn = effectiveLang() == "bn"
            livePhase = LivePhase.ERROR
            liveErrorCode = "CONNECT_FAILED"
            liveError = if (bn) "কলের অডিও চালু করা গেল না। Retry চাপুন।" else "The call audio could not start. Tap Retry."
            liveLog("live_connect", "EXCEPTION", 0, 0.0, "error", "${e.javaClass.simpleName}: ${(e.message ?: "").take(120)}")
        }
    }

    /** 1.24.0 incoming call: Accept. */
    fun acceptIncomingCall() {
        if (liveCall && callStage == com.yasin.assistant.util.CallStage.RINGING) connectLive()
    }

    /** 1.24.0 incoming call: Decline. */
    fun declineIncomingCall() {
        if (liveCall && callStage == com.yasin.assistant.util.CallStage.RINGING) {
            liveLog("live_declined", "OK", 0, 0.0, "decline", "incoming call declined")
            stopLiveCall()
        }
    }

    /** 1.24.0 call-screen speaker button; reports the real AudioManager state. */
    fun toggleSpeaker() {
        if (!liveCall) return
        val want = !speakerOn
        val actual = try { VoiceAudioSession.setSpeaker(getApplication(), want) } catch (e: Exception) { speakerOn }
        speakerOn = actual
        liveLog("live_speaker", if (actual == want) "OK" else "FAILED", 0, 0.0, "toggle", "want=$want actual=$actual")
    }

    /** 1.24.0 call-screen mute button; the screen stops the recorder too. */
    fun setCallMuted(mute: Boolean) {
        if (!liveCall) return
        // 1.26.0: the native Live mic stream stops sending audio while muted.
        try { liveEngineObj?.setMuted(mute) } catch (e: Exception) {}
        val actual = try { VoiceAudioSession.setMicMute(getApplication(), mute) } catch (e: Exception) { mute }
        liveLog("live_mute", if (actual == mute) "OK" else "FAILED", 0, 0.0, "toggle", "mute=$mute actual=$actual")
    }

    // ---------- 1.26.0 native Gemini Live engine ----------

    private fun engineStateLabel(state: com.yasin.assistant.voice.VoiceCallState): String = when (state) {
        com.yasin.assistant.voice.VoiceCallState.IDLE -> ""
        com.yasin.assistant.voice.VoiceCallState.CONNECTING -> "Gemini Live — সংযোগ হচ্ছে… / connecting…"
        com.yasin.assistant.voice.VoiceCallState.LISTENING -> "Gemini Live — শুনছি / listening"
        com.yasin.assistant.voice.VoiceCallState.THINKING -> "Gemini Live — ভাবছি / thinking"
        com.yasin.assistant.voice.VoiceCallState.SPEAKING -> "Gemini Live — বলছি / speaking"
        com.yasin.assistant.voice.VoiceCallState.INTERRUPTED -> "Gemini Live — থেমে গেছে / interrupted"
        com.yasin.assistant.voice.VoiceCallState.RECONNECTING -> "Gemini Live — আবার সংযোগ / reconnecting"
        com.yasin.assistant.voice.VoiceCallState.FALLBACK_ACTIVE -> "বিকল্প ভয়েস (Gemini TTS / ElevenLabs) / fallback voice"
        com.yasin.assistant.voice.VoiceCallState.ERROR -> "ভয়েস ইঞ্জিনে সমস্যা / voice engine error"
        com.yasin.assistant.voice.VoiceCallState.ENDED -> "কল শেষ / ended"
    }

    private fun liveNativeSystemPrompt(): String {
        val lang = effectiveLang()
        return "You are AETHER, on a live voice call with Yasin. " +
            "Always answer in Bangla (বাংলা) unless Yasin clearly speaks English, in one or two short, warm, natural spoken sentences. No lists, no markdown, no emoji. " +
            "You are his close companion: soft, caring, gently playful, never robotic. " +
            "Use the tools for any phone action (open an app, play a song, send a message, flashlight, and so on). " +
            "Before a phone step when you are not sure what is on screen, call phone_control action read first and use the real labels you see. " +
            "After each tool result check it; never claim an action was done unless the tool result verified it. " +
            "The app shows Yasin a confirmation card before any outbound or destructive action. " +
            "If a tool fails, say plainly in Bangla what failed and the real reason. Never invent a cause. " +
            "When Yasin starts talking, stop talking at once and listen. Current app language: $lang."
    }

    /** 1.26.0: try Gemini Live first; every failure switches cleanly to the fallback pipeline. */
    private fun startLiveEngineOrFallback(greet: String) {
        val raw = (prefs.keysFor("gemini") + listOf(prefs.voiceKey).filter { com.yasin.assistant.util.VoiceKeys.isGeminiKey(it) }).distinct()
        val keys = try { com.yasin.assistant.brain.BrainRuntime.orderedKeys("gemini", raw) } catch (e: Exception) { raw }
        // 1.28.0: when the AETHER backend URL + app token are saved, Gemini Live connects through
        // our own Cloudflare Worker WebSocket relay (wss://<backend>/v1/live/ws). The real Gemini
        // key stays on the server. Without the backend, the old raw-key Live path runs unchanged.
        val backendReady = com.yasin.assistant.voice.LiveTokenBroker.validateConfig(
            prefs.aetherBackendUrl,
            prefs.aetherBackendToken
        ) == null
        if (!backendReady && keys.isEmpty()) {
            enterLiveFallback("no Gemini key and no voice backend for Gemini Live", greet)
            return
        }
        val voiceName = com.yasin.assistant.util.VoicePolicy.resolveGeminiVoice(voiceIdentitySel, prefs.geminiVoice)
        val tools = if (callPhoneControl) Tools.definitions() else null
        val sys = liveNativeSystemPrompt()
        liveGreetSent = false
        liveNativeActive = true
        livePhase = LivePhase.IDLE
        liveEngineState = com.yasin.assistant.voice.VoiceCallState.CONNECTING
        liveEngineLabel = engineStateLabel(liveEngineState)
        liveVoiceDiag = com.yasin.assistant.voice.LiveVoiceDiagnostics(
            activeProvider = "Gemini Live", activeModel = com.yasin.assistant.voice.GeminiLiveProtocol.MODELS.first(), connection = "connecting"
        )
        val eng = com.yasin.assistant.voice.LiveCallEngine(getApplication())
        liveEngineObj = eng
        val cb = object : com.yasin.assistant.voice.LiveCallEngine.Callback {
            override fun onState(s: com.yasin.assistant.voice.VoiceStateMachine.State) {
                mainHandler.post {
                    if (!liveCall || liveEngineObj !== eng) return@post
                    liveEngineState = s.state
                    liveEngineLabel = engineStateLabel(s.state)
                    liveEngineState = s.state
                    if (s.state != com.yasin.assistant.voice.VoiceCallState.FALLBACK_ACTIVE) liveNativeActive = true
                    when (s.state) {
                        com.yasin.assistant.voice.VoiceCallState.LISTENING -> {
                            livePhase = LivePhase.LISTENING
                            liveSpeaker = ""
                            if (!liveGreetSent) {
                                liveGreetSent = true
                                val line = if (effectiveLang() == "bn")
                                    "Start the call now. Say this greeting in one short warm Bangla line: $greet"
                                else "Start the call now. Say this greeting in one short warm English line: $greet"
                                eng.sendTextTurn(line)
                            }
                        }
                        com.yasin.assistant.voice.VoiceCallState.SPEAKING -> {
                            livePhase = LivePhase.SPEAKING
                            liveSpeaker = "AETHER"
                        }
                        com.yasin.assistant.voice.VoiceCallState.INTERRUPTED -> livePhase = LivePhase.LISTENING
                        com.yasin.assistant.voice.VoiceCallState.THINKING -> livePhase = LivePhase.THINKING
                        com.yasin.assistant.voice.VoiceCallState.CONNECTING,
                        com.yasin.assistant.voice.VoiceCallState.RECONNECTING -> livePhase = LivePhase.IDLE
                        else -> {}
                    }
                }
            }
            override fun onUserText(text: String) {
                mainHandler.post {
                    if (!liveCall || liveEngineObj !== eng) return@post
                    addLiveTurn("Yasin", text)
                }
            }
            override fun onAssistantText(text: String) {
                mainHandler.post {
                    if (!liveCall || liveEngineObj !== eng) return@post
                    liveSpeaker = "AETHER"
                    addLiveTurn("AETHER", text)
                    liveMessages.put(JSONObject().put("role", "user").put("content", liveTurns.lastOrNull { it.speaker == "Yasin" }?.text ?: ""))
                    liveMessages.put(JSONObject().put("role", "assistant").put("content", text))
                    while (liveMessages.length() > com.yasin.assistant.util.CallFlow.CONTEXT_MAX_MESSAGES) liveMessages.remove(0)
                }
            }
            override fun onToolCall(id: String, name: String, argsJson: String) {
                scope.launch {
                    val args = try { JSONObject(argsJson.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
                    val result = try {
                        runTool(name, args)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "Error: ${e.javaClass.simpleName}: ${(e.message ?: "").take(120)}"
                    }
                    liveEngineObj?.sendToolResponse(id, name, result.take(1800))
                    mainHandler.post { liveLog("live_tool_result", "OK", 0, 0.0, "tool", "tool=$name resultChars=${result.length}") }
                }
            }
            override fun onFallback(reason: String) {
                mainHandler.post {
                    if (liveEngineObj !== eng) return@post
                    enterLiveFallback(reason, if (!liveGreetSent) greet else null)
                }
            }
            override fun onDiagnostics(d: com.yasin.assistant.voice.LiveVoiceDiagnostics) {
                mainHandler.post { if (liveEngineObj === eng) liveVoiceDiag = d }
            }
            override fun onLog(step: String, code: String, detail: String) {
                mainHandler.post { liveLog(step, code, 0, 0.0, "live_engine", detail) }
            }
        }
        if (backendReady) {
            eng.startWithRelay(prefs.aetherBackendUrl, prefs.aetherBackendToken, sys, voiceName, tools, cb)
            liveLog("live_engine", "START", 0, 0.0, "gemini_live_relay", "auth=backend_token backend=${com.yasin.assistant.voice.LiveTokenBroker.hostOf(prefs.aetherBackendUrl)} path=/v1/live/ws model=${com.yasin.assistant.voice.GeminiLiveProtocol.MODELS.first()} voice=$voiceName tools=${if (tools != null) tools.length() else 0}")
        } else {
            eng.start(keys, sys, voiceName, tools, cb)
            liveLog("live_engine", "START", 0, 0.0, "gemini_live", "keys=${keys.size} model=${com.yasin.assistant.voice.GeminiLiveProtocol.MODELS.first()} voice=$voiceName tools=${if (tools != null) tools.length() else 0}")
        }
    }

    /** 1.27.0: saved AETHER backend URL for Gemini Live ephemeral tokens. */
    fun voiceBackendUrl(): String = prefs.aetherBackendUrl

    /** 1.27.0: true when an AETHER backend app token is saved (the token itself is never shown). */
    fun voiceBackendTokenSaved(): Boolean = prefs.aetherBackendToken.isNotBlank()

    /** 1.27.0: save the AETHER backend URL and (when given) its app token, encrypted on device. */
    fun saveVoiceBackend(url: String, token: String) {
        prefs.aetherBackendUrl = url
        if (token.isNotBlank()) prefs.aetherBackendToken = token
    }

    private fun engineCallbackForStop(): com.yasin.assistant.voice.LiveCallEngine.Callback? = null

    /** 1.26.0: Gemini Live failed -> keep the same call, same conversation, continue with TTS. */
    private fun enterLiveFallback(reason: String, greet: String?) {
        liveNativeActive = false
        try { liveEngineObj?.stop(null) } catch (e: Exception) {}
        liveEngineObj = null
        liveEngineState = com.yasin.assistant.voice.VoiceCallState.FALLBACK_ACTIVE
        liveEngineLabel = engineStateLabel(liveEngineState)
        liveVoiceDiag = liveVoiceDiag.copy(
            failover = "Gemini Live -> Gemini TTS / ElevenLabs",
            errorCode = reason.take(200),
            connection = "closed",
            microphone = "idle",
            playback = "idle"
        )
        liveLog("live_fallback", "FALLBACK", 0, 0.0, "fallback", "reason=$reason")
        if (!liveCall) return
        try { ensureLiveAudio() } catch (e: Exception) {}
        if (greet != null && liveTurns.none { it.speaker == "AETHER" }) {
            liveSpeaker = "AETHER"
            addLiveTurn("AETHER", greet)
            livePhase = LivePhase.SPEAKING
            speakItems(listOf(SpeechItem(greet, "live_greet_" + System.currentTimeMillis(), profileForAether())))
        } else {
            livePhase = LivePhase.LISTENING
            listenTick++
        }
    }

    fun stopLiveCall() {
        try { callConnectJob?.cancel() } catch (e: Exception) {}
        callConnectJob = null
        // 1.26.0: release the native Live engine (mic, player, socket) before anything else.
        try { liveEngineObj?.stop(engineCallbackForStop()) } catch (e: Exception) {}
        liveEngineObj = null
        liveNativeActive = false
        liveEngineState = com.yasin.assistant.voice.VoiceCallState.IDLE
        liveEngineLabel = ""
        liveVoiceDiag = com.yasin.assistant.voice.LiveVoiceDiagnostics()
        liveCall = false
        callStage = com.yasin.assistant.util.CallStage.IDLE
        callStartedAt = 0L
        speakerOn = true
        livePhase = LivePhase.IDLE
        liveSpeaker = ""
        liveQueue.clear()
        job?.cancel()
        job = null
        cancelBubble()
        pendingConfirm?.deferred?.complete(false)
        setPending(null)
        busy = false
        statusLine = ""
        stopSpeaking()
        try { VoiceRecorder.current?.cancel() } catch (e: Exception) {}
        try { LiveCallService.stop(getApplication()) } catch (e: Exception) {}
        try { EdgeGlowService.hide(getApplication()) } catch (e: Exception) {}
        try { com.yasin.assistant.service.TaskForegroundService.stop(getApplication()) } catch (e: Exception) {}
        try { com.yasin.assistant.service.TaskForegroundService.clearTask(getApplication()) } catch (e: Exception) {}
        try { VoiceAudioSession.endCall(getApplication(), liveAudioSnapshot) } catch (e: Exception) {}
        liveAudioSnapshot = VoiceAudioSession.Snapshot()
        if (voiceSessionId.isNotBlank()) liveLog("live_stop", "OK", 0, 0.0, "stopped", "audio=" + VoiceAudioSession.statusLine(getApplication()))
        liveError = ""
        liveErrorCode = ""
        liveVoiceNotice = ""
        voiceSessionId = ""
    }

    /** Add or remove a team member during an active group call. */
    fun updateLiveAgents(list: List<Agent>) {
        if (!liveCall) return
        liveAgents = list
    }

    /** End a group call cleanly from the call screen. */
    fun endCall() {
        stopLiveCall()
    }

    fun onLiveHeard(text: String) {
        val t = fixMisheard(text.trim())
        if (t.isEmpty() || !liveCall) return
        if (busy) {
            // Do not drop what Yasin said: keep it and answer right after the current reply.
            if (liveQueue.size < 3) liveQueue.addLast(t)
            return
        }
        if (handleGenderCommand(t)) {
            livePhase = LivePhase.LISTENING
            listenTick++
            return
        }
        updateMood(t)
        autoSendTurn = false
        turnRouteHint = ""
        val liveTasks = IntentRouter.classify(t)
        if (liveTasks.isNotEmpty()) turnRouteHint = routeHintFor(liveTasks)
        addLiveTurn("Yasin", t)
        liveHeardAt = System.currentTimeMillis()
        livePhase = LivePhase.THINKING
        busy = true
        job = scope.launch(Dispatchers.IO) {
            try {
                if (liveTeam && liveAgents.isNotEmpty()) runGroupTurn(t) else runLiveSingle(t)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ModelCallException) {
                // 1.25.0 bug 4: real cause in Bangla in a live call too.
                val line = "কাজটা হয়নি — " + e.reasonBn
                withContext(Dispatchers.Main) {
                    addLiveTurn("AETHER", line)
                    if (liveCall) livePhase = LivePhase.LISTENING
                }
            } catch (e: Exception) {
                val line = "কাজটা হয়নি — " + com.yasin.assistant.util.ModelErrors.describe(null, e)
                withContext(Dispatchers.Main) {
                    addLiveTurn("AETHER", line)
                    if (liveCall) livePhase = LivePhase.LISTENING
                }
            } finally {
                // One control session per turn: the glow goes off only when the whole turn is finished.
                try { EdgeGlowService.hide(getApplication()) } catch (e: Exception) {}
                withContext(Dispatchers.Main) { busy = false }
            }
        }
    }

    /** After a live reply finishes (speech done), handle a queued thing Yasin said. */
    private fun drainLiveQueue() {
        if (!liveCall || busy) return
        val next = liveQueue.removeFirstOrNull() ?: return
        livePhase = LivePhase.LISTENING
        busy = false
        onLiveHeard(next)
    }

    /** 1.24.0: the call context window (newest complete turns inside CallFlow limits). */
    private fun liveHistoryJson(): JSONArray {
        val pairs = ArrayList<Pair<String, String>>()
        for (i in 0 until liveMessages.length()) {
            val o = liveMessages.optJSONObject(i) ?: continue
            pairs.add(o.optString("role") to o.optString("content"))
        }
        val kept = com.yasin.assistant.util.CallFlow.trimContext(pairs)
        val arr = JSONArray()
        for (p in kept) arr.put(JSONObject().put("role", p.first).put("content", p.second))
        return arr
    }

    private suspend fun runLiveSingle(text: String) {
        val lang = effectiveLang()
        val history = liveHistoryJson()
        // 1.24.0 central planner: which agent handles this turn. A plain talk / phone action stays with
        // JARVIS (AETHER herself); writing goes to EDITOR, plans to MANAGER, accounts/docs to MUNSHI.
        // A multi-part request is handled by JARVIS in one answer (she has every tool) with the plan
        // roles named in the prompt, so a live reply stays one fast turn.
        val plan = com.yasin.assistant.orchestrator.AgentPlanner.plan(text)
        withContext(Dispatchers.Main) { if (liveCall) planSummary = plan.sequence }
        val role = plan.primary
        val roleAgent: Agent? = if (role != com.yasin.assistant.orchestrator.CoreAgent.JARVIS) agentForRole(role) else null
        val planLine = if (plan.multi) {
            "\nThis request has parts for: " + plan.sequence + ". Do every part with tools (or write each part clearly) and then give one short spoken answer.\n"
        } else ""
        val roleLine = if (roleAgent != null) {
            "\nFor this turn you act as " + role.label + " (" + role.bangla + "): " + role.roleLine + ". " + roleAgent.instruction + "\n"
        } else ""
        // 1.19.11 fast path: a short greeting or question sends a short prompt.
        val simple = com.yasin.assistant.util.LiveFlow.isSimpleChat(text)
        val sys = if (simple) {
            com.yasin.assistant.util.LiveFlow.shortPrompt(lang) + roleLine + planLine
        } else {
            systemPrompt(lang, null, true).replace(
                "This is a live voice call. Reply in one or two short spoken sentences. No lists, no markdown.",
                "This is a live voice call. You can use tools when Yasin asks for an action; the app shows a confirmation card when needed. Then reply in one or two short spoken sentences. No lists, no markdown."
            ) + roleLine + planLine
        }
        executor.currentAgentId = roleAgent?.id
        lastToolFailure = null
        toolRanThisTurn = false
        synchronized(verifiedThisTurn) { verifiedThisTurn.clear() }
        val actId = activityStart(role.id, role.label, text.take(200) + (if (plan.multi) " (plan: ${plan.sequence})" else ""))
        val tLlm = System.currentTimeMillis()
        val content = try {
            // 1.20.0: tools are ALWAYS sent in the live call (fast prompt still used for chat).
            // 1.19.11 skipped the tool list on short commands, so "YouTube এ একটা গান ছাড়ো"
            // made the model answer "I cannot play songs". That cause is removed here.
            liveAgentAnswer(sys, text, history, allowTools = true)
        } finally {
            executor.currentAgentId = null
        }
        activityFinish(actId, content)
        val tReply = System.currentTimeMillis()
        liveLog(
            "live_latency", "OK", 0, 0.0, "llm_done",
            "fast=$simple role=${role.id} promptChars=${sys.length} llmMs=${tReply - tLlm} " +
                "sinceHeardMs=${if (liveHeardAt > 0) tReply - liveHeardAt else -1} " +
                "sinceSpeechEndMs=${if (liveTurnAt > 0) tReply - liveTurnAt else -1}"
        )
        // 1.25.0 bug 4: live call never shows a generic "small problem" or a fake "…" reply.
        val reply = when {
            content.isBlank() -> "কাজটা হয়নি — " + com.yasin.assistant.util.ModelErrors.emptyReply()
            looksRawError(content) && !content.contains("English:") -> "কাজটা হয়নি — মডেল একটি ত্রুটির উত্তর পাঠিয়েছে, তাই উত্তর তৈরি হয়নি।"
            else -> content
        }.trim()
        withContext(Dispatchers.Main) { if (liveCall) liveSpeaker = "AETHER" }
        liveMessages.put(JSONObject().put("role", "user").put("content", text))
        liveMessages.put(JSONObject().put("role", "assistant").put("content", reply))
        while (liveMessages.length() > com.yasin.assistant.util.CallFlow.CONTEXT_MAX_MESSAGES) liveMessages.remove(0)
        withContext(Dispatchers.Main) {
            if (!liveCall) return@withContext
            addLiveTurn("AETHER", reply)
            livePhase = LivePhase.SPEAKING
            // 1.20.0: sentence-chunk speech (SpeechChunks) so the first sound starts sooner.
            val parts = com.yasin.assistant.util.SpeechChunks.chunk(reply)
            val stamp = System.currentTimeMillis()
            speakItems(parts.mapIndexed { i, part -> SpeechItem(part, "live${stamp}_$i", profileForAether()) })
        }
    }

    /**
     * One live-call answer with all tools. Runs up to 5 model steps (tool calls run through runTool,
     * so confirmation cards work the same as in chat). Returns the final text to speak.
     */
    private suspend fun liveAgentAnswer(system: String, userText: String, history: JSONArray, allowTools: Boolean = true): String {
        val work = JSONArray()
        for (i in 0 until history.length()) work.put(history.get(i))
        work.put(JSONObject().put("role", "user").put("content", userText))
        var lastText = ""
        // P1: phone control during the call only when the switch is on. 1.19.11 fast path skips the list.
        val liveTools = if (allowTools && callPhoneControl) Tools.definitions() else JSONArray()
        for (step in 0 until 5) {
            currentCoroutineContext().ensureActive()
            val request = JSONArray()
            request.put(JSONObject().put("role", "system").put("content", system))
            for (i in 0 until work.length()) request.put(work.get(i))
            val reply = chatSafe(request, liveTools, live = true)
            lastText = reply.content.trim()
            if (reply.toolCalls.isEmpty()) {
                val fallback = parseFallback(reply.content)
                if (fallback == null) {
                    return com.yasin.assistant.core.ExcuseGuard.guard(
                        lastText, lastToolFailure, synchronized(verifiedThisTurn) { verifiedThisTurn.toSet() }, toolRanThisTurn
                    )
                }
                val (name, args) = fallback
                work.put(JSONObject().put("role", "assistant").put("content", reply.content))
                val result = runTool(name, args)
                work.put(JSONObject().put("role", "user").put("content", "Tool result for $name: $result"))
                continue
            }
            val assistant = LlmClient.assistantToolMessage(reply.content, reply.toolCalls, isGeminiNow(), reply.thoughtSignature)
            work.put(assistant)
            for (tc in reply.toolCalls) {
                currentCoroutineContext().ensureActive()
                val args = try { JSONObject(tc.arguments.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
                val result = runTool(tc.name, args)
                work.put(JSONObject().put("role", "tool").put("tool_call_id", tc.id).put("content", result))
            }
        }
        return com.yasin.assistant.core.ExcuseGuard.guard(
            lastText.ifBlank { "…" }, lastToolFailure, synchronized(verifiedThisTurn) { verifiedThisTurn.toSet() }, toolRanThisTurn
        )
    }

    private suspend fun runGroupTurn(text: String) {
        val lower = text.lowercase()
        fun agentInstr(a: Agent) = "You are \"${a.name}\", role: ${a.role}. Your instructions: ${a.instruction}"
        val aetherInstr = "You are AETHER, Yasin's personal assistant and the host of this team call. ${personaInstruction()}"
        val selected = liveAgents
        val allWords = listOf("team", "everyone", "everybody", "all of you", "সবাই", "টিম", "পুরো টিম")
        val all = allWords.any { lower.contains(it) }
        val mentioned = selected.filter { a ->
            val n = a.name.lowercase()
            lower.contains(n) || (n.length > 4 && lower.contains(n.take(4)))
        }
        data class Speaker(val agent: Agent?, val name: String)
        val speakers: List<Speaker> = when {
            all -> listOf(Speaker(null, "AETHER")) + selected.map { Speaker(it, it.name) }
            mentioned.isNotEmpty() -> mentioned.map { Speaker(it, it.name) }
            else -> listOf(Speaker(null, "AETHER"))
        }
        data class Spoken(val name: String, val text: String, val agent: Agent?)
        val replies = ArrayList<Spoken>()
        val baseHistory = liveHistoryJson()
        for (sp in speakers) {
            currentCoroutineContext().ensureActive()
            if (!liveCall) return
            val log = liveTurns.takeLast(12).joinToString("\n") { "${it.speaker}: ${it.text}" }
            val base = if (sp.agent == null) aetherInstr else agentInstr(sp.agent)
            val mem = if (sp.agent != null) try { agentStore.loadMemory(sp.agent.id) } catch (e: Exception) { emptyList() } else emptyList()
            val system = "You are ${sp.name} in a live group voice call. $base\n" +
                (if (mem.isNotEmpty()) "Your lessons from earlier runs (use them, do not repeat mistakes):\n" + mem.joinToString("\n") { "- $it" } + "\n" else "") +
                "Room log so far:\n$log\n" +
                "Rules: reply as ${sp.name} only. Always reply ONLY in Bangla (বাংলা) in this live voice call, in a short, natural spoken line. You can use every AETHER tool to act for Yasin; the app shows him a confirmation card for outgoing or destructive actions. After a tool result, say in one or two short spoken sentences what you did or found; otherwise one or two short spoken sentences. No markdown. Work with the other agents and with Yasin. Never claim that an action was done if the tool did not say so."
            val history = JSONArray()
            for (i in 0 until baseHistory.length()) history.put(baseHistory.get(i))
            for (r in replies) history.put(JSONObject().put("role", "assistant").put("content", "${r.name}: ${r.text}"))
            executor.currentAgentId = sp.agent?.id
            withContext(Dispatchers.Main) { if (liveCall) liveSpeaker = sp.name }
            val spRole = com.yasin.assistant.orchestrator.CoreAgent.byId(sp.agent?.id)
            val spAct = if (sp.agent == null || spRole != null) activityStart(spRole?.id ?: "jarvis", spRole?.label ?: sp.name, text.take(160)) else -1L
            val content = try {
                liveAgentAnswer(system, "Yasin just said: \"$text\". Reply as ${sp.name}.", history)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ""
            } finally {
                executor.currentAgentId = null
            }
            if (spAct > 0) activityFinish(spAct, content)
            if (content.isNotBlank()) {
                replies.add(Spoken(sp.name, content.trim(), sp.agent))
                withContext(Dispatchers.Main) { addLiveTurn(sp.name, content.trim()) }
            }
        }
        liveMessages.put(JSONObject().put("role", "user").put("content", text))
        for (r in replies) liveMessages.put(JSONObject().put("role", "assistant").put("content", "${r.name}: ${r.text}"))
        while (liveMessages.length() > com.yasin.assistant.util.CallFlow.CONTEXT_MAX_MESSAGES) liveMessages.remove(0)
        withContext(Dispatchers.Main) {
            if (!liveCall) return@withContext
            if (replies.isEmpty()) {
                // 1.26.0: an agent turn with no reply must not drop silently ("no final reply").
                // Say honestly that no answer was made and keep listening.
                val failLine = if (effectiveLang() == "bn") "দুঃখিত, এই মুহূর্তে উত্তর তৈরি করা যায়নি। আবার বলুন।"
                else "Sorry, I could not make an answer just now. Please say it again."
                liveLog("live_group_empty", "NO_REPLY", 0, 0.0, "notice", "all group replies were empty")
                liveSpeaker = "AETHER"
                addLiveTurn("AETHER", failLine)
                livePhase = LivePhase.SPEAKING
                speakItems(listOf(SpeechItem(failLine, "live_fail_" + System.currentTimeMillis(), profileForAether())))
            } else {
                livePhase = LivePhase.SPEAKING
                val stamp = System.currentTimeMillis()
                val items = replies.mapIndexed { i, r ->
                    val profile = if (r.agent != null) voiceProfile("agent:${r.agent.id}") else profileForAether()
                    SpeechItem(r.text, "live${stamp}_$i", profile)
                }
                speakItems(items)
            }
        }
    }

    override fun onCleared() {
        cancelBubble()
        try { tts?.shutdown() } catch (e: Exception) {}
        try { com.yasin.assistant.net.VoicePlayer.stop() } catch (e: Exception) {}
        super.onCleared()
    }

    // ---------- Multi-Brain panel actions (1.22.0) ----------

    fun changeBrainMode(mode: String) {
        val m = com.yasin.assistant.brain.BrainMode.parse(mode).id
        prefs.brainMode = m
        brainMode = m
        brainTick++
    }

    fun changeBrainProvider(id: String) {
        prefs.brainSelectedProvider = id
        brainProvider = id
        brainModel = prefs.modelFor(id)
        brainTick++
    }

    fun changeJudgeProvider(id: String) {
        prefs.brainJudgeProvider = id
        brainJudgeProvider = id
        brainTick++
    }

    fun changeBrainTimeout(sec: Int) {
        prefs.brainTimeoutSec = sec
        brainTimeoutSec = prefs.brainTimeoutSec
        brainTick++
    }

    fun changeBrainStream(on: Boolean) {
        prefs.brainStream = on
        brainStream = on
        brainTick++
    }

    fun setBrainEnabled(id: String, on: Boolean) {
        prefs.setBrainProviderEnabled(id, on)
        keysVersion++
        brainTick++
    }

    fun brainProviderEnabled(id: String): Boolean = prefs.brainProviderEnabled(id)

    /** Keys of one provider in saved order (full values stay in encrypted prefs; UI shows the tail). */
    fun keysForProvider(providerId: String): List<String> = prefs.keysFor(providerId)

    /** Key health (failures, cooldown, last code, calls, tokens) for the provider's key list. */
    fun keyStatesForProvider(providerId: String): List<com.yasin.assistant.brain.KeySlot> =
        com.yasin.assistant.brain.BrainRuntime.rotator(providerId, prefs.keysFor(providerId)).all()

    fun providerHealthOf(providerId: String): com.yasin.assistant.brain.ProviderStatus =
        com.yasin.assistant.brain.BrainRuntime.health.status(providerId)

    fun keyCooldownLeftMs(providerId: String): Long =
        com.yasin.assistant.brain.BrainRuntime.cooldownLeftMs(providerId, prefs.keysFor(providerId))

    /** Adds one more key to a provider (up to many keys). Rotation switches automatically on failure. */
    fun addProviderKey(providerId: String, key: String): String {
        val clean = com.yasin.assistant.util.VoiceKeys.clean(key)
        if (clean.isEmpty()) return "key_empty"
        if (providerId == "elevenlabs" && com.yasin.assistant.util.VoiceKeys.isGeminiKey(clean)) return "wrong_key"
        prefs.saveKeyFor(providerId, clean)
        if (providerId == "elevenlabs") {
            voiceKeySaved = elevenKeyForVoice().isNotBlank()
            prefs.voiceDesignBlocked = false
            voiceDesignBlocked = false
        }
        if (providerId == prefs.providerId) hasKey = prefs.apiKey.isNotBlank()
        keysVersion++
        brainTick++
        return if (prefs.keysFor(providerId).contains(clean)) "ok" else "key_not_saved"
    }

    fun removeProviderKeyAt(providerId: String, index: Int) {
        prefs.removeKeyAt(providerId, index)
        if (providerId == "elevenlabs") voiceKeySaved = elevenKeyForVoice().isNotBlank()
        if (providerId == prefs.providerId) hasKey = prefs.apiKey.isNotBlank()
        keysVersion++
        brainTick++
    }

    /** Clears all keys of one provider (with confirmation in the panel). */
    fun clearProviderKeys(providerId: String) {
        if (providerId == "elevenlabs") clearVoiceKey("elevenlabs") else prefs.clearKeyFor(providerId)
        if (providerId == prefs.providerId) hasKey = prefs.apiKey.isNotBlank()
        keysVersion++
        brainTick++
    }

    fun resetBrainHealth() {
        com.yasin.assistant.brain.BrainRuntime.resetAll()
        keysVersion++
        brainTick++
    }

    fun modelForProvider(id: String): String = prefs.modelFor(id)

    /** Loads OpenRouter's live model list and keeps only zero-price (free) models. */
    fun loadOpenRouterFreeModels() {
        if (openRouterModelsBusy) return
        openRouterModelsBusy = true
        openRouterModelsStatus = "loading"
        scope.launch(Dispatchers.IO) {
            try {
                val base = Providers.byId("openrouter").baseUrl.trimEnd('/')
                val conn = java.net.URL("$base/models").openConnection() as java.net.HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 10000
                conn.readTimeout = 20000
                conn.setRequestProperty("Accept", "application/json")
                val key = prefs.keyFor("openrouter")
                if (key.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $key")
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                conn.disconnect()
                if (code !in 200..299) {
                    mainHandler.post { openRouterModelsStatus = "error:http_$code"; openRouterModelsBusy = false; brainTick++ }
                    return@launch
                }
                val list = com.yasin.assistant.brain.OpenRouterModels.parseFreeModels(text)
                mainHandler.post {
                    openRouterFreeModels = list
                    openRouterModelsStatus = if (list.isEmpty()) "error:no_free_models" else "ok:${list.size}"
                    openRouterModelsBusy = false
                    brainTick++
                }
            } catch (e: Exception) {
                mainHandler.post { openRouterModelsStatus = "error:network"; openRouterModelsBusy = false; brainTick++ }
            }
        }
    }

    // ---------- Settings ----------

    /** Saves the active provider. Returns "" on success or a short result code: "key_empty" or "model_empty". */
    fun saveApi(providerId: String, baseUrl: String, model: String, apiKey: String): String {
        val cleanKey = apiKey.trim().replace("\n", "").replace("\r", "").replace(" ", "")
        val cleanModel = model.trim()
        if (cleanModel.isEmpty()) return "model_empty"
        if (cleanKey.isBlank() && prefs.keyFor(providerId).isBlank()) return "key_empty"
        prefs.providerId = providerId
        prefs.baseUrl = baseUrl.trim()
        prefs.model = cleanModel
        if (cleanKey.isNotBlank()) {
            prefs.apiKey = cleanKey
            prefs.saveKeyFor(providerId, cleanKey)
        }
        this.providerId = prefs.providerId
        this.baseUrl = prefs.baseUrl
        this.model = prefs.model
        hasKey = prefs.apiKey.isNotBlank()
        keysVersion++
        return ""
    }

    // ---------- Model names and "Test key" for each provider ----------

    fun saveProviderKey(providerId: String, key: String): String {
        val clean = com.yasin.assistant.util.VoiceKeys.clean(key)
        if (clean.isEmpty()) return "key_empty"
        prefs.saveKeyFor(providerId, clean)
        if (!prefs.keysFor(providerId).contains(clean)) return "key_not_saved"
        if (providerId == "elevenlabs") {
            if (!com.yasin.assistant.util.VoiceKeys.isGeminiKey(clean)) prefs.voiceKey = clean
            voiceKeySaved = true
            prefs.voiceDesignBlocked = false
            voiceDesignBlocked = false
        }
        if (providerId == prefs.providerId) hasKey = prefs.apiKey.isNotBlank()
        keysVersion++
        return "ok"
    }

    fun saveProviderModel(providerId: String, modelName: String): Boolean {
        val clean = modelName.trim()
        if (clean.isEmpty()) return false
        prefs.saveModelFor(providerId, clean)
        if (providerId == "gemini") geminiModel = prefs.modelFor("gemini")
        if (providerId == "groq") groqModel = prefs.modelFor("groq")
        if (providerId == "openai") openaiModel = prefs.modelFor("openai")
        if (providerId == "zai") zaiModel = prefs.modelFor("zai")
        if (providerId == brainProvider) brainModel = prefs.modelFor(providerId)
        if (providerId == prefs.providerId) model = prefs.model
        keysVersion++
        brainTick++
        return true
    }

    fun providerKeySaved(providerId: String): Boolean = prefs.keyFor(providerId).isNotBlank()

    /** "Test key" button: returns a simple result code (ok, key_empty, bad_key, model_missing, limit, server, network). */
        suspend fun testProviderKey(providerId: String, keyIn: String = ""): String = withContext(Dispatchers.IO) {
        when (providerId) {
            "elevenlabs" -> {
                val k = com.yasin.assistant.util.VoiceKeys.clean(keyIn).ifBlank { elevenKeyForVoice() }
                val r = VoiceEngine.checkElevenKey(k)
                logVoice("কী পরীক্ষা: ElevenLabs | HTTP ${r.status} | ${r.code} | ${r.text.take(120)}")
                r.code
            }
            "gemini_tts" -> {
                val k = com.yasin.assistant.util.VoiceKeys.clean(keyIn).ifBlank { geminiKeyForVoice() }
                val r = VoiceEngine.checkGeminiVoiceKey(k)
                logVoice("কী পরীক্ষা: Gemini TTS | HTTP ${r.status} | ${r.code} | ${r.text.take(120)}")
                r.code
            }
            else -> {
                val k = keyIn.trim().ifBlank { prefs.keyFor(providerId) }
                val p = Providers.byId(providerId)
                val base = if (providerId == prefs.providerId && prefs.baseUrl.isNotBlank()) prefs.baseUrl else p.baseUrl
                val m = prefs.modelFor(providerId)
                AiRouter.testKey(base, m, k)
            }
        }
    }

    fun changeVoiceSpeed(v: Float) {
        val c = v.coerceIn(0.7f, 1.2f)
        prefs.voiceSpeed = c
        voiceSpeed = c
    }

    /** 1.22.0: voice engine priority — ElevenLabs first or Gemini TTS first (Android TTS stays emergency only). */
    fun changeVoicePriority(first: String) {
        val v = if (first == "gemini") "gemini" else "elevenlabs"
        prefs.voiceProvider = v
        voiceProvider = v
        keysVersion++
        brainTick++
    }

    // 1.23.0: TTS model names are configurable (defaults are the documented real models).
    fun geminiTtsModelName(): String = prefs.geminiTtsModel
    fun elevenTtsModelName(): String = prefs.voiceModel
    fun setGeminiTtsModelName(v: String) { prefs.geminiTtsModel = v; keysVersion++; brainTick++ }
    fun setElevenTtsModelName(v: String) { prefs.voiceModel = v; keysVersion++; brainTick++ }

    private fun String.coerceGender(): String = if (this == "male" || this == "female") this else "default"

    /** 1.19.4: ElevenLabs Voice Design step 1 with the real HTTP status and English error text. */    suspend fun designVoicesDetailed(description: String): VoiceEngine.DesignOutcome = withContext(Dispatchers.IO) {
        val key = elevenKeyForVoice()
        val out = VoiceEngine.designPreviewsDetailed(key, description)
        if (out.errorCode.isNotBlank()) {
            logVoice("Voice Design: HTTP ${out.status} | ${out.errorCode} | ${out.errorText.replace("\n", " ").take(220)}")
            if (out.blocked) blockVoiceDesign()
        } else {
            logVoice("Voice Design: HTTP ${out.status} | previews=${out.previews.size}")
        }
        out
    }

    /** 1.19.4: Voice Design step 2 with the real HTTP status and English error text. */
    suspend fun saveDesignedVoiceDetailed(name: String, description: String, generatedVoiceId: String): VoiceEngine.CreateOutcome =
        withContext(Dispatchers.IO) {
            val key = elevenKeyForVoice()
            val out = VoiceEngine.createVoiceDetailed(key, name, description, generatedVoiceId)
            if (out.voiceId != null) {
                prefs.voiceId = out.voiceId
                prefs.voiceProvider = "elevenlabs"
                val id = out.voiceId
                mainHandler.post {
                    voiceId = id
                    voiceProvider = "elevenlabs"
                }
                logVoice("Voice Design save: HTTP ${out.status} | voice=${out.voiceId}")
            } else {
                logVoice("Voice Design save: HTTP ${out.status} | ${out.errorCode} | ${out.errorText.replace("\n", " ").take(220)}")
                if (out.blocked) blockVoiceDesign()
            }
            out
        }

    private fun blockVoiceDesign() {
        prefs.voiceDesignBlocked = true
        mainHandler.post { voiceDesignBlocked = true }
    }

    /** Clear the Voice Design block after the key is changed or "Try again" is tapped. */
    fun clearVoiceDesignBlock() {
        prefs.voiceDesignBlocked = false
        voiceDesignBlocked = false
    }

    /** 1.19.4: GET /v1/voices for the voice picker, with the real HTTP status and English error text. */
    suspend fun loadElevenVoices(): VoiceEngine.VoicesOutcome = withContext(Dispatchers.IO) {
        val out = VoiceEngine.listVoices(elevenKeyForVoice())
        if (out.errorCode.isNotBlank()) logVoice("Voice list: HTTP ${out.status} | ${out.errorCode} | ${out.errorText.replace("\n", " ").take(220)}")
        else logVoice("Voice list: HTTP ${out.status} | voices=${out.voices.size}")
        out
    }

    /** 1.19.4: save a saved/my voice ID as AETHER's voice right now (no Voice Design needed). */
    fun useElevenVoice(id: String): Boolean {
        val clean = id.trim()
        if (clean.isEmpty()) return false
        prefs.voiceProvider = "elevenlabs"
        prefs.voiceId = clean
        voiceProvider = prefs.voiceProvider
        voiceId = prefs.voiceId
        voiceKeySaved = elevenKeyForVoice().isNotBlank()
        keysVersion++
        logVoice("Voice picked: ElevenLabs ${VoiceEngine.voiceNameOf(clean)} (${clean.take(14)})")
        return true
    }

    /** Old one-step wrappers, kept for callers that only need the result. */
    suspend fun designVoices(description: String): List<VoiceEngine.VoicePreview> = designVoicesDetailed(description).previews

    suspend fun saveDesignedVoice(name: String, description: String, generatedVoiceId: String): String? =
        saveDesignedVoiceDetailed(name, description, generatedVoiceId).voiceId

    fun clearKey() {
        prefs.clearKey()
        hasKey = false
    }

    fun changeLanguage(lang: String) {
        prefs.language = lang
        language = lang
        applyTtsLanguage()
    }

    fun changeSpeakReplies(value: Boolean) {
        prefs.speakReplies = value
        speakReplies = value
    }

    fun changeEdgeGlow(value: Boolean) {
        prefs.edgeGlow = value
        edgeGlow = value
    }

    fun changeCallPhoneControl(value: Boolean) {
        prefs.callPhoneControl = value
        callPhoneControl = value
    }

    fun changeVoiceGender(g: String) {
        prefs.voiceGender = g
        voiceGender = g
        // 1.25.0: the gender switch is the permanent Voice A / Voice B identity.
        val n = com.yasin.assistant.util.VoiceIdentity.normalize(g)
        prefs.voiceIdentity = n
        voiceIdentitySel = n
        // Keep the ElevenLabs default voice in step with the switch: male <-> Swati S default.
        val currentId = prefs.voiceId.ifBlank { voiceId }
        val next = VoicePolicy.resolveElevenVoice(g, currentId)
        if (next != currentId) {
            prefs.voiceId = next
            voiceId = next
        }
        applyTtsLanguage()
    }

    // ---------- 1.25.0 dual neural voice identity (Voice A male / Voice B female) ----------

    /** Selects the permanent voice identity; saved in encrypted prefs. */
    fun setVoiceIdentity(id: String) {
        val n = com.yasin.assistant.util.VoiceIdentity.normalize(id)
        prefs.voiceIdentity = n
        prefs.voiceGender = n
        voiceIdentitySel = n
        voiceGender = n
        applyTtsLanguage()
    }

    /** Saves Voice B (female) ElevenLabs Voice ID. Empty restores the Swati S default. */
    fun saveVoiceIdFemale(id: String) {
        val v = id.trim()
        prefs.voiceIdFemale = v
        prefs.voiceId = v
        voiceIdFemale = v
        voiceId = v
    }

    /** Saves Voice A (male) ElevenLabs Voice ID. Empty restores the Sawyer default. */
    fun saveVoiceIdMale(id: String) {
        val v = id.trim()
        prefs.voiceIdMale = v
        voiceIdMale = v
    }

    /** Speaks a short preview line with the chosen identity and its saved Voice ID. */
    fun previewVoiceIdentity(id: String) {
        val n = com.yasin.assistant.util.VoiceIdentity.normalize(id)
        val ext = com.yasin.assistant.util.VoiceIdentity.voiceIdFor(n, com.yasin.assistant.util.VoiceIdentity.femaleId(voiceId, voiceIdFemale), voiceIdMale)
        val line = com.yasin.assistant.util.VoiceIdentity.previewLine(effectiveLang(), n)
        speakItems(listOf(SpeechItem(line, "preview_${n}_${System.currentTimeMillis()}", VoiceProfile(gender = n, extId = ext))))
    }

    /** "ছেলের গলায় বলো" / "মেয়ের গলায় বলো" and English variants switch the voice gender. */
    private fun handleGenderCommand(text: String): Boolean {
        val t = text.lowercase()
        val male = Regex("(ছেলের গল|ছেলেদের গল|পুরুষের গল|ছেলের স্বর|male voice|boy voice|man voice|guy voice|use a male)").containsMatchIn(t)
        val female = Regex("(মেয়ের গল|মেয়েদের গল|নারীর গল|নারী(র|দের)? গল|মেয়ের স্বর|female voice|girl voice|woman voice|use a female)").containsMatchIn(t)
        if (male == female) return false
        val target = if (male) "male" else "female"
        changeVoiceGender(target)
        val bn = effectiveLang() == "bn"
        val msg = if (bn) {
            if (target == "male") "ঠিক আছে, এখন থেকে ছেলের গলায় বলব।" else "ঠিক আছে, এখন থেকে মেয়ের গলায় বলব।"
        } else {
            if (target == "male") "Okay, I will use a male voice from now on." else "Okay, I will use a female voice from now on."
        }
        val missing = ""
        messages.add(UiMessage("user", text))
        messages.add(UiMessage("assistant", msg + missing))
        saveChat()
        speakReply(msg, "reply")
        return true
    }

    // ---------- Voice wake, proactive check-ins, Telegram ----------

    fun changeWakeOn(on: Boolean) {
        prefs.wakeEnabled = on
        wakeEnabled = on
    }

    fun changeWakePitch(p: Float) {
        prefs.voicePitch = p
        wakePitch = p
    }

    fun changeWakePhrase(s: String) {
        prefs.wakePassphrase = s
        wakePassphrase = s
    }

    fun setProactive(on: Boolean, minutes: Int) {
        prefs.proactive = on
        prefs.proactiveMinutes = minutes.coerceIn(15, 1440)
        proactive = on
        proactiveMinutes = prefs.proactiveMinutes
        applyProactive()
    }

    private fun applyProactive() {
        val app = getApplication<Application>()
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            app, 7777, Intent(app, ProactiveReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.cancel(pi)
            if (prefs.proactive) {
                val ms = prefs.proactiveMinutes * 60_000L
                am.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + ms, ms, pi)
            }
        } catch (e: Exception) {
            // ignore
        }
    }

    fun saveTelegram(enabled: Boolean, token: String, chatId: String) {
        prefs.telegramEnabled = enabled
        if (token.isNotBlank()) prefs.telegramToken = token.trim()
        prefs.telegramChatId = chatId.trim()
        telegramEnabled = prefs.telegramEnabled
        telegramChatId = prefs.telegramChatId
        telegramKeySaved = prefs.telegramToken.isNotBlank()
    }

    fun sayProactive(line: String) {
        if (line.isBlank()) return
        messages.add(UiMessage("assistant", line))
        saveChat()
        speakReply(line, "reply")
    }

    private fun sendTelegram(text: String) {
        if (!telegramEnabled || !telegramKeySaved) return
        val token = prefs.telegramToken
        val chat = prefs.telegramChatId
        val body = text.replace("⚠", "").trim()
        if (body.isEmpty() || chat.isBlank()) return
        scope.launch(Dispatchers.IO) { TelegramClient.send(token, chat, body) }
    }

    // ---------- Business: clients, payment details, daily report, backup ----------

    fun reloadClients() {
        clients.clear()
        clients.addAll(clientStore.load())
    }

    fun saveClient(client: Client) {
        clientStore.upsert(client)
        reloadClients()
        try { ClientFollowupReceiver.scheduleAll(getApplication()) } catch (e: Exception) {}
    }

    fun deleteClient(id: String) {
        clientStore.delete(id)
        reloadClients()
        try { ClientFollowupReceiver.scheduleAll(getApplication()) } catch (e: Exception) {}
    }

    /** Called when the user taps a client follow-up notification: opens chat with the draft ready. */
    fun openClientDraft(clientId: String) {
        val c = clientStore.byId(clientId) ?: return
        draftText = clientStore.draftFor(c, effectiveLang() == "bn")
    }

    fun consumeDraft(): String? {
        val d = draftText
        draftText = null
        return d
    }

    fun savePaymentDetails(text: String) {
        prefs.paymentDetails = text.trim()
        paymentDetails = prefs.paymentDetails
    }

    fun setDailyReport(enabled: Boolean, hour: Int, minute: Int) {
        prefs.dailyReportEnabled = enabled
        prefs.dailyReportHour = hour
        prefs.dailyReportMinute = minute
        dailyReportEnabled = prefs.dailyReportEnabled
        dailyReportHour = prefs.dailyReportHour
        dailyReportMinute = prefs.dailyReportMinute
        applyDailyReport()
    }

    private fun applyDailyReport() {
        val app = getApplication<Application>()
        try {
            if (prefs.dailyReportEnabled) DailyReport.schedule(app, prefs.dailyReportHour, prefs.dailyReportMinute)
            else DailyReport.cancel(app)
        } catch (e: Exception) {
            // ignore
        }
    }

    /** Export all app data to Downloads/AETHER after a confirmation card. */
    suspend fun exportBackup(includeKeys: Boolean): String {
        val what = if (includeKeys) "Chats, memories, lessons and settings WITH the API, voice and Telegram keys" else "Chats, memories, lessons and settings (keys NOT included)"
        val ok = askConfirm("export_backup", "$what\nSaved to Downloads/AETHER on this phone. Nothing is uploaded.")
        if (ok == null) return "Backup cancelled."
        val app = getApplication<Application>()
        return withContext(Dispatchers.IO) {
            try { Backup.export(app, includeKeys) } catch (e: Exception) { "Error: backup could not be saved. Try again." }
        }
    }

    /** Restore from a backup file chosen by the user, after a confirmation card. */
    suspend fun restoreBackup(uri: Uri): String {
        val app = getApplication<Application>()
        val json = withContext(Dispatchers.IO) {
            try {
                app.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            } catch (e: Exception) {
                null
            }
        }
        if (json.isNullOrBlank()) return "Error: could not read the backup file."
        if (busy) return "Wait until the current task finishes."
        val ok = askConfirm("restore_backup", "Restore this backup file?\nIt replaces your settings, agents, clients, reminders, workflows, chats, lessons and memories with the ones in the file. Anything the file does not contain is kept.")
        if (ok == null) return "Restore cancelled."
        val res = withContext(Dispatchers.IO) {
            try { Backup.restore(app, json) } catch (e: Exception) { "Error: the backup could not be restored. Check the file and try again." }
        }
        if (res.startsWith("Restored")) {
            refreshAfterRestore()
            return res
        }
        return res
    }

    private suspend fun refreshAfterRestore() {
        providerId = prefs.providerId
        baseUrl = prefs.baseUrl
        model = prefs.model
        hasKey = prefs.apiKey.isNotBlank()
        language = prefs.language
        speakReplies = prefs.speakReplies
        edgeGlow = prefs.edgeGlow
        onboarded = prefs.onboarded
        persona = prefs.persona
        personaCustom = prefs.personaCustom
        personaFavorites = prefs.personaFavorites
        voiceProfilesVersion++
        voiceProvider = prefs.voiceProvider
        voiceKeySaved = prefs.voiceKey.isNotBlank()
        voiceId = prefs.voiceId
        voiceGender = prefs.voiceGender
        voiceIdentitySel = com.yasin.assistant.util.VoiceIdentity.normalize(prefs.voiceIdentity)
        voiceIdFemale = prefs.voiceIdFemale
        voiceIdMale = prefs.voiceIdMale
        voiceSpeed = prefs.voiceSpeed
        geminiModel = prefs.modelFor("gemini")
        groqModel = prefs.modelFor("groq")
        openaiModel = prefs.modelFor("openai")
        keysVersion++
        wakeEnabled = prefs.wakeEnabled
        wakePitch = prefs.voicePitch
        wakePassphrase = prefs.wakePassphrase
        proactive = prefs.proactive
        proactiveMinutes = prefs.proactiveMinutes
        telegramEnabled = prefs.telegramEnabled
        telegramKeySaved = prefs.telegramToken.isNotBlank()
        telegramChatId = prefs.telegramChatId
        paymentDetails = prefs.paymentDetails
        dailyReportEnabled = prefs.dailyReportEnabled
        dailyReportHour = prefs.dailyReportHour
        dailyReportMinute = prefs.dailyReportMinute
        capcutEnabled = prefs.capcutEnabled
        videoSaveNotes = prefs.videoSaveNotes
        screenWatchConsent = prefs.screenWatchConsent
        announceCaller = prefs.announceCaller
        missedCallSms = prefs.missedCallSms
        missedCallSmsText = prefs.missedCallSmsText
        termuxEnabled = prefs.termuxEnabled
        try { tts?.let { applyTtsLanguage() } } catch (e: Exception) {}
        reloadAgents()
        applySchedules()
        reloadClients()
        applyProactive()
        applyDailyReport()
        try { ClientFollowupReceiver.scheduleAll(getApplication()) } catch (e: Exception) {}
        withContext(Dispatchers.Main) {
            messages.clear()
            apiClear()
            // Backup.restore already updated Room. Never clear it here: that deleted chats.
            activeChatId = ""
            loadChat()
        }
        rescanDevice()
    }

    // ---------- Video tools ----------

    fun changeCapcut(on: Boolean) {
        prefs.capcutEnabled = on
        capcutEnabled = on
    }

    fun changeVideoSaveNotes(on: Boolean) {
        prefs.videoSaveNotes = on
        videoSaveNotes = on
    }

    // ---------- 1.7 switches ----------

    fun changeScreenWatchConsent(on: Boolean) {
        prefs.screenWatchConsent = on
        screenWatchConsent = on
    }

    fun changeAnnounceCaller(on: Boolean) {
        prefs.announceCaller = on
        announceCaller = on
    }

    fun changeMissedCallSms(on: Boolean) {
        prefs.missedCallSms = on
        missedCallSms = on
    }

    fun changeMissedCallSmsText(t: String) {
        prefs.missedCallSmsText = t.take(160)
        missedCallSmsText = prefs.missedCallSmsText
    }

    fun changeTermuxEnabled(on: Boolean) {
        prefs.termuxEnabled = on
        termuxEnabled = on
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) ?: "video" else "video"
            } ?: uri.lastPathSegment ?: "video"
        } catch (e: Exception) {
            uri.lastPathSegment ?: "video"
        }
    }

    /** Decode a downscaled bitmap for previews and vision requests. Returns null on failure. */
    private fun decodeScaled(context: Context, uri: Uri, maxSide: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
            val w = bmp.width
            val h = bmp.height
            if (w <= maxSide && h <= maxSide) bmp
            else {
                val scale = maxSide.toFloat() / maxOf(w, h)
                val out = Bitmap.createScaledBitmap(bmp, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), true)
                if (out !== bmp) bmp.recycle()
                out
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun clearThumb() {
        scope.launch(Dispatchers.Main) {
            try { mediaThumb?.recycle() } catch (e: Exception) {}
            mediaThumb = null
            mediaLabel = ""
        }
    }

    private suspend fun setThumb(context: Context, uri: Uri, label: String) {
        val bmp = withContext(Dispatchers.IO) { decodeScaled(context, uri, 220) }
        withContext(Dispatchers.Main) {
            try { mediaThumb?.recycle() } catch (e: Exception) {}
            mediaThumb = bmp
            mediaLabel = label
        }
    }

    /** Analyse a picked or shared image: show a small preview, let the vision model describe it. */
    fun analyzeImage(uri: Uri) {
        if (busy || videoBusy) return
        if (!hasKey) {
            messages.add(UiMessage("status", Texts.get(effectiveLang()).noKey))
            return
        }
        val app = getApplication<Application>()
        val lang = effectiveLang()
        val bn = lang == "bn"
        videoBusy = true
        job = scope.launch(Dispatchers.IO) {
            try {
                val name = queryDisplayName(app, uri)
                setThumb(app, uri, name)
                withContext(Dispatchers.Main) {
                    messages.add(UiMessage("user", (if (bn) "🖼 ছবি: " else "🖼 Image: ") + name))
                    statusLine = if (bn) "ছবি দেখা হচ্ছে" else "Looking at the image"
                }
                val bmp = decodeScaled(app, uri, 1024)
                if (bmp == null) {
                    withContext(Dispatchers.Main) {
                        messages.add(UiMessage("assistant", if (bn) "ছবিটা খোলা গেল না। অন্য একটা ছবি দিয়ে চেষ্টা করুন।" else "I could not open that image. Please try another one."))
                        saveChat()
                    }
                    return@launch
                }
                val jpeg = withContext(Dispatchers.Default) {
                    val bos = java.io.ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 72, bos)
                    bmp.recycle()
                    bos.toByteArray()
                }
                val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
                val reply = Languages.englishName(lang)
                val prompt = "You are AETHER looking at an image Yasin sent. Reply in $reply in simple words. Describe what is in it, read any important text, and if it looks like a photo or design for editing, give short practical suggestions (crop, text, colours, caption ideas). Do not invent facts."
                val answer = AiRouter.vision(prefs, prompt, listOf(b64))
                withContext(Dispatchers.Main) {
                    messages.add(UiMessage("assistant", answer))
                    apiPut(JSONObject().put("role", "user").put("content", "I sent an image named \"$name\"."))
                    apiPut(JSONObject().put("role", "assistant").put("content", answer.take(3000)))
                    saveChat()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = if (bn) "ছবিটা দেখা গেল না এই মুহূর্তে। একটু পরে আবার চেষ্টা করুন।" else "I could not look at the image right now. Please try again in a moment."
                withContext(Dispatchers.Main) {
                    messages.add(UiMessage("assistant", msg))
                    saveChat()
                }
            } finally {
                clearThumb()
                withContext(Dispatchers.Main) {
                    videoBusy = false
                    statusLine = ""
                }
            }
        }
    }

    /** Analyse a picked or shared video: frames go to the vision model, sound to Gemini when possible. */
    fun analyzeVideo(uri: Uri) {
        if (busy || videoBusy) return
        if (!hasKey) {
            messages.add(UiMessage("status", Texts.get(effectiveLang()).noKey))
            return
        }
        val app = getApplication<Application>()
        val lang = effectiveLang()
        val bn = lang == "bn"
        videoBusy = true
        job = scope.launch(Dispatchers.IO) {
            try {
                val name = queryDisplayName(app, uri)
                setThumb(app, uri, name)
                ui {
                    messages.add(UiMessage("user", (if (bn) "🎬 ভিডিও বিশ্লেষণ: " else "🎬 Analyze video: ") + name))
                    statusLine = if (bn) "ভিডিও দেখা হচ্ছে" else "Looking at the video"
                }
                val info = VideoAnalyzer.extractFrames(app, uri, 8)
                if (info == null) {
                    ui {
                        messages.add(
                            UiMessage(
                                "assistant",
                                if (bn) "এই ভিডিওর ফ্রেম পড়া গেল না। অন্য ফরম্যাটের ভিডিও দিয়ে চেষ্টা করুন।"
                                else "I could not read frames from this video. Please try another video file."
                            )
                        )
                        saveChat()
                    }
                    return@launch
                }
                val reply = Languages.englishName(lang)
                val ts = info.frameTimesMs.joinToString(", ") { "${it / 1000}s" }
                val prompt = "You are AETHER analysing a video for Yasin from ${info.frames.size} frames sampled evenly at $ts. Video length: ${info.durationMs / 60000}m ${(info.durationMs / 1000) % 60}s, size ${info.width}x${info.height}. Reply in $reply, simple words, with these short sections:\n" +
                    "1) Summary (2-3 sentences)\n2) Key moments (timestamp - what happens)\n3) Suggested cut points (timestamps to keep or cut)\n" +
                    "4) Suggested titles (3)\n5) Description (for posting)\n6) Captions and hashtags (3 captions, 8 hashtags)\n" +
                    "Say clearly when the frames do not show enough. Do not invent facts."
                val visionText = AiRouter.vision(prefs, prompt, info.frames)

                // Sound: Google Gemini can listen to an audio clip. Everything else says so plainly.
                var soundNote: String
                if (prefs.keyFor("gemini").isBlank()) {
                    soundNote = if (bn) "শব্দ: শোনা যায়নি। শব্দ শুনতে সেটিংসে Google Gemini কী দিন (ফ্রি)।" else "Sound: not heard. Add a free Google Gemini key in Settings to hear the sound."
                } else {
                    val audio = VideoAnalyzer.extractAudio(app, uri)
                    if (audio == null) {
                        soundNote = if (bn) "শব্দ: এই ভিডিওতে পড়ার মতো অডিও ট্র্যাক পাওয়া যায়নি (হয়তো নেই, নয়তো AAC নয়)।"
                        else "Sound: no readable audio track was found in this video (no audio, or not AAC)."
                    } else {
                        try {
                            val bytes = audio.readBytes()
                            if (bytes.size > 7_000_000) {
                                soundNote = if (bn) "শব্দ: অডিওটুকু পাঠানোর জন্য বড় হয়ে গেছে; শুধু ছবি দেখা হয়েছে।" else "Sound: the audio sample was too big to send; only the frames were checked."
                            } else {
                                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                                val aprompt = "This is the sound from a video. Reply in $reply in 3-5 short sentences: what is said (or say clearly there is no speech, only music or noise), important words, and 3 caption ideas from the speech."
                                val heard = AiRouter.geminiAudio(prefs, aprompt, b64, "audio/mp4")
                                soundNote = if (heard != null) (if (bn) "শব্দ থেকে শোনা:\n" else "Heard from the sound:\n") + heard
                                else if (bn) "শব্দ: অডিও শোনা গেল না এই মুহূর্তে।" else "Sound: could not listen to the audio right now."
                            }
                        } catch (e: Exception) {
                            soundNote = if (bn) "শব্দ: অডিও শোনা গেল না।" else "Sound: could not listen to the audio."
                        } finally {
                            try { audio.delete() } catch (e: Exception) {}
                        }
                    }
                }
                val full = visionText.trim() + "\n\n" + soundNote
                lastVideoSummary = full.take(3000)
                var savedPath: String? = null
                if (prefs.videoSaveNotes) {
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                    val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(30).ifBlank { "video" }
                    savedPath = VideoAnalyzer.saveText(app, "video_notes_${stamp}_$safe.txt", "AETHER video notes: $name\n\n$full\n")
                }
                ui {
                    messages.add(UiMessage("assistant", full))
                    apiPut(JSONObject().put("role", "user").put("content", "I analysed the video \"$name\" from ${info.width}x${info.height}, ${info.durationMs / 1000} seconds."))
                    apiPut(JSONObject().put("role", "assistant").put("content", full.take(4000)))
                    if (savedPath != null) messages.add(UiMessage("status", (if (bn) "নোট সেভ হয়েছে: " else "Notes saved: ") + savedPath))
                    saveChat()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = if (bn) "ভিডিওটা দেখা গেল না এই মুহূর্তে। একটু পরে আবার চেষ্টা করুন।" else "I could not look at the video right now. Please try again in a moment."
                ui {
                    messages.add(UiMessage("assistant", msg))
                    saveChat()
                }
            } finally {
                clearThumb()
                withContext(Dispatchers.Main) {
                    videoBusy = false
                    statusLine = ""
                }
            }
        }
    }

    // ---------- Agent memory ----------

    fun memoryOf(agentId: String): List<String> = agentStore.loadMemory(agentId)

    fun resetMemory(agentId: String) {
        agentStore.clearMemory(agentId)
    }

    fun selectPersona(value: String) {
        prefs.persona = value
        persona = value
    }

    fun changePersonaCustom(value: String) {
        prefs.personaCustom = value
        personaCustom = value
    }

    /** Save engine + key + voice and read the key back. Returns "ok", "key_empty", "key_not_saved" or "wrong_key". */
    fun saveVoiceEngine(provider: String, key: String, id: String): String {
        val clean = com.yasin.assistant.util.VoiceKeys.clean(key)
        val prov = if (provider == "phone") "elevenlabs" else provider
        // A Gemini key (AIza...) is never an ElevenLabs key.
        if (prov == "elevenlabs" && com.yasin.assistant.util.VoiceKeys.isGeminiKey(clean)) return "wrong_key"
        prefs.voiceProvider = prov
        var result = "ok"
        if (clean.isNotBlank()) {
            // 1.14 kept the two slots apart; 1.15 writes with commit() and reads back to prove it saved.
            result = when (prov) {
                "gemini" -> {
                    prefs.saveKeyFor("gemini", clean)
                    if (prefs.keysFor("gemini").contains(clean)) "ok" else "key_not_saved"
                }
                else -> {
                    prefs.voiceKey = clean
                    prefs.saveKeyFor("elevenlabs", clean)
                    if (prefs.keysFor("elevenlabs").contains(clean) && prefs.voiceKey == clean) "ok" else "key_not_saved"
                }
            }
        }
        if (prov == "elevenlabs" && clean.isNotBlank() && result == "ok") {
            prefs.voiceDesignBlocked = false
            voiceDesignBlocked = false
        }
        if (prov == "elevenlabs") prefs.voiceId = id.trim()
        voiceProvider = prefs.voiceProvider
        voiceId = prefs.voiceId
        val hasKey = if (prov == "gemini") geminiKeyForVoice().isNotBlank() else elevenKeyForVoice().isNotBlank()
        if (result == "ok" && !hasKey) result = "key_empty"
        voiceKeySaved = elevenKeyForVoice().isNotBlank()
        keysVersion++
        return result
    }

    suspend fun testConnection(base: String, key: String, model: String): Result<String> =
        withContext(Dispatchers.IO) {
            val code = AiRouter.testKey(base, model, key.trim().ifBlank { prefs.apiKey })
            if (code == "ok") Result.success("ok") else Result.failure(java.io.IOException(code))
        }

    // ---------- Agents ----------

    fun reloadAgents() {
        agents.clear()
        agents.addAll(agentStore.load())
        reloadSuggestions()
    }

    private fun reloadSuggestions() {
        suggestions.clear()
        suggestions.addAll(agentStore.loadSuggestions())
    }

    fun suggestionFor(agentId: String): AgentSuggestion? = suggestions.firstOrNull { it.agentId == agentId }

    /** Yasin accepts a suggested instruction update: apply it to the agent now. */
    fun acceptSuggestion(agentId: String) {
        val s = agentStore.suggestionFor(agentId) ?: return
        val a = agentById(agentId) ?: return
        val list = agentStore.load().toMutableList()
        val idx = list.indexOfFirst { it.id == agentId }
        if (idx >= 0) {
            list[idx] = a.copy(instruction = s.text)
            agentStore.save(list)
        }
        agentStore.clearSuggestion(agentId)
        reloadAgents()
    }

    fun rejectSuggestion(agentId: String) {
        agentStore.clearSuggestion(agentId)
        reloadSuggestions()
    }

    /** Put a built-in agent back to its default instructions and clear its lessons and suggestion. */
    fun resetAgentToDefault(agentId: String) {
        if (agentStore.resetToDefault(agentId)) reloadAgents()
    }

    // ---------- Persona favorites ----------

    fun isPersonaFavorite(id: String): Boolean =
        personaFavorites.split(',').any { it.trim() == id }

    fun togglePersonaFavorite(id: String) {
        val cur = personaFavorites.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
        if (cur.contains(id)) cur.remove(id) else cur.add(id)
        prefs.personaFavorites = cur.joinToString(",")
        personaFavorites = prefs.personaFavorites
    }

    fun saveAgent(agent: Agent) {
        val list = agentStore.load().toMutableList()
        val idx = list.indexOfFirst { it.id == agent.id }
        if (idx >= 0) list[idx] = agent else list.add(agent)
        agentStore.save(list)
        reloadAgents()
        applySchedules()
    }

    fun deleteAgent(id: String) {
        val list = agentStore.load().filter { it.id != id && !(it.builtin && it.id == id) }
        agentStore.save(list.filter { it.id != id })
        reloadAgents()
        applySchedules()
    }

    /** Run an agent now in the chat. */
    fun runAgentNow(agent: Agent, task: String, scheduled: Boolean = false) {
        if (busy || videoBusy) return
        if (!agent.enabled) {
            val bn = effectiveLang() == "bn"
            messages.add(UiMessage("status", if (bn) "${agent.name} বন্ধ আছে। আগে Edit থেকে চালু করুন।" else "${agent.name} is off. Turn it on in Edit first."))
            return
        }
        if (!hasKey) {
            messages.add(UiMessage("status", Texts.get(effectiveLang()).noKey))
            return
        }
        val body = task.trim().ifBlank { "Do your job now. Report what you did or what you need from Yasin." }
        // 1.20.8: a scheduled/background agent run is a new run; a Stop from an older run must not block it.
        com.yasin.assistant.util.RunControl.begin()
        messages.add(UiMessage("user", "▶ ${agent.name}: $body"))
        apiPut(JSONObject().put("role", "user").put("content", body))
        saveChat()
        startJob(agent = agent, notifyTelegram = scheduled)
    }

    private fun applySchedules() {
        com.yasin.assistant.service.ScheduleAlarms.armAgents(getApplication(), agentStore.load())
    }

    fun agentById(id: String): Agent? = agents.firstOrNull { it.id == id } ?: agentStore.load().firstOrNull { it.id == id }

    /** Real logged work of one agent from the last 3 days (newest last). */
    fun agentActivity(agent: Agent): List<DailyEntry> = try { DailyLog.forAgent(getApplication(), agent.name) } catch (e: Exception) { emptyList() }

    // ---------- Chat storage (on the phone only) ----------

    // ---------- 1.19 Room chat history: chat list, new chat, switch chat ----------

    private val saveSeq = java.util.concurrent.atomic.AtomicLong(0L)
    private var saveDoneSeq = 0L
    private val saveMutex = kotlinx.coroutines.sync.Mutex()

    private fun saveChat() {
        val id = activeChatId
        if (id.isEmpty()) return
        val items = messages.filter { it.role == "user" || it.role == "assistant" }.map { it.role to it.text }
        val title = items.firstOrNull { it.first == "user" }?.second?.lineSequence()?.firstOrNull()?.trim()?.take(38)?.ifBlank { null } ?: "নতুন চ্যাট"
        val seq = saveSeq.incrementAndGet()
        scope.launch(Dispatchers.IO) {
            // 1.19.1: one writer at a time, newest snapshot wins, so an older save never overwrites newer messages.
            saveMutex.withLock {
                if (seq <= saveDoneSeq) return@withLock
                try {
                    if (items.isEmpty()) historyRepo.replaceMessages(id, emptyList())
                    else {
                        historyRepo.replaceMessages(id, items)
                        historyRepo.touchChat(id, title)
                    }
                    // 1.19.1: keep the old chat.json in step so Backup export/restore still carries chat history.
                    try {
                        val arr = JSONArray()
                        for (p in items) arr.put(JSONObject().put("role", p.first).put("text", p.second))
                        chatFile.writeText(arr.toString())
                    } catch (e: Exception) {}
                    val list = historyRepo.chats()
                    withContext(Dispatchers.Main) { chatList = list }
                } catch (e: Exception) {
                    // ignore storage errors
                }
                saveDoneSeq = seq
            }
        }
    }

    /** 1.19: load the newest chat from Room; import the old 1.18 chat.json once on first start. */
    private fun loadChat() {
        // 1.19.7: Room work runs on Dispatchers.IO, never runBlocking on the main thread.
        scope.launch(Dispatchers.IO) {
            try {
                var list = historyRepo.chats()
                val boot: ChatBoot
                if (list.isEmpty()) {
                    val old = ArrayList<Pair<String, String>>()
                    if (chatFile.exists()) {
                        try {
                            val arr = JSONArray(chatFile.readText())
                            for (i in 0 until arr.length()) {
                                val o = arr.getJSONObject(i)
                                val role = o.optString("role")
                                val text = o.optString("text")
                                if (text.isNotEmpty() && (role == "user" || role == "assistant")) old.add(role to text)
                            }
                        } catch (e: Exception) {
                            android.util.Log.w("AETHER_CHAT", "old chat.json read failed: ${e.javaClass.simpleName}")
                        }
                    }
                    val id = java.util.UUID.randomUUID().toString()
                    val title = old.firstOrNull { it.first == "user" }?.second?.lineSequence()?.firstOrNull()?.trim()?.take(38)?.ifBlank { null } ?: "চ্যাট"
                    historyRepo.createChat(id, title)
                    if (old.isNotEmpty()) historyRepo.replaceMessages(id, old)
                    list = historyRepo.chats()
                    boot = ChatBoot(list, id, old.mapIndexed { i, p -> com.yasin.assistant.data.history.ChatMsgEntity(0, id, p.first, p.second, i.toLong()) })
                } else {
                    val first = list.first()
                    boot = ChatBoot(list, first.id, historyRepo.messages(first.id))
                }
                val tasks = historyRepo.agentTasks()
                val lessonList = historyRepo.lessons()
                withContext(Dispatchers.Main) {
                    activeChatId = boot.active
                    chatList = boot.chats
                    messages.clear()
                    apiClear()
                    for (m in boot.msgs) {
                        if (m.role == "user" || m.role == "assistant") {
                            messages.add(UiMessage(m.role, m.text))
                            apiPut(JSONObject().put("role", m.role).put("content", m.text))
                        }
                    }
                    agentTasks = tasks
                    lessons = lessonList
                }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_CHAT", "loadChat failed: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
    }

    /** 1.19: start a fresh chat (the current one stays in the list). */
    fun newChat() {
        if (busy) return
        val id = java.util.UUID.randomUUID().toString()
        // 1.19.7: Room writes run on IO; UI state changes on Main.
        scope.launch(Dispatchers.IO) {
            try {
                historyRepo.createChat(id, "নতুন চ্যাট")
                val list = historyRepo.chats()
                withContext(Dispatchers.Main) {
                    if (busy) return@withContext
                    activeChatId = id
                    messages.clear()
                    chatImage = null
                    chatImageLabel = ""
                    apiClear()
                    chatList = list
                }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_CHAT", "newChat failed: ${e.javaClass.simpleName}")
            }
        }
    }

    /** 1.19: switch to a saved chat from the Room list. */
    fun switchChat(id: String) {
        if (busy || id.isEmpty() || id == activeChatId) return
        scope.launch(Dispatchers.IO) {
            try {
                val msgs = historyRepo.messages(id)
                withContext(Dispatchers.Main) {
                    if (busy) return@withContext
                    activeChatId = id
                    messages.clear()
                    apiClear()
                    for (m in msgs) {
                        if (m.role == "user" || m.role == "assistant") {
                            messages.add(UiMessage(m.role, m.text))
                            apiPut(JSONObject().put("role", m.role).put("content", m.text))
                        }
                    }
                    chatImage = null
                    chatImageLabel = ""
                }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_CHAT", "switchChat failed: ${e.javaClass.simpleName}")
            }
        }
    }

    /** 1.19: delete a chat from the phone. */
    fun deleteChat(id: String) {
        if (busy) return
        scope.launch(Dispatchers.IO) {
            try {
                historyRepo.deleteChat(id)
                val list = historyRepo.chats()
                withContext(Dispatchers.Main) {
                    chatList = list
                    if (id == activeChatId) {
                        activeChatId = ""
                        val next = list.firstOrNull()
                        if (next != null) switchChat(next.id) else newChat()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_CHAT", "deleteChat failed: ${e.javaClass.simpleName}")
            }
        }
    }

    // ---------- 1.19 lessons: remember a skill or a correction (shown in Agents) ----------

    fun addLesson(text: String, source: String, agentId: String = "") {
        val clean = com.yasin.assistant.util.LessonRules.clean(text)
        if (clean.isEmpty()) return
        val src = com.yasin.assistant.util.LessonRules.sourceOf(source)
        scope.launch(Dispatchers.IO) {
            try {
                val existing = historyRepo.lessons()
                if (com.yasin.assistant.util.LessonRules.duplicate(existing.map { it.text }, clean)) return@launch
                historyRepo.addLesson(agentId, clean, src)
                val list = historyRepo.lessons()
                withContext(Dispatchers.Main) { lessons = list }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_LESSONS", "addLesson failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun deleteLesson(id: Long) {
        scope.launch(Dispatchers.IO) {
            try {
                historyRepo.deleteLesson(id)
                val list = historyRepo.lessons()
                withContext(Dispatchers.Main) { lessons = list }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_LESSONS", "deleteLesson failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun clearLessons() {
        scope.launch(Dispatchers.IO) {
            try {
                historyRepo.clearLessons()
                withContext(Dispatchers.Main) { lessons = emptyList() }
            } catch (e: Exception) {
                android.util.Log.w("AETHER_LESSONS", "clearLessons failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun toggleTeaching(on: Boolean) {
        prefs.teachEnabled = on
        teachEnabled = on
    }

    /** Real saved tasks of one agent (newest first). */
    fun tasksForAgent(agentId: String, agentName: String): List<com.yasin.assistant.data.history.AgentTaskEntity> =
        agentTasks.filter { it.agentId == agentId || it.agentName == agentName }
}
