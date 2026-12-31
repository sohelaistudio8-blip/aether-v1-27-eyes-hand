package com.yasin.assistant.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.sqrt

/**
 * 1.19.5: direct microphone recorder (AudioRecord, no Android SpeechRecognizer).
 *
 * - Checks RECORD_AUDIO itself. Missing permission returns PERMISSION_DENIED (never a silent loop).
 * - Uses MIC first in call mode too (1.19.6: VOICE_COMMUNICATION was near silent on the Vivo Y03t),
 *   falls back to VOICE_COMMUNICATION if MIC fails to initialize.
 * - Detects speech/silence with [VoiceVad]; detects a stalled AudioRecord even when read() returns 0.
 * - Only one recorder owns the microphone at a time ([current]); another running recorder is never
 *   cancelled by a new start (the new start gets MIC_CONFLICT instead). An expected cancel is logged
 *   with code CANCELLED and is not treated as an error.
 * - Reports real PCM bytes, bytes per second, duration, peak RMS, source and error code.
 * - Never throws. onDone is called exactly once on the main thread.
 */
class VoiceRecorder {

    data class Config(
        val sampleRate: Int = VoiceVad.SAMPLE_RATE,
        val callMode: Boolean = false,
        val speechRms: Double = VoiceVad.SPEECH_RMS,
        val silenceMs: Long = VoiceVad.SILENCE_STOP_MS,
        val emptyMs: Long = VoiceVad.EMPTY_STOP_MS,
        val maxMs: Long = VoiceVad.MAX_RECORD_MS,
        val preferredSource: Int? = null
    )

