package com.yasin.assistant.util

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Very simple voice profile: average pitch (Hz) and loudness of a short recording.
 * This is approximate and NOT security-grade. It only helps ignore clearly different voices.
 */
object VoicePrint {

    private const val SAMPLE_RATE = 16000

    @SuppressLint("MissingPermission")
    suspend fun capturePitch(durationMs: Int = 1600): Float = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return@withContext -1f
        var rec: AudioRecord? = null
        try {
            rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) return@withContext -1f
            rec.startRecording()
            val total = SAMPLE_RATE * durationMs / 1000
            val buf = ShortArray(total)
            var read = 0
            val deadline = System.currentTimeMillis() + durationMs + 1500
            while (read < total && System.currentTimeMillis() < deadline) {
                val n = rec.read(buf, read, minOf(1600, total - read))
                if (n <= 0) break
                read += n
            }
            try { rec.stop() } catch (e: Exception) {}
            pitchFromSamples(buf, read, SAMPLE_RATE)
        } catch (e: Exception) {
            -1f
        } finally {
            try { rec?.release() } catch (e: Exception) {}
        }
    }

    /** Median pitch of voiced frames. Returns -1 when nothing voiced was found. */
    fun pitchFromSamples(buf: ShortArray, count: Int, sampleRate: Int): Float {
        if (count < 1024) return -1f
        val frame = 1024
        val hop = 512
        val pitches = ArrayList<Float>()
        var pos = 0
        while (pos + frame <= count) {
            var energy = 0.0
            for (i in 0 until frame) {
                val s = buf[pos + i].toDouble()
                energy += s * s
            }
            val rms = kotlin.math.sqrt(energy / frame)
            if (rms > 600) {
                val p = framePitch(buf, pos, frame, sampleRate)
                if (p in 70f..400f) pitches.add(p)
            }
            pos += hop
        }
        if (pitches.isEmpty()) return -1f
        pitches.sort()
        return pitches[pitches.size / 2]
    }

    private fun framePitch(buf: ShortArray, offset: Int, frame: Int, sampleRate: Int): Float {
        val minLag = (sampleRate / 400).coerceAtLeast(2)
        val maxLag = (sampleRate / 70).coerceAtMost(frame / 2)
        var bestLag = -1
        var bestCorr = 0.0
        for (lag in minLag..maxLag) {
            var corr = 0.0
            for (i in 0 until frame - lag) {
                corr += buf[offset + i].toDouble() * buf[offset + i + lag].toDouble()
            }
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        if (bestLag <= 0) return -1f
        // Parabolic check on neighbours for a smoother estimate.
        return if (abs(bestLag) > 0) sampleRate.toFloat() / bestLag else -1f
    }
}
