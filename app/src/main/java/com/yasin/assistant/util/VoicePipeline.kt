package com.yasin.assistant.util

/**
 * 1.19.5: pure voice conversation state machine used by the live call loop and by JVM tests.
 * Loop: LISTENING -> THINKING -> SPEAKING -> LISTENING. Errors go to ERROR; Retry returns to LISTENING.
 * Contract: after every spoken reply or normal error, the loop returns to listening (or asks to retry).
 */
object VoicePipeline {
    enum class Stage { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

    data class State(
        val stage: Stage = Stage.IDLE,
        val rounds: Int = 0,
        val recoveries: Int = 0,
        val lastError: String = ""
    )

    sealed class Event {
        data object Start : Event()
        data object Stop : Event()
        data class Recorded(val ok: Boolean, val reason: String = "OK") : Event()
        data class Transcribed(val ok: Boolean, val error: String = "") : Event()
        data class ReplyReady(val error: String = "") : Event()
        data class Spoken(val played: Boolean) : Event()
        data class Failed(val reason: String) : Event()
        data object Retry : Event()
    }

    fun reduce(s: State, e: Event): State = when (e) {
        is Event.Start -> s.copy(stage = Stage.LISTENING, lastError = "")
        is Event.Stop -> s.copy(stage = Stage.IDLE)
        is Event.Recorded -> when {
            !e.ok && (e.reason == "NO_SPEECH" || e.reason == "CANCELLED") -> s.copy(stage = Stage.LISTENING)
            !e.ok -> s.copy(stage = Stage.ERROR, lastError = e.reason)
            else -> s.copy(stage = Stage.THINKING)
        }
        is Event.Transcribed -> if (e.ok) s.copy(stage = Stage.THINKING, lastError = "")
        else s.copy(stage = Stage.LISTENING, lastError = e.error)
        is Event.ReplyReady -> if (e.error.isNotBlank()) s.copy(stage = Stage.ERROR, lastError = e.error) else s.copy(stage = Stage.SPEAKING)
        is Event.Spoken -> {
            val wasSpeaking = s.stage == Stage.SPEAKING || s.stage == Stage.LISTENING
            if (!wasSpeaking) s else s.copy(
                stage = Stage.LISTENING,
                rounds = s.rounds + (if (e.played) 1 else 0),
                lastError = if (e.played) "" else s.lastError
            )
        }
        is Event.Failed -> s.copy(stage = Stage.ERROR, lastError = e.reason)
        is Event.Retry -> if (s.stage == Stage.ERROR) s.copy(stage = Stage.LISTENING, recoveries = s.recoveries + 1, lastError = "") else s
    }

    /** Transient recorder problems auto-retry twice; permission/initialization errors need the Retry button. */
    fun autoRetryAllowed(reason: String, attempt: Int): Boolean = when (reason) {
        "READ_STALL", "READ_ERROR", "MIC_CONFLICT" -> attempt < 2
        else -> false
    }

    /** What the live call does after a recorder segment that produced no audio. */
    fun afterRecordFailure(reason: String, attempt: Int): String = when {
        reason == "NO_SPEECH" || reason == "CANCELLED" -> "LISTENING"
        autoRetryAllowed(reason, attempt) -> "RETRY"
        else -> "ERROR"
    }

    /** True when the loop must keep listening after a reply finished (never stuck in SPEAKING). */
    fun mustRestartListening(stage: Stage, liveCall: Boolean): Boolean = liveCall && (stage == Stage.SPEAKING || stage == Stage.LISTENING)
}