    data class Result(
        val wav: ByteArray?,
        val reason: String,            // OK, NO_SPEECH, TOO_SHORT, CANCELLED, PERMISSION_DENIED, INIT_FAILED, READ_ERROR, READ_STALL, MIC_CONFLICT
        val errorCode: Int = 0,        // AudioRecord state/error value or negative marker
        val source: Int = 0,
        val sourceName: String = "",
        val sampleRate: Int = VoiceVad.SAMPLE_RATE,
        val pcmBytes: Int = 0,
        val frames: Int = 0,
        val durationMs: Long = 0,
        val bytesPerSecond: Double = 0.0,
        val peakRms: Double = 0.0,
        val hadSpeech: Boolean = false,
        val sessionId: String = "",
        val callbackStatus: String = "delivered",
        val detail: String = ""
    ) {
        val ok: Boolean get() = wav != null && reason == "OK"
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var stopRequested = false
    @Volatile private var discard = false
    private var thread: Thread? = null
    // 1.19.7: fresh session id on EVERY start (LiveCallScreen keeps one recorder for the whole call).
    @Volatile private var sessionId: String = VoiceSessionLog.newSessionId("rec")

    val isRunning: Boolean get() = running
    val id: String get() = sessionId

    /**
     * 1.24.0: [onSpeechStart] (optional) is called ONCE on the main thread when the barge-in detector sees
     * sustained speech while AETHER is speaking (see [CallFlow.BargeDetector]). It does not end the
     * recording: Yasin's words keep being recorded and are delivered through [onDone] as usual.
     */
    fun start(
        context: Context,
        config: Config = Config(),
        onLog: (String) -> Unit = {},
        onLevel: (Float) -> Unit = {},
        onSpeechStart: (() -> Unit)? = null,
        onDone: (Result) -> Unit
    ) {
        val app = context.applicationContext
        // 1.19.7: new session id per recording start.
        val sid = VoiceSessionLog.newSessionId("rec")
        sessionId = sid
        fun log(step: String, code: String, buf: Int = 0, rms: Double = 0.0, cb: String = "-", detail: String = "") {
            try { onLog(VoiceSessionLog.line(sid, step, code, buf, rms, cb, detail)) } catch (e: Exception) {}
        }
        if (running) {
            log("recorder_start", "MIC_CONFLICT", cb = "onDone", detail = "recorder already running")
            val r = Result(null, "MIC_CONFLICT", detail = "recorder already running", sessionId = sid)
            main.post { try { onDone(r) } catch (e: Exception) {} }
            return
        }
        val granted = try {
            ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) { false }
        if (!granted) {
            log("recorder_start", "PERMISSION_DENIED", cb = "onDone", detail = "RECORD_AUDIO not granted")
            val r = Result(null, "PERMISSION_DENIED", errorCode = -1, callbackStatus = "delivered", detail = "RECORD_AUDIO not granted", sessionId = sid)
            main.post { try { onDone(r) } catch (e: Exception) {} }
            return
        }
        // One microphone owner at a time: never cancel another running recorder (a probe or a
        // second screen must not kill a live-call or diagnostic recording). Refuse the new start.
        val other = current
        if (other != null && other !== this && other.isRunning) {
            log("mic_arbiter", "MIC_BUSY", cb = "onDone", detail = "mic owned by ${other.id}; new start refused (single owner)")
            val r = Result(null, "MIC_CONFLICT", detail = "mic owned by another recorder ${other.id}", sessionId = sid)
            main.post { try { onDone(r) } catch (e: Exception) {} }
            return
        }
        running = true
        stopRequested = false
        discard = false
        current = this
        val order = if (config.preferredSource != null) {
            listOf(config.preferredSource) + VoicePolicy.sourceOrder(config.callMode).filter { it != config.preferredSource }
        } else VoicePolicy.sourceOrder(config.callMode)
        val wanted = order.first()
        log(
            "recorder_start", "OK",
            detail = "callMode=${config.callMode} want=${VoicePolicy.sourceName(wanted)} order=${order.joinToString(">") { VoicePolicy.sourceName(it) }} sr=${config.sampleRate} speechRms=${config.speechRms}"
        )
        thread = Thread {
            var rec: AudioRecord? = null
            var chosenSource = 0
            var pcmBytes = 0
            var frames = 0
            var peak = 0.0
            var hadSpeech = false
            var duration = 0L
            var reason = "INIT_FAILED"
            var errorCode = 0
            var detail = ""
            var pcm: ByteArrayOutputStream? = null
            try {
                val rate = config.sampleRate
                val min = try {
                    AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                } catch (e: Exception) { 0 }
                val bufBytes = maxOf(if (min > 0) min else 0, 3200)
                val sources = order
                var initError: String? = null
                for (src in sources) {
                    var candidate: AudioRecord? = null
                    try {
                        candidate = AudioRecord.Builder()
                            .setAudioSource(src)
                            .setAudioFormat(
                                AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(rate)
                                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                    .build()
                            )
                            .setBufferSizeInBytes(bufBytes * 2)
                            .build()
                        if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                            rec = candidate
                            chosenSource = src
                            break
                        }
                        initError = "source=${VoicePolicy.sourceName(src)} state=${candidate.state}"
                        errorCode = candidate.state
                        try { candidate.release() } catch (e: Exception) {}
                    } catch (e: SecurityException) {
                        initError = "source=${VoicePolicy.sourceName(src)} SecurityException ${(e.message ?: "").take(80)}"
                        errorCode = -1
                    } catch (e: Exception) {
                        initError = "source=${VoicePolicy.sourceName(src)} ${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}"
                        errorCode = -2
                    }
                }
                val r = rec
                if (r == null) {
                    reason = "INIT_FAILED"
                    detail = initError ?: "AudioRecord did not initialize"
                    log("recorder_init", "INIT_FAILED", 0, 0.0, "onDone", detail)
                } else {
                    log("recorder_init", "OK", detail = "source=${VoicePolicy.sourceName(chosenSource)} state=${r.state} bufferBytes=$bufBytes")
                    val out = ByteArrayOutputStream()
                    pcm = out
                    val sampleBuf = ShortArray(maxOf(bufBytes / 2, 800))
                    val started = System.currentTimeMillis()
                    var lastDataAt = started
                    var lastLevelPost = 0L
                    var lastBufLog = started
                    val state = VoiceVad.State()
                    // 1.24.0: barge-in onset detector (only when the caller asked for it).
                    val barge = if (onSpeechStart != null) BargeDetector() else null
                    var speechStartFired = false
                    try {
                        r.startRecording()
                    } catch (e: Exception) {
                        reason = "INIT_FAILED"
                        errorCode = -3
                        detail = "startRecording: ${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}"
                        log("recorder_start_recording", "FAILED", 0, 0.0, "onDone", detail)
                    }
                    if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        reason = "OK"
                        while (true) {
                            val loopAt = System.currentTimeMillis()
                            val n = try {
                                r.read(sampleBuf, 0, sampleBuf.size)
                            } catch (e: Exception) {
                                errorCode = -4
                                detail = "read: ${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}"
                                reason = "READ_ERROR"
                                break
                            }
                            if (n > 0) {
                                lastDataAt = loopAt
                                var sum = 0.0
                                for (i in 0 until n) {
                                    val v = sampleBuf[i].toInt()
                                    sum += v.toLong() * v
                                    out.write(v and 0xff)
                                    out.write((v shr 8) and 0xff)
                                }
                                frames += n
                                val rms = sqrt(sum / n)
                                val level = VoiceVad.level(rms)
                                val now = System.currentTimeMillis()
                                if (now - lastLevelPost > 70) {
                                    lastLevelPost = now
                                    try { main.post { try { onLevel(level) } catch (e: Exception) {} } } catch (e: Exception) {}
                                }
                                if (now - lastBufLog >= 500) {
                                    lastBufLog = now
                                    log(
                                        "recorder_buffer", "OK", out.size(), rms, "onLevel",
                                        "frames=$frames level=${String.format(Locale.US, "%.1f", rms)} noiseFloor=${String.format(Locale.US, "%.1f", state.noiseFloor)} speechThreshold=${String.format(Locale.US, "%.1f", state.threshold)} inSpeech=${state.inSpeech}"
                                    )
                                }
                                // 1.24.0: real-time speech onset while AETHER speaks (fires once, main thread).
                                if (barge != null && !speechStartFired && barge.feed(rms, now, started, state.threshold)) {
                                    speechStartFired = true
                                    log("recorder_speech_start", "BARGE_ONSET", out.size(), rms, "onSpeechStart", "afterMs=${now - started}")
                                    try { main.post { try { onSpeechStart?.invoke() } catch (e: Exception) {} } } catch (e: Exception) {}
                                }
                                val act = VoiceVad.step(
                                    state,
                                    VoiceVad.Input(rms, now, started, stopRequested, config.speechRms, config.silenceMs, config.emptyMs, config.maxMs)
                                )
                                if (act != VoiceVad.Action.CONTINUE) {
                                    reason = when (act) {
                                        VoiceVad.Action.STOP_NO_SPEECH -> "NO_SPEECH"
                                        VoiceVad.Action.STOP_REQUESTED -> if (discard) "CANCELLED" else "OK"
                                        else -> "OK"
                                    }
                                    break
                                }
                            } else if (n < 0) {
                                errorCode = n
                                detail = "AudioRecord.read returned $n"
                                reason = "READ_ERROR"
                                break
                            } else {
                                // n == 0: no data yet. The stall check must run here too or the loop hangs forever.
                                if (loopAt - lastDataAt > VoiceVad.STALL_MS) {
                                    errorCode = -5
                                    detail = "no audio buffers for ${loopAt - lastDataAt} ms"
                                    reason = "READ_STALL"
                                    break
                                }
                                if (stopRequested) {
                                    reason = if (discard) "CANCELLED" else "OK"
                                    break
                                }
                                val act = VoiceVad.step(
                                    state,
                                    VoiceVad.Input(0.0, loopAt, started, stopRequested, config.speechRms, config.silenceMs, config.emptyMs, config.maxMs)
                                )
                                if (act != VoiceVad.Action.CONTINUE) {
                                    reason = when (act) {
                                        VoiceVad.Action.STOP_NO_SPEECH -> "NO_SPEECH"
                                        VoiceVad.Action.STOP_REQUESTED -> if (discard) "CANCELLED" else "OK"
                                        else -> "OK"
                                    }
                                    break
                                }
                            }
                        }
                    } else if (reason == "OK") {
                        reason = "INIT_FAILED"
                        errorCode = -3
                        detail = "recordingState=${r.recordingState} after startRecording"
                        log("recorder_start_recording", "FAILED", 0, 0.0, "onDone", detail)
                    }
                    try { r.stop() } catch (e: Exception) {}
                    peak = state.peakRms
                    hadSpeech = state.hadSpeech
                    duration = System.currentTimeMillis() - started
                    pcmBytes = out.size()
                    if (reason == "OK" && discard) reason = "CANCELLED"
                    if (reason == "OK" && !hadSpeech) reason = "NO_SPEECH"
                    if (reason == "OK" && pcmBytes < VoiceVad.MIN_WAV_PCM_BYTES) reason = "TOO_SHORT"
                    val bps = VoiceVad.bytesPerSecond(pcmBytes, maxOf(duration, 1L))
                    log(
                        "recorder_stop", reason, pcmBytes, peak, "onDone",
                        "source=${VoicePolicy.sourceName(chosenSource)} durationMs=$duration frames=$frames bps=${String.format(Locale.US, "%.0f", bps)} hadSpeech=$hadSpeech noiseFloor=${String.format(Locale.US, "%.1f", state.noiseFloor)} speechThreshold=${String.format(Locale.US, "%.1f", state.threshold)} detail=$detail"
                    )
                }
            } catch (e: Exception) {
                reason = "INIT_FAILED"
                errorCode = -10
                detail = "${e.javaClass.simpleName}: ${(e.message ?: "").take(100)}"
                log("recorder_crash", reason, pcmBytes, peak, "onDone", detail)
            } finally {
                try { rec?.release() } catch (e: Exception) {}
                running = false
                if (current === this) current = null
                val bytes = pcm?.toByteArray() ?: ByteArray(0)
                val durationFinal = maxOf(duration, 1L)
                val bps = VoiceVad.bytesPerSecond(pcmBytes, durationFinal)
                val wav = if (reason == "OK" && hadSpeech && !discard && bytes.size >= VoiceVad.MIN_WAV_PCM_BYTES) wav(bytes, config.sampleRate) else null
                val finalReason = if (wav == null && reason == "OK") "NO_SPEECH" else reason
                val result = Result(
                    wav, finalReason, errorCode, chosenSource, VoicePolicy.sourceName(chosenSource), config.sampleRate,
                    pcmBytes, frames, duration, bps, peak, hadSpeech, sid, "delivered", detail
                )
                main.post {
                    val delivered = try { onDone(result); true } catch (e: Exception) { false }
                    if (!delivered) log("recorder_callback", "CALLBACK_FAILED", pcmBytes, peak, "failed", "onDone threw")
                }
            }
        }.apply { name = "aether-rec"; isDaemon = true; start() }
    }

    /** Stop now and keep what was said. */
    fun stop() {
        stopRequested = true
    }

    /** Stop and throw the audio away. */
    fun cancel() {
        stopRequested = true
        discard = true
    }

    companion object {
        /** The recorder that is running now. Kept so speech playback can release the microphone first. */
        @Volatile
        var current: VoiceRecorder? = null
            private set

        /** Short status for the diagnostic screen: which recorder holds the microphone, if any. */
        fun micStatus(): String {
            val c = current
            return if (c != null && c.isRunning) "active recorder=${c.id}" else "no active recorder"
        }

        /** Stop any recording and wait until AudioRecord is released (max [timeoutMs]). */
        suspend fun pauseForSpeech(timeoutMs: Long = 2500) {
            val r = current ?: return
            r.cancel()
            val end = System.currentTimeMillis() + timeoutMs
            while (r.running && System.currentTimeMillis() < end) {
                try { kotlinx.coroutines.delay(25) } catch (e: Exception) { break }
            }
        }

        fun wav(pcm: ByteArray, sampleRate: Int): ByteArray {
            val out = ByteArrayOutputStream(pcm.size + 44)
            fun le32(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff); out.write((v shr 16) and 0xff); out.write((v shr 24) and 0xff) }
            fun le16(v: Int) { out.write(v and 0xff); out.write((v shr 8) and 0xff) }
            out.write("RIFF".toByteArray(Charsets.US_ASCII)); le32(36 + pcm.size); out.write("WAVE".toByteArray(Charsets.US_ASCII))
            out.write("fmt ".toByteArray(Charsets.US_ASCII)); le32(16); le16(1); le16(1); le32(sampleRate)
            le32(sampleRate * 2); le16(2); le16(16)
            out.write("data".toByteArray(Charsets.US_ASCII)); le32(pcm.size); out.write(pcm)
            return out.toByteArray()
        }
    }
}
