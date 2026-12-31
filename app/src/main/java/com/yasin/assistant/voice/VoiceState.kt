package com.yasin.assistant.voice

/**
 * 1.26.0: the real live-call state machine (pure Kotlin, unit tested on the JVM).
 *
 * IDLE -> CONNECTING -> LISTENING -> THINKING -> SPEAKING -> LISTENING ...
 * Extra states: INTERRUPTED (user talked over AETHER), RECONNECTING (network drop),
 * FALLBACK_ACTIVE (Gemini Live failed and the record -> STT -> LLM -> TTS pipeline took over),
 * ERROR and ENDED.
 *
 * The UI reads this state instead of showing an animation that is not backed by the real engine.
 */
enum class VoiceCallState {
    IDLE, CONNECTING, LISTENING, THINKING, SPEAKING, INTERRUPTED, RECONNECTING, FALLBACK_ACTIVE, ERROR, ENDED
}

object VoiceStateMachine {

    data class State(
        val state: VoiceCallState = VoiceCallState.IDLE,
        val failoverFrom: String = "",
        val failoverTo: String = "",
        val lastError: String = "",
        val reconnectAttempts: Int = 0,
        val rounds: Int = 0
    ) {
        val active: Boolean
            get() = state != VoiceCallState.IDLE && state != VoiceCallState.ENDED
        val live: Boolean
            get() = state == VoiceCallState.CONNECTING || state == VoiceCallState.LISTENING ||
                state == VoiceCallState.THINKING || state == VoiceCallState.SPEAKING ||
                state == VoiceCallState.INTERRUPTED || state == VoiceCallState.RECONNECTING
    }

    sealed class Event {
        data object Start : Event()
        data class Connected(val model: String = "") : Event()
        data object UserSpeechStarted : Event()
        data object ServerInterrupted : Event()
        data object TurnComplete : Event()
        data class Fallback(val reason: String, val from: String = "Gemini Live", val to: String = "TTS fallback") : Event()
        data class ReconnectScheduled(val attempt: Int) : Event()
        data object Reconnected : Event()
        data class Failed(val reason: String) : Event()
        data object Stop : Event()
    }

    /** Pure transition function. Unknown events for a state keep the state (no fake progress). */
    fun reduce(s: State, e: Event): State = when (e) {
        is Event.Start -> s.copy(state = VoiceCallState.CONNECTING, lastError = "", reconnectAttempts = 0)
        is Event.Connected -> if (s.state == VoiceCallState.CONNECTING || s.state == VoiceCallState.RECONNECTING)
            s.copy(state = VoiceCallState.LISTENING, reconnectAttempts = 0, lastError = "") else s
        is Event.UserSpeechStarted -> when (s.state) {
            VoiceCallState.SPEAKING, VoiceCallState.THINKING, VoiceCallState.INTERRUPTED ->
                s.copy(state = VoiceCallState.INTERRUPTED)
            else -> s
        }
        is Event.ServerInterrupted -> when (s.state) {
            VoiceCallState.SPEAKING, VoiceCallState.THINKING, VoiceCallState.LISTENING ->
                s.copy(state = VoiceCallState.INTERRUPTED)
            else -> s
        }
        is Event.TurnComplete -> when (s.state) {
            VoiceCallState.SPEAKING, VoiceCallState.INTERRUPTED, VoiceCallState.THINKING ->
                s.copy(state = VoiceCallState.LISTENING, rounds = s.rounds + 1)
            else -> s
        }
        is Event.Fallback -> if (s.state == VoiceCallState.IDLE || s.state == VoiceCallState.ENDED) s else
            s.copy(
                state = VoiceCallState.FALLBACK_ACTIVE,
                failoverFrom = e.from,
                failoverTo = e.to,
                lastError = e.reason,
                reconnectAttempts = 0
            )
        is Event.ReconnectScheduled -> if (s.state == VoiceCallState.IDLE || s.state == VoiceCallState.ENDED) s else
            s.copy(state = VoiceCallState.RECONNECTING, reconnectAttempts = e.attempt)
        is Event.Reconnected -> if (s.state == VoiceCallState.RECONNECTING)
            s.copy(state = VoiceCallState.LISTENING, reconnectAttempts = 0, lastError = "") else s
        is Event.Failed -> if (s.state == VoiceCallState.ENDED) s else
            s.copy(state = VoiceCallState.ERROR, lastError = e.reason)
        is Event.Stop -> s.copy(state = VoiceCallState.ENDED)
    }

    /** How many reconnect tries before the engine must switch to the fallback path. */
    const val MAX_RECONNECT = 3

    /**
     * Reconnect / retry delay: exponential backoff with jitter, capped at 8 s.
     * A server Retry-After value always wins (clamped to 30 s).
     */
    fun backoffMs(attempt: Int, rand01: Double = 0.5, retryAfterSec: Int = 0): Long {
        if (retryAfterSec > 0) return (retryAfterSec.coerceAtMost(30) * 1000L)
        val base = 500L shl attempt.coerceIn(0, 5)
        val capped = base.coerceAtMost(8000L)
        val j = rand01.coerceIn(0.0, 1.0)
        // +-20 % jitter so many keys do not retry at the same instant.
        return (capped * (0.8 + 0.4 * j)).toLong().coerceIn(150L, 10000L)
    }

    /** States in which the live mic stream is allowed to send audio. */
    fun shouldSendAudio(state: VoiceCallState): Boolean =
        state == VoiceCallState.LISTENING || state == VoiceCallState.SPEAKING || state == VoiceCallState.THINKING
}

/** 1.26.0 section 9: what the Voice Diagnostics screen shows. Never contains keys or raw audio. */
data class LiveVoiceDiagnostics(
    val activeProvider: String = "",
    val activeModel: String = "",
    val connection: String = "idle",
    val microphone: String = "idle",
    val playback: String = "idle",
    val lastSuccessfulResponse: String = "",
    val errorCode: String = "",
    val failover: String = "",
    val reconnectAttempts: Int = 0,
    val quotaError: String = ""
)
