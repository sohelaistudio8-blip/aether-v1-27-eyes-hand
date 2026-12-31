package com.yasin.assistant.util

import kotlin.math.sqrt

/**
 * 1.19.7: pure voice activity and silence detection rules for the direct AudioRecord recorder.
 * No Android classes, so unit tests run on a computer with mock PCM data.
 * RMS is measured on 16-bit signed samples (0..32767).
 *
 * 1.19.7 adaptive noise floor: on the Vivo Y03t a live-call log showed ambient buffer RMS of
 * 893..1481 while the fixed threshold was 700, so the round never saw silence and never ended.
 * The threshold is now max(baseThreshold, noiseFloor * NOISE_FACTOR + NOISE_MARGIN), where
 * noiseFloor tracks the quiet ambient level and is capped/frozen while speech is active.
 * Speech uses hysteresis: it starts at the speech threshold and stays active until the level
 * falls below threshold * SPEECH_HOLD_FACTOR, then silence timing runs.
 */
object VoiceVad {
    const val SAMPLE_RATE = 16000
    /** Minimum absolute speech level in 16-bit RMS units. Never lowered below this. */
    const val SPEECH_RMS = 700.0
    /** Adaptive rule: speech when level > noiseFloor * NOISE_FACTOR + NOISE_MARGIN. */
    const val NOISE_FACTOR = 1.8
    const val NOISE_MARGIN = 250.0
    /** Initial ambient seed is capped so a loud first frame does not hide real speech. */
    const val INITIAL_FLOOR_CAP = 1200.0
    /** Once speech started, it keeps going while level >= threshold * this factor. */
    const val SPEECH_HOLD_FACTOR = 0.65
    /** Upper bound for the tracked noise floor (16-bit RMS). */
    const val NOISE_FLOOR_MAX = 6000.0
    /** RMS value that maps to the full level bar (0..1). */
    const val SPEECH_LEVEL_RMS = 6000.0
    /** 1.20.0: shorter silence wait (850 ms) so an answer starts sooner after speech stops. */
    const val SILENCE_STOP_MS = 850L
    const val EMPTY_STOP_MS = 2600L
    /** 1.20.0: one recording can run up to 60 seconds (was 15 s). */
    const val MAX_RECORD_MS = 60000L
    /** 1.20.0: barge-in needs clear, long speech over the AETHER voice (avoids self-interrupt on echo). */
    const val BARGE_MIN_MS = 700L
    const val BARGE_RMS_FACTOR = 2.2
    /** If AudioRecord returns no buffers at all for this long, the recorder stops with READ_STALL. */
    const val STALL_MS = 2500L
    const val MIN_WAV_PCM_BYTES = 6400

    enum class Action { CONTINUE, STOP_SILENCE, STOP_NO_SPEECH, STOP_MAX, STOP_REQUESTED }

    data class State(
        var lastLoudMs: Long = 0L,
        var peakRms: Double = 0.0,
        var speechFrames: Int = 0,
        var hadSpeech: Boolean = false,
        var noiseFloor: Double = -1.0,
        var inSpeech: Boolean = false,
        var threshold: Double = SPEECH_RMS
    )

    /** RMS of the first [count] samples of a 16-bit mono buffer. Never NaN. */
    fun rms(samples: ShortArray, count: Int): Double {
        val n = minOf(count, samples.size)
        if (n <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until n) {
            val v = samples[i].toDouble()
            sum += v * v
        }
        return sqrt(sum / n)
    }

    /** RMS of a raw little-endian 16-bit PCM byte array. */
    fun rmsOfPcm16(pcm: ByteArray): Double {
        val n = pcm.size / 2
        if (n <= 0) return 0.0
        var sum = 0.0
        for (i in 0 until n) {
            val lo = pcm[i * 2].toInt() and 0xff
            val hi = pcm[i * 2 + 1].toInt()
            val v = ((hi shl 8) or lo).toShort().toDouble()
            sum += v * v
        }
        return sqrt(sum / n)
    }

    fun level(rms: Double): Float = (rms / SPEECH_LEVEL_RMS).toFloat().coerceIn(0f, 1f)

    fun isSpeech(rms: Double, threshold: Double = SPEECH_RMS): Boolean = rms >= threshold

    /** Speech threshold for the current ambient floor. Never below [base]. */
    fun speechThreshold(noiseFloor: Double, base: Double = SPEECH_RMS): Double {
        if (noiseFloor <= 0.0) return base
        return maxOf(base, noiseFloor * NOISE_FACTOR + NOISE_MARGIN)
    }

    data class Input(
        val rms: Double,
        val nowMs: Long,
        val startedMs: Long,
        val stopRequested: Boolean,
        val threshold: Double = SPEECH_RMS,
        val silenceMs: Long = SILENCE_STOP_MS,
        val emptyMs: Long = EMPTY_STOP_MS,
        val maxMs: Long = MAX_RECORD_MS
    )

    /** One VAD step: updates [state] and returns what the recorder must do next. */
    fun step(state: State, input: Input): Action {
        if (input.stopRequested) return Action.STOP_REQUESTED
        if (input.rms > state.peakRms) state.peakRms = input.rms
        val rms = if (input.rms.isNaN() || input.rms < 0.0) 0.0 else input.rms
        // Seed / track the ambient floor only from quiet frames. A loud first frame is capped so
        // the threshold does not jump above real speech at round start.
        if (state.noiseFloor < 0.0 && rms > 0.0) {
            state.noiseFloor = minOf(rms, INITIAL_FLOOR_CAP)
        }
        val threshold = speechThreshold(state.noiseFloor, input.threshold)
        state.threshold = threshold
        val holdThreshold = threshold * SPEECH_HOLD_FACTOR
        val speechNow = if (state.inSpeech) rms >= holdThreshold else rms >= threshold
        if (speechNow) {
            state.inSpeech = true
            state.hadSpeech = true
            if (rms >= threshold) state.speechFrames++
            state.lastLoudMs = input.nowMs
        } else {
            state.inSpeech = false
            // Quiet frame: adapt the floor slowly toward the ambient level. Never above the cap.
            if (rms > 0.0 && state.noiseFloor >= 0.0) {
                val next = state.noiseFloor * 0.85 + rms * 0.15
                state.noiseFloor = next.coerceAtMost(NOISE_FLOOR_MAX)
            }
        }
        val total = input.nowMs - input.startedMs
        val quiet = input.nowMs - state.lastLoudMs
        if (state.hadSpeech && quiet > input.silenceMs) return Action.STOP_SILENCE
        if (total > input.maxMs) return Action.STOP_MAX
        if (!state.hadSpeech && total > input.emptyMs) return Action.STOP_NO_SPEECH
        return Action.CONTINUE
    }

    /** 1.20.0: true when the audio recorded during AETHER speech is Yasin talking over it. */
    fun isBargeIn(peakRms: Double, durationMs: Long, threshold: Double = SPEECH_RMS): Boolean =
        peakRms >= threshold * BARGE_RMS_FACTOR && durationMs >= BARGE_MIN_MS

    /** Real bytes per second of PCM received (16 kHz mono 16-bit should be about 32000). */
    fun bytesPerSecond(bytesRead: Int, durationMs: Long): Double {
        if (durationMs <= 0) return 0.0
        return bytesRead.toDouble() * 1000.0 / durationMs
    }
}
