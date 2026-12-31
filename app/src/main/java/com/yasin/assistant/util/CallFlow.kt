package com.yasin.assistant.util

/**
 * 1.24.0: pure rules for the live AI call (no Android classes, unit tested).
 * - Call stages: incoming ringing / outgoing dialing / connected; recording is allowed only when connected and listening.
 * - Call timer format, short live timeouts, call context window.
 * - Barge-in detector: while AETHER speaks, the mic is checked for Yasin starting to talk.
 *   A short grace window at the start of the recording ignores the echo of the first syllable, then
 *   sustained loud frames (speech threshold * BARGE_RMS_FACTOR for BARGE_ONSET_MS) trigger ONCE.
 */
enum class CallDirection { OUTGOING, INCOMING }

enum class CallStage { IDLE, DIALING, RINGING, ACTIVE }

object CallFlow {
    /** How long "Calling AETHER…" shows before the call connects (outgoing). */
    const val DIAL_MS = 1200L
    /** Live call: silence wait before the recorder sends Yasin's words (shorter than chat). */
    const val LISTEN_SILENCE_MS = 600L
    /** Live call: per-provider model timeout (faster fallback to the next key/provider). */
    const val LIVE_PROVIDER_TIMEOUT_MS = 12_000L
    /** Live call: upper bound for one model call including provider fallback. */
    const val LIVE_MODEL_TIMEOUT_MS = 18_000L
    /** Delay before the microphone recorder starts (was 180 ms). */
    const val RECORDER_START_DELAY_MS = 60L
    /** Barge-in: ignore this much at the very start of the barge recording (first-syllable echo). */
    const val BARGE_GRACE_MS = 300L
    /** Barge-in: sustained loud speech needed before AETHER stops (real speech starts fast). */
    const val BARGE_ONSET_MS = 260L
    /** Call context window: at most this many messages and characters are sent to the model. */
    const val CONTEXT_MAX_MESSAGES = 40
    const val CONTEXT_MAX_CHARS = 14000

    fun isCall(stage: CallStage): Boolean = stage != CallStage.IDLE

    /** Recording (listening) is allowed only in a connected call while the loop is listening. */
    fun canRecord(stage: CallStage, listening: Boolean, muted: Boolean, recorderRunning: Boolean): Boolean =
        stage == CallStage.ACTIVE && listening && !muted && !recorderRunning

    /** Outgoing call: dialing finishes into the active call. */
    fun afterDial(stage: CallStage): CallStage = if (stage == CallStage.DIALING) CallStage.ACTIVE else stage

    /** Incoming call: accepted into the active call. Decline goes to IDLE through stopLiveCall. */
    fun afterAccept(stage: CallStage): CallStage = if (stage == CallStage.RINGING) CallStage.ACTIVE else stage

    fun afterDecline(): CallStage = CallStage.IDLE

    /** mm:ss call timer; negative or zero shows 00:00. */
    fun formatTimer(elapsedMs: Long): String {
        val total = (elapsedMs.coerceAtLeast(0L)) / 1000L
        val m = total / 60L
        val s = total % 60L
        return String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }

    /** Short status line for the call screen header. */
    fun stageLabel(stage: CallStage, direction: CallDirection, bn: Boolean): String = when (stage) {
        CallStage.IDLE -> ""
        CallStage.DIALING -> if (bn) "কল হচ্ছে…" else "Calling…"
        CallStage.RINGING -> if (bn) "কল আসছে…" else "Incoming call…"
        CallStage.ACTIVE -> if (bn) "সংযুক্ত" else "Connected"
    }

    fun directionLabel(direction: CallDirection, bn: Boolean): String =
        if (direction == CallDirection.INCOMING) (if (bn) "ইনকামিং কল" else "Incoming call")
        else (if (bn) "আউটগোয়িং কল" else "Outgoing call")

    /**
     * Keeps the newest complete turns inside the context window. Old messages are dropped from the
     * front; the cut is moved to the next "user" message so an assistant reply never starts the window.
     * The newest 2 messages are always kept.
     */
    fun trimContext(messages: List<Pair<String, String>>, maxMessages: Int = CONTEXT_MAX_MESSAGES, maxChars: Int = CONTEXT_MAX_CHARS): List<Pair<String, String>> {
        if (messages.isEmpty()) return emptyList()
        var start = 0
        var chars = messages.sumOf { it.second.length }
        while (start < messages.size - 2 && (messages.size - start > maxMessages || chars > maxChars)) {
            chars -= messages[start].second.length
            start++
        }
        while (start < messages.size - 2 && messages[start].first != "user") start++
        return messages.subList(start, messages.size).toList()
    }
}

/**
 * 1.24.0 barge-in detector. Feed the RAW mic RMS of every recorder frame while AETHER is speaking.
 * Before [graceMs] nothing can trigger. After that, frames at or above [threshold] * [factor] must
 * last [onsetMs] without a quiet gap. [feed] returns true exactly once (the onset).
 */
class BargeDetector(
    private val threshold: Double = VoiceVad.SPEECH_RMS,
    private val factor: Double = VoiceVad.BARGE_RMS_FACTOR,
    private val graceMs: Long = CallFlow.BARGE_GRACE_MS,
    private val onsetMs: Long = CallFlow.BARGE_ONSET_MS
) {
    private var loudSince = -1L
    private var triggered = false

    fun reset() {
        loudSince = -1L
        triggered = false
    }

    val isTriggered: Boolean get() = triggered

    fun feed(rms: Double, nowMs: Long, startedAtMs: Long, dynamicThreshold: Double = -1.0): Boolean {
        if (triggered) return false
        val level = if (rms.isNaN() || rms < 0.0) 0.0 else rms
        if (nowMs - startedAtMs < graceMs) {
            loudSince = -1L
            return false
        }
        val base = if (dynamicThreshold > 0.0) maxOf(threshold, dynamicThreshold) else threshold
        if (level >= base * factor) {
            if (loudSince < 0L) loudSince = nowMs
            if (nowMs - loudSince >= onsetMs) {
                triggered = true
                return true
            }
        } else {
            loudSince = -1L
        }
        return false
    }
}
