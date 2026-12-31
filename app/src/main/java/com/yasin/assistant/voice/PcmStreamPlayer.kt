package com.yasin.assistant.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 1.26.0: streaming PCM player for the Gemini Live API (raw PCM16 24 kHz mono) and for streamed
 * Gemini TTS (audio/l16 24 kHz mono). Audio starts playing with the first chunk, not after the
 * whole answer arrived. [clear] drops buffered audio at once for barge-in / interruption.
 */
class PcmStreamPlayer(private val sampleRate: Int = 24000) {
    private val tag = "AETHER_LIVE_PLAYER"
    private val queue = LinkedBlockingQueue<ByteArray>(64) // bounded: drop-oldest in enqueue
    private val endMarker = ByteArray(0)
    private val lock = Any()
    @Volatile private var released = false
    @Volatile private var playing = false
    @Volatile private var totalWritten = 0L
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile var lastError: String = ""
        private set

    val isPlaying: Boolean get() = playing

    /** Start the writer thread. Safe to call once. */
    fun start(app: Context) {
        if (thread != null) return
        released = false
        lastError = ""
        thread = Thread({ runLoop(app.applicationContext) }, "aether-pcm-play").apply { isDaemon = true; start() }
    }

    /** Queue one PCM16 chunk (mono, [sampleRate]). Takes effect at once when playing. */
    fun enqueue(pcm: ByteArray) {
        if (released || pcm.isEmpty()) return
        while (!queue.offer(pcm)) queue.poll() // full: drop oldest, never grow unbounded
    }

    /** No more audio for this answer: the player drains and stops. */
    fun finish() {
        if (released) return
        // Evict-oldest like enqueue: a silently dropped end marker loses the drain.
        while (!queue.offer(endMarker)) queue.poll()
    }

    /** Wait until everything queued was played (or the timeout passed). Used by streaming TTS. */
    fun waitIdle(timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end && !released) {
            if (queue.isEmpty() && !playing) {
                try { Thread.sleep(80) } catch (e: InterruptedException) { return false }
                if (queue.isEmpty() && !playing) return true
            }
            try { Thread.sleep(25) } catch (e: InterruptedException) { return false }
        }
        return false
    }

    /** Barge-in / interrupt: throw away queued and playing audio now, keep the track for the next answer. */
    fun clear() {
        queue.clear()
        synchronized(lock) {
            val t = track ?: return
            try { t.pause() } catch (e: Exception) {}
            try { t.flush() } catch (e: Exception) {}
            // totalWritten stays cumulative to match playbackHeadPosition
            try { t.play() } catch (e: Exception) {}
        }
        playing = false
    }

    fun release() {
        released = true
        queue.clear()
        queue.offer(endMarker)
        try { thread?.interrupt() } catch (e: Exception) {}
        thread = null
        synchronized(lock) {
            val t = track
            track = null
            try { t?.pause() } catch (e: Exception) {}
            try { t?.flush() } catch (e: Exception) {}
            try { t?.release() } catch (e: Exception) {}
        }
        playing = false
        // totalWritten stays cumulative to match playbackHeadPosition
    }

    private fun buildTrack(app: Context): AudioTrack? {
        return try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val buf = maxOf(if (min > 0) min * 2 else 8192, 8192)
            val t = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(buf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            if (t.state != AudioTrack.STATE_INITIALIZED) {
                try { t.release() } catch (e: Exception) {}
                lastError = "AUDIO_TRACK state=${t.state}".also { Log.w(tag, it) }
                null
            } else t
        } catch (e: Exception) {
            lastError = "AUDIO_TRACK ${e.javaClass.simpleName}"
            Log.w(tag, "AudioTrack build failed: ${e.javaClass.simpleName}: ${e.message}")
            null
        }
    }

    private fun runLoop(app: Context) {
        val t = buildTrack(app) ?: run { thread = null; return }
        synchronized(lock) {
            if (released) { try { t.release() } catch (e: Exception) {}; return }
            track = t
            val r = try { t.play() } catch (e: Exception) { -1 }
            if (r != AudioTrack.SUCCESS) {
                lastError = "AUDIO_TRACK play=$r"
                try { t.release() } catch (e: Exception) {}
                track = null
                return
            }
        }
        try {
            while (!released) {
                val chunk = try { queue.poll(250, TimeUnit.MILLISECONDS) } catch (e: InterruptedException) { break } ?: continue
                if (chunk.isEmpty()) {
                    // End of one answer: drain what was written, then wait for the next answer.
                    drain(t)
                    playing = false
                    continue
                }
                if (released) break
                var off = 0
                while (off < chunk.size && !released) {
                    val n = minOf(1920, chunk.size - off) // 40 ms at 24 kHz mono 16-bit
                    var stopChunk = false
                    var written = 0
                    synchronized(lock) {
                        val cur = track
                        if (cur == null) stopChunk = true
                        else {
                            val w = cur.write(chunk, off, n)
                            if (w > 0) {
                                written = w
                                totalWritten += w
                                playing = true
                            } else {
                                lastError = "audio_write_$w"
                                stopChunk = true
                            }
                        }
                    }
                    if (stopChunk) break
                    off += written.coerceAtLeast(1)
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "player loop error: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            synchronized(lock) {
                val cur = track
                track = null
                try { cur?.stop() } catch (e: Exception) {}
                try { cur?.release() } catch (e: Exception) {}
            }
            playing = false
            thread = null // allow start() to restart after failure/release
        }
    }

    private fun drain(t: AudioTrack) {
        val frames = totalWritten / 2
        if (frames <= 0) return
        val waitStart = System.currentTimeMillis()
        val maxWait = (frames * 1000L / sampleRate) + 1500L
        try {
            while (!released && System.currentTimeMillis() - waitStart < maxWait) {
                val head = t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                if (head >= frames) break
                Thread.sleep(20)
            }
        } catch (e: Exception) {}
        // totalWritten stays cumulative to match playbackHeadPosition
    }
}
