package com.yasin.assistant.net

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.yasin.assistant.util.VoiceAudioSession
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * 1.19.6: ONE shared speech player for the whole app (chat, typed commands, live call, self-test).
 * - Gemini TTS audio (WAV: 24 kHz, 16-bit, mono L16): played with an AudioTrack STREAM directly from
 *   the PCM, with the real sample rate / channels / encoding from the WAV header, real RMS and drain.
 * - ElevenLabs MP3: MediaPlayer on the same media stream with audio focus.
 *
 * 1.19.7 ownership and focus fixes (from the 2026-12-24 live-call log):
 * - During a live call ([VoiceAudioSession.isCallActive]) playback keeps MODE_IN_COMMUNICATION and
 *   uses USAGE_VOICE_COMMUNICATION; it never resets the mode to MODE_NORMAL.
 * - Focus is per generation: an old playback finishing late cannot release the new playback's focus.
 * - [stop] also abandons focus and restores call mode when a live call is active.
 * - Every playback uses its own cache file (aether_tts_<gen>_<nanos>.mp3/wav), so concurrent
 *   playbacks never overwrite each other's file.
 * - [isPlaying], the active generation and the focus request are guarded by one lock.
 *
 * 1.23.0 playback bug fix (phone log 1.21.0: HTTP 200, buf=144570B, rms=0.0, playedBytes=0, cb=timeout):
 * - A silent WAV (rms/peak under the speech threshold) is rejected BEFORE playback with error
 *   SILENT_AUDIO, so the caller moves to the next provider at once (no 18 s hang).
 * - AudioTrack.play() result is checked. If the track does not start or makes no progress for 4 s
 *   (WRITE_TIMEOUT) it is stopped at once; the failure carries its real code.
 * - The PCM is written in 4 KB chunks; playedBytes and rms are published live in [lastStats] while
 *   playing (no full-buffer wait).
 * - If the call-mode track (USAGE_VOICE_COMMUNICATION) fails, one retry uses USAGE_MEDIA.
 * - Drain waits for the playback head but stops with DRAIN_TIMEOUT when the head stops moving.
 */
object VoicePlayer {
    private const val TAG = "AETHER_TTS_PLAYER"
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    @Volatile var isPlaying: Boolean = false
        private set

    data class PlayStats(
        val engine: String = "",
        val ok: Boolean = false,
        val bytesPlayed: Int = 0,
        val totalBytes: Int = 0,
        val rms: Double = 0.0,
        val audioMs: Long = 0L,
        val playMs: Long = 0L,
        val detail: String = "",
        val error: String = "",
        val peak: Int = 0
    )

    @Volatile var lastStats: PlayStats = PlayStats()
        private set

    /**
     * 1.24.0: real playback loudness 0..1 right now, for the call-screen waveform.
     * Gemini WAV: RMS of the PCM chunk just written to the AudioTrack. ElevenLabs MP3: Android
     * Visualizer on the MediaPlayer audio session when the system allows it (else 0 while playing,
     * the call screen then uses a calm pulse). Reset to 0 on stop/end.
     */
    @Volatile var liveLevel: Float = 0f
        private set

    /** 1.24.0: wakes a waiting caller at once when stop() cancels the playback. */
    private var activeWake: (() -> Unit)? = null
    private var visualizer: android.media.audiofx.Visualizer? = null

    private var player: MediaPlayer? = null
    private var track: AudioTrack? = null
    private var focus: AudioFocusRequest? = null
    private var focusManager: AudioManager? = null
    private var previousMode: Int = -1
    private var generation = 0

