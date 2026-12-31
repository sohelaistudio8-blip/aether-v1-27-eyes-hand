package com.yasin.assistant.net

import kotlin.math.sqrt

/**
 * 1.23.0: pure playback rules and PCM checks (no Android classes, so the unit test runs on a computer).
 *
 * Why these exist (phone log from 1.21.0 live call):
 *   live_stop code=PLAY_FAILED step=tts_play engine=gemini ... HTTP=200 voice=Kore buf=144570B rms=0.0
 *   cb=timeout_18010ms playedBytes=0
 * Gemini TTS returned 200 with WAV bytes, but the AudioTrack playback thread never progressed:
 * - AudioTrack.play() result was ignored; a track that did not start made the blocking write() hang,
 * - no write timeout, so the caller waited the whole 18 s and then timed out with rms=0 / playedBytes=0,
 * - silent PCM (rms 0) was not detected before playing.
 * This object holds the testable parts of the fix: silence check, chunk size, stalled-progress rule.
 */
object TtsPlayback {
    /** Max time a single write is allowed to make no progress before the playback fails. */
    const val WRITE_TIMEOUT_MS = 4000L
    /** How often the watchdog checks progress. */
    const val PROGRESS_POLL_MS = 150L
    /** Max time after the last write for the playback head to move / reach the end. */
    const val DRAIN_STALL_MS = 6000L
    /** 16-bit PCM: rms below this (or peak below [SILENT_PEAK]) is silence, not speech. */
    const val SILENT_RMS = 2.0
    const val SILENT_PEAK = 24
    const val CHUNK_BYTES = 4096

    data class AudioStats(
        val samples: Long,
        val rms: Double,
        val peak: Int,
        val durationMs: Long,
        val silent: Boolean
    )

    /** RMS, peak and duration of 16-bit little-endian PCM samples in [bytes] at [offset]..[offset]+[length]. */
    fun pcmStats(bytes: ByteArray, offset: Int, length: Int, sampleRate: Int = 24000, channels: Int = 1): AudioStats {
        val start = offset.coerceIn(0, bytes.size)
        val end = (offset + length).coerceIn(start, bytes.size)
        val usable = end - start
        val sampleCount = usable / 2
        if (sampleCount <= 0) return AudioStats(0, 0.0, 0, 0, true)
        var sum = 0.0
        var peak = 0
        var i = start
        while (i + 1 < end) {
            val lo = bytes[i].toInt() and 0xff
            val hi = bytes[i + 1].toInt()
            val v = ((hi shl 8) or lo).toShort().toInt()
            val a = if (v == Short.MIN_VALUE.toInt()) 32768 else kotlin.math.abs(v)
            if (a > peak) peak = a
            val d = v.toDouble()
            sum += d * d
            i += 2
        }
        val rms = sqrt(sum / sampleCount.toDouble())
        val frameBytes = maxOf(1, channels) * 2
        val frames = sampleCount.toLong() / maxOf(1, channels)
        val durationMs = if (sampleRate > 0) frames * 1000L / sampleRate else 0L
        return AudioStats(sampleCount.toLong(), rms, peak, durationMs, isSilent(rms, peak))
    }

    fun isSilent(rms: Double, peak: Int): Boolean = peak < SILENT_PEAK || rms < SILENT_RMS

    /** Stats of a WAV (Gemini TTS), or null when the header is not a playable 16-bit WAV. */
    fun analyzeWav(bytes: ByteArray): AudioStats? {
        val info = TtsCodec.parseWav(bytes) ?: return null
        if (info.bits != 16 || info.channels !in 1..2 || info.sampleRate !in 8000..48000) return null
        return pcmStats(bytes, info.pcmOffset, info.pcmSize, info.sampleRate, info.channels)
    }

    /**
     * Check the synthesized audio before playing it.
     * Returns "" when playable, else "bad_audio" / "SILENT_AUDIO" / "wav_header_invalid".
     * A silent Gemini WAV is a provider problem (not a key problem): the voice manager moves on at once
     * instead of waiting for a playback timeout.
     */
    fun precheckCode(bytes: ByteArray, provider: String): String {
        if (!TtsCodec.isPlayable(bytes, provider)) return if (provider == "gemini") "wav_header_invalid" else "bad_audio"
        if (provider == "gemini") {
            val s = analyzeWav(bytes) ?: return "wav_header_invalid"
            if (s.samples <= 0L) return "bad_audio"
            if (s.silent) return "SILENT_AUDIO"
        }
        return ""
    }

    /** Short human/log detail for a precheck failure. */
    fun precheckDetail(bytes: ByteArray, provider: String, code: String): String {
        if (code == "SILENT_AUDIO") {
            val s = analyzeWav(bytes)
            val sr = TtsCodec.parseWav(bytes)?.sampleRate ?: 0
            return "SILENT_AUDIO rms=%.3f peak=%d audioMs=%d sr=%d bytes=%d".format(
                java.util.Locale.US, s?.rms ?: 0.0, s?.peak ?: 0, s?.durationMs ?: 0L, sr, bytes.size
            )
        }
        if (code == "wav_header_invalid" || code == "bad_audio") {
            val w = TtsCodec.parseWav(bytes)
            return code + " bytes=" + bytes.size + (if (w != null) " sr=${w.sampleRate} ch=${w.channels} bits=${w.bits} pcm=${w.pcmSize}" else " no_valid_wav")
        }
        return code
    }

    /** Chunk size that is a whole number of frames and never more than [maxBytes] (4 KB by default). */
    fun chunkSize(frameBytes: Int, maxBytes: Int = CHUNK_BYTES): Int {
        val f = frameBytes.coerceAtLeast(1)
        val cap = maxBytes.coerceAtLeast(f)
        val n = cap - (cap % f)
        return if (n > 0) n else f
    }

    /** True when a running write made no progress for longer than [timeoutMs]. */
    fun stalled(lastProgressAt: Long, now: Long, timeoutMs: Long = WRITE_TIMEOUT_MS): Boolean =
        lastProgressAt > 0L && now - lastProgressAt > timeoutMs

    /** True when the playback head stopped moving for longer than [stallMs] with frames still unplayed. */
    fun drainStalled(lastHeadChangeAt: Long, now: Long, head: Long, totalFrames: Long, stallMs: Long = DRAIN_STALL_MS): Boolean =
        lastHeadChangeAt > 0L && head < totalFrames && now - lastHeadChangeAt > stallMs

    /** Machine error code carried by a failed playback (shown in the Voice log and the notice). */
    fun codeOf(errorOrDetail: String): String {
        val d = errorOrDetail.trim()
        return when {
            d.isEmpty() -> ""
            d.startsWith("SILENT_AUDIO") -> "SILENT_AUDIO"
            d.startsWith("WRITE_TIMEOUT") -> "WRITE_TIMEOUT"
            d.startsWith("DRAIN_TIMEOUT") || d.startsWith("DRAIN_STALLED") -> "DRAIN_TIMEOUT"
            d.startsWith("PLAY_TIMEOUT") -> "PLAY_TIMEOUT"
            d.startsWith("audiotrack_play") || d.startsWith("audiotrack_build") || d.startsWith("audiotrack_state") || d.startsWith("audiotrack_minbuf") -> "AUDIO_TRACK"
            d.startsWith("wav_header_invalid") -> "wav_header_invalid"
            d.startsWith("stopped") || d.startsWith("CANCELLED") -> "STOPPED"
            else -> "PLAY_FAILED"
        }
    }
}