    private fun attrs(inCall: Boolean): AudioAttributes = AudioAttributes.Builder()
        .setUsage(if (inCall) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** Must be called while holding [lock]. Call mode wins: never moves to MODE_NORMAL during a call. */
    private fun requestFocusLocked(app: Context, a: AudioAttributes): Boolean {
        return try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            val inCall = VoiceAudioSession.isCallActive
            if (!inCall) {
                previousMode = am.mode
                try { am.mode = AudioManager.MODE_NORMAL } catch (e: Exception) {
                    Log.w(TAG, "set MODE_NORMAL failed: ${e.javaClass.simpleName}")
                }
            } else {
                previousMode = AudioManager.MODE_IN_COMMUNICATION
                try { if (am.mode != AudioManager.MODE_IN_COMMUNICATION) am.mode = AudioManager.MODE_IN_COMMUNICATION } catch (e: Exception) {
                    Log.w(TAG, "keep call mode failed: ${e.javaClass.simpleName}")
                }
            }
            focusManager = am
            if (Build.VERSION.SDK_INT >= 26) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(a)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener { }
                    .build()
                focus = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "requestFocus failed: ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    /** Must be called while holding [lock]. Restores call mode when a call is active. */
    private fun abandonFocusLocked() {
        val am = focusManager
        try {
            if (am != null) {
                if (Build.VERSION.SDK_INT >= 26) focus?.let { f -> am.abandonAudioFocusRequest(f) }
                else {
                    @Suppress("DEPRECATION")
                    am.abandonAudioFocus(null)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "abandonFocus failed: ${e.javaClass.simpleName}")
        }
        focus = null
        focusManager = null
        val ctx = currentApp
        if (ctx != null) {
            if (VoiceAudioSession.isCallActive) {
                VoiceAudioSession.restoreCallMode(ctx)
                try { if (am != null && am.mode != AudioManager.MODE_IN_COMMUNICATION) am.mode = AudioManager.MODE_IN_COMMUNICATION } catch (e: Exception) {}
            } else if (previousMode >= 0) {
                try { am?.mode = previousMode } catch (e: Exception) {}
            }
        }
        previousMode = -1
    }

    private var currentApp: Context? = null

    /** Preferred output device right now (Bluetooth or wired headset when one is connected). */
    private fun preferredDevice(am: AudioManager?): AudioDeviceInfo? {
        return try {
            val outs = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: return null
            outs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
        } catch (e: Exception) { null }
    }

    /** Release players/track and abandon focus of the current generation. Caller holds [lock]. */
    private fun releaseLocked(abandonFocus: Boolean) {
        try { visualizer?.enabled = false } catch (e: Exception) {}
        try { visualizer?.release() } catch (e: Exception) {}
        visualizer = null
        liveLevel = 0f
        try { player?.stop() } catch (e: Exception) {}
        try { player?.release() } catch (e: Exception) {}
        player = null
        try { track?.pause() } catch (e: Exception) {}
        try { track?.flush() } catch (e: Exception) {}
        try { track?.release() } catch (e: Exception) {}
        track = null
        if (abandonFocus) abandonFocusLocked()
    }

    /**
     * Stop the current speech and release everything. Safe to call any time.
     * 1.24.0: a caller waiting for [play]'s onDone is woken at once with false and error STOPPED, so a
     * barge-in or Stop never waits for the old playback timeout.
     */
    fun stop() {
        val wake: (() -> Unit)?
        synchronized(lock) {
            generation++
            val wasActive = isPlaying || activeWake != null
            isPlaying = false
            lastStats = if (wasActive) {
                lastStats.copy(ok = false, error = if (lastStats.error.isBlank()) "STOPPED" else lastStats.error, detail = lastStats.detail + " (stopped)")
            } else lastStats
            wake = activeWake
            activeWake = null
            releaseLocked(abandonFocus = true)
        }
        try { wake?.invoke() } catch (e: Exception) {}
    }

    /**
     * Play audio bytes now. Releases the old player first.
     * Returns true when playback started; [onDone] is called once on the main thread
     * with true when the line finished playing and false when it failed (see [PlayStats.error]).
     */
    fun play(app: Context, bytes: ByteArray, provider: String, onDone: (Boolean) -> Unit): Boolean {
        val my: Int
        val a: AudioAttributes
        // Single-shot completion; stop() can wake it early with false (STOPPED).
        val settled = AtomicBoolean(false)
        fun callOnce(ok: Boolean) {
            if (settled.compareAndSet(false, true)) {
                try { onDone(ok) } catch (e: Exception) { Log.w(TAG, "onDone threw: ${e.javaClass.simpleName}") }
            }
        }
        val wake: () -> Unit = { main.post { callOnce(false) } }
        synchronized(lock) {
            // New generation: old callbacks are now stale and cannot touch the new playback.
            generation++
            my = generation
            releaseLocked(abandonFocus = true)
            isPlaying = true
            activeWake = wake
            currentApp = app.applicationContext
            lastStats = PlayStats(engine = provider, totalBytes = bytes.size, detail = "starting")
            val inCall = VoiceAudioSession.isCallActive
            a = attrs(inCall)
            requestFocusLocked(app, a)
        }
        fun finish(ok: Boolean, stats: PlayStats) {
            synchronized(lock) {
                // Stale completion from an older playback: do not touch state or focus of the new one.
                if (generation != my) return
                isPlaying = false
                activeWake = null
                lastStats = stats.copy(ok = ok)
                releaseLocked(abandonFocus = true)
            }
            main.post { callOnce(ok) }
        }
        if (provider == "gemini") {
            return startWavPlayback(app, bytes, my, a, ::finish)
        }
        return playWithMediaPlayer(app, bytes, provider, my, a, ::finish)
    }

    private fun failStats(engine: String, bytes: Int, stats: TtsPlayback.AudioStats?, durationMs: Long, detail: String, code: String): PlayStats =
        PlayStats(engine, false, 0, bytes, stats?.rms ?: 0.0, durationMs, 0, detail, code, stats?.peak ?: 0)

    /**
     * 1.23.0: Gemini WAV. First a pure precheck (header + real PCM loudness). Silent audio never reaches
     * the AudioTrack: it fails at once with SILENT_AUDIO. Otherwise one background thread tries the
     * call-mode track and, if that fails, one retry with media attributes. Chunked streaming, live
     * progress and a 4 s write watchdog are inside [streamTrack].
     */
    private fun startWavPlayback(
        app: Context,
        bytes: ByteArray,
        my: Int,
        a: AudioAttributes,
        finish: (Boolean, PlayStats) -> Unit
    ): Boolean {
        val info = TtsCodec.parseWav(bytes)
        if (info == null || info.bits != 16 || info.channels !in 1..2 || info.sampleRate !in 8000..48000) {
            val st = failStats("gemini", bytes.size, null, 0L, "wav_header_invalid", "wav_header_invalid")
            lastStats = st
            finish(false, st)
            return false
        }
        val astats = TtsPlayback.analyzeWav(bytes)
        if (astats == null || astats.samples <= 0L) {
            val st = failStats("gemini", bytes.size, astats, 0L, TtsPlayback.precheckDetail(bytes, "gemini", "bad_audio"), "bad_audio")
            lastStats = st
            finish(false, st)
            return false
        }
        val pre = if (astats.silent) "SILENT_AUDIO" else ""
        if (pre.isNotEmpty()) {
            val st = failStats("gemini", bytes.size, astats, astats.durationMs, TtsPlayback.precheckDetail(bytes, "gemini", pre), pre)
            lastStats = st
            finish(false, st)
            return false
        }
        Thread {
            val first = streamTrack(app, bytes, info, astats, my, a)
            var result = first
            if (!first.ok && isCurrent(my) && first.error != "STOPPED" && a.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION) {
                Log.w(TAG, "call-mode AudioTrack failed (${first.error}: ${first.detail}); retrying with USAGE_MEDIA")
                val second = streamTrack(app, bytes, info, astats, my, attrs(false))
                result = second.copy(detail = second.detail + " (media_retry; first=${first.error})")
            }
            finish(result.ok, result)
        }.apply { name = "aether-wav"; isDaemon = true; start() }
        return true
    }

    /** One AudioTrack streaming attempt. Publishes live progress; watchdog stops a stalled write after 4 s. */
    private fun streamTrack(
        app: Context,
        bytes: ByteArray,
        info: TtsCodec.WavInfo,
        astats: TtsPlayback.AudioStats,
        my: Int,
        a: AudioAttributes
    ): PlayStats {
        val engine = "gemini"
        fun fail(code: String, detail: String, playMs: Long = 0L): PlayStats =
            failStats(engine, bytes.size, astats, astats.durationMs, detail, code).copy(playMs = playMs)
        val started = System.currentTimeMillis()
        val channelMask = if (info.channels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val minBuf = try {
            AudioTrack.getMinBufferSize(info.sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        } catch (e: Exception) { 0 }
        if (minBuf <= 0) return fail("AUDIO_TRACK", "audiotrack_minbuf_$minBuf usage=${a.usage}")
        val bufBytes = maxOf(minBuf * 2, 8192)
        val t: AudioTrack
        try {
            t = AudioTrack.Builder()
                .setAudioAttributes(a)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(info.sampleRate)
                        .setChannelMask(channelMask)
                        .build()
                )
                .setBufferSizeInBytes(bufBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack build failed: ${e.javaClass.simpleName}: ${e.message}")
            return fail("AUDIO_TRACK", "audiotrack_build: ${e.javaClass.simpleName} usage=${a.usage}")
        }
        if (t.state != AudioTrack.STATE_INITIALIZED) {
            val st = t.state
            try { t.release() } catch (e: Exception) {}
            return fail("AUDIO_TRACK", "audiotrack_state_$st usage=${a.usage}")
        }
        synchronized(lock) {
            if (generation != my) { try { t.release() } catch (e: Exception) {}; return fail("STOPPED", "stopped") }
            track = t
        }
        try {
            val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            preferredDevice(am)?.let { dev -> t.setPreferredDevice(dev) }
        } catch (e: Exception) {}
        val frameBytes = info.channels * 2
        val totalFrames = (info.pcmSize / frameBytes).toLong()
        val fmt = "sr=${info.sampleRate} ch=${info.channels} bits=${info.bits} frames=$totalFrames usage=${a.usage} rmsPre=${"%.2f".format(Locale.US, astats.rms)} peakPre=${astats.peak}"
        val playResult = try { t.play() } catch (e: Exception) { -100 }
        if (playResult != AudioTrack.SUCCESS) {
            try { t.release() } catch (e: Exception) {}
            synchronized(lock) { if (track === t) track = null }
            return fail("AUDIO_TRACK", "audiotrack_play_$playResult $fmt")
        }
        val played = AtomicInteger(0)
        val lastProgress = AtomicLong(System.currentTimeMillis())
        val writesDone = AtomicBoolean(false)
        val abort = AtomicReference("")
        val workerResult = AtomicReference<PlayStats?>(null)

        val worker = Thread {
            var err = ""
            var playedFinal = 0
            try {
                val chunk = TtsPlayback.chunkSize(frameBytes)
                var off = info.pcmOffset
                val end = info.pcmOffset + (totalFrames * frameBytes).toInt()
                while (off < end && isCurrent(my)) {
                    if (abort.get().isNotEmpty()) { err = abort.get(); break }
                    val n = minOf(chunk, end - off)
                    val w = t.write(bytes, off, n)
                    if (w <= 0) {
                        err = if (abort.get().isNotEmpty()) abort.get() else "audio_write_$w"
                        break
                    }
                    // 1.24.0: live level of the sound really written to the speaker (for the call wave).
                    liveLevel = pcmChunkLevel(bytes, off, w)
                    off += w
                    playedFinal = played.addAndGet(w)
                    lastProgress.set(System.currentTimeMillis())
                    // Live progress: playedBytes and rms grow while the sound plays (visible even on a timeout).
                    lastStats = PlayStats(
                        engine, true, playedFinal, bytes.size, astats.rms, astats.durationMs,
                        System.currentTimeMillis() - started, "playing $fmt played=$playedFinal/${info.pcmSize}", "", astats.peak
                    )
                }
                writesDone.set(true)
                if (err.isEmpty() && isCurrent(my)) {
                    // Wait until the playback head has really passed the last frame, but never hang:
                    // the head must keep moving (DRAIN_STALL_MS) and the total wait is bounded.
                    val waitStart = System.currentTimeMillis()
                    val maxWait = astats.durationMs + TtsPlayback.DRAIN_STALL_MS + 2000L
                    var lastHead = t.playbackHeadPosition.toLong() and 0xffffffffL
                    var lastMove = waitStart
                    while (isCurrent(my)) {
                        val now = System.currentTimeMillis()
                        val head = t.playbackHeadPosition.toLong() and 0xffffffffL
                        if (head >= totalFrames) break
                        if (head != lastHead) { lastHead = head; lastMove = now }
                        if (abort.get().isNotEmpty()) { err = abort.get(); break }
                        if (TtsPlayback.drainStalled(lastMove, now, head, totalFrames)) {
                            err = "DRAIN_STALLED head=$head/$totalFrames"
                            break
                        }
                        if (now - waitStart > maxWait) {
                            err = "DRAIN_TIMEOUT head=$head/$totalFrames"
                            break
                        }
                        try { Thread.sleep(20) } catch (e: InterruptedException) { break }
                    }
                }
                if (!isCurrent(my) && err.isEmpty()) err = "STOPPED"
                if (abort.get().isNotEmpty() && err.isEmpty()) err = abort.get()
                try { t.stop() } catch (e: Exception) {}
            } catch (e: Exception) {
                Log.w(TAG, "AudioTrack stream error: ${e.javaClass.simpleName}: ${e.message}")
                if (err.isEmpty()) err = if (abort.get().isNotEmpty()) abort.get() else "${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}"
            } finally {
                writesDone.set(true)
                if (isCurrent(my)) liveLevel = 0f
                try { t.release() } catch (e: Exception) {}
                synchronized(lock) { if (track === t) track = null }
                val p = played.get()
                val ok = err.isEmpty() && isCurrent(my) && p > 0
                val playMs = System.currentTimeMillis() - started
                val code = if (ok) "" else TtsPlayback.codeOf(err.ifEmpty { if (!isCurrent(my)) "stopped" else "PLAY_FAILED" })
                val detail = "audiotrack_stream $fmt played=$p/${info.pcmSize}" + (if (err.isNotEmpty()) " err=$err" else "")
                val stats = PlayStats(engine, ok, p, bytes.size, astats.rms, astats.durationMs, playMs, detail, code, astats.peak)
                workerResult.set(stats)
                lastStats = stats
            }
        }.apply { name = "aether-wav-write"; isDaemon = true; start() }

        // Watchdog: a blocking AudioTrack.write() that makes no progress for WRITE_TIMEOUT_MS is aborted
        // (pause/flush/stop unblock it) with error WRITE_TIMEOUT; never an 18 s hang.
        val watchdog = Thread {
            try {
                while (worker.isAlive) {
                    if (!writesDone.get() && abort.get().isEmpty()) {
                        val now = System.currentTimeMillis()
                        if (TtsPlayback.stalled(lastProgress.get(), now)) {
                            abort.set("WRITE_TIMEOUT played=${played.get()}/${info.pcmSize} after ${TtsPlayback.WRITE_TIMEOUT_MS}ms")
                            Log.w(TAG, "AudioTrack write stalled: ${abort.get()}")
                            try { t.pause() } catch (e: Exception) {}
                            try { t.flush() } catch (e: Exception) {}
                            try { t.stop() } catch (e: Exception) {}
                        }
                    }
                    try { Thread.sleep(TtsPlayback.PROGRESS_POLL_MS) } catch (e: InterruptedException) { break }
                }
            } catch (e: Exception) {}
        }.apply { name = "aether-wav-watchdog"; isDaemon = true; start() }
        try { worker.join(astats.durationMs + TtsPlayback.WRITE_TIMEOUT_MS + TtsPlayback.DRAIN_STALL_MS + 6000L) } catch (e: InterruptedException) {}
        try { watchdog.interrupt() } catch (e: Exception) {}
        val res = workerResult.get()
        if (res != null) return res
        // Worker did not finish even after the joins: abort and report the real cause.
        abort.set("WRITE_TIMEOUT played=${played.get()}/${info.pcmSize} worker_did_not_finish")
        try { t.pause() } catch (e: Exception) {}
        try { t.flush() } catch (e: Exception) {}
        try { t.stop() } catch (e: Exception) {}
        try { t.release() } catch (e: Exception) {}
        synchronized(lock) { if (track === t) track = null }
        val p = played.get()
        return fail(TtsPlayback.codeOf(abort.get()), "audiotrack_stream $fmt played=$p/${info.pcmSize} err=${abort.get()}", System.currentTimeMillis() - started)
            .copy(bytesPlayed = p)
    }

    private fun isCurrent(my: Int): Boolean = synchronized(lock) { generation == my }

    /** 1.24.0: RMS of a little-endian 16-bit PCM chunk mapped to a 0..1 level. Never NaN. */
    private fun pcmChunkLevel(bytes: ByteArray, off: Int, len: Int): Float {
        val n = len / 2
        if (n <= 0) return 0f
        var sum = 0.0
        var i = 0
        while (i < n) {
            val lo = bytes[off + i * 2].toInt() and 0xff
            val hi = bytes[off + i * 2 + 1].toInt()
            val v = ((hi shl 8) or lo).toShort().toDouble()
            sum += v * v
            i++
        }
        val rms = kotlin.math.sqrt(sum / n)
        return com.yasin.assistant.util.VoiceVad.level(rms)
    }

    /** 1.24.0: optional real output level for MP3 playback through Android Visualizer (fails silently). */
    private fun startVisualizer(mp: MediaPlayer, my: Int) {
        try {
            val vis = android.media.audiofx.Visualizer(mp.audioSessionId)
            vis.captureSize = 512
            vis.setDataCaptureListener(object : android.media.audiofx.Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: android.media.audiofx.Visualizer?, waveform: ByteArray?, samplingRate: Int) {
                    if (waveform == null || waveform.isEmpty() || !isCurrent(my)) return
                    var sum = 0.0
                    for (b in waveform) {
                        val x = (b.toInt() and 0xff) - 128
                        sum += x.toDouble() * x
                    }
                    val rms = kotlin.math.sqrt(sum / waveform.size)
                    liveLevel = (rms / 55.0).toFloat().coerceIn(0f, 1f)
                }
                override fun onFftDataCapture(v: android.media.audiofx.Visualizer?, fft: ByteArray?, samplingRate: Int) {}
            }, android.media.audiofx.Visualizer.getMaxCaptureRate() / 2, true, false)
            vis.enabled = true
            synchronized(lock) { if (generation == my) visualizer = vis else { try { vis.release() } catch (e: Exception) {} } }
        } catch (e: Exception) {
            Log.w(TAG, "Visualizer not available for MP3 level: ${e.javaClass.simpleName}")
        }
    }

    /** ElevenLabs MP3: MediaPlayer on the media stream. Reports real duration and byte count. */
    private fun playWithMediaPlayer(
        app: Context,
        bytes: ByteArray,
        provider: String,
        my: Int,
        a: AudioAttributes,
        finish: (Boolean, PlayStats) -> Unit
    ): Boolean {
        return try {
            // 1.19.7: unique cache file per playback (no concurrent overwrite).
            val f = File(app.cacheDir, "aether_tts_${my}_${System.nanoTime()}.${if (provider == "gemini") "wav" else "mp3"}")
            f.writeBytes(bytes)
            val mp = MediaPlayer()
            synchronized(lock) {
                if (generation != my) { try { mp.release() } catch (e: Exception) {}; f.delete(); return false }
                player = mp
            }
            mp.setAudioAttributes(a)
            mp.setDataSource(f.absolutePath)
            var durationMs = 0L
            mp.setOnCompletionListener { m ->
                val dur = durationMs
                try { m.release() } catch (e: Exception) {}
                synchronized(lock) { if (player === m) player = null }
                try { f.delete() } catch (e: Exception) {}
                val ok = isCurrent(my)
                finish(ok, PlayStats(provider, ok, bytes.size, bytes.size, 0.0, dur, dur, "mediaplayer complete ${f.name}", if (ok) "" else "STOPPED"))
            }
            mp.setOnErrorListener { m, what, extra ->
                val dur = durationMs
                try { m.release() } catch (e: Exception) {}
                synchronized(lock) { if (player === m) player = null }
                try { f.delete() } catch (e: Exception) {}
                finish(false, PlayStats(provider, false, 0, bytes.size, 0.0, dur, 0, "mediaplayer_error what=$what extra=$extra ${f.name}", "PLAY_FAILED"))
                true
            }
            mp.prepare()
            durationMs = try { mp.duration.toLong() } catch (e: Exception) { 0L }
            mp.setVolume(1f, 1f)
            if (!isCurrent(my)) {
                try { mp.release() } catch (e: Exception) {}
                synchronized(lock) { if (player === mp) player = null }
                try { f.delete() } catch (e: Exception) {}
                return false
            }
            lastStats = PlayStats(provider, true, 0, bytes.size, 0.0, durationMs, 0, "mediaplayer playing ${f.name}")
            startVisualizer(mp, my)
            mp.start()
            true
        } catch (e: Exception) {
            Log.w(TAG, "MediaPlayer failed: ${e.javaClass.simpleName}: ${e.message}")
            synchronized(lock) { try { player?.release() } catch (ex: Exception) {}; player = null }
            finish(false, PlayStats(provider, false, 0, bytes.size, 0.0, 0, 0, "mediaplayer_exception: ${e.javaClass.simpleName}: ${(e.message ?: "").take(80)}", "PLAY_FAILED"))
            false
        }
    }
}
