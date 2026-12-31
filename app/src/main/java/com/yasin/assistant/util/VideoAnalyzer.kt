package com.yasin.assistant.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer

/**
 * Small, library-free video helper: samples a few downscaled frames with MediaMetadataRetriever
 * and copies the audio track into a short .m4a with MediaExtractor/MediaMuxer (no re-encode).
 * Bitmaps are recycled right after each frame so memory stays low on a 4 GB phone.
 */
object VideoAnalyzer {

    data class VideoInfo(
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val frames: List<String>, // base64 JPEG
        val frameTimesMs: List<Long>
    )

    /** Reads basic info and up to [maxFrames] frames. Returns null when the file cannot be read. */
    suspend fun extractFrames(context: Context, uri: Uri, maxFrames: Int = 8): VideoInfo? = withContext(Dispatchers.IO) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            if (duration <= 0L) return@withContext null
            val count = maxFrames.coerceIn(1, 10)
            val frames = ArrayList<String>()
            val times = ArrayList<Long>()
            val maxSide = 640
            for (i in 0 until count) {
                val tMs = (duration * (i + 0.5) / count).toLong().coerceIn(0L, (duration - 1).coerceAtLeast(0L))
                var bmp: Bitmap? = null
                try {
                    bmp = mmr.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp == null) continue
                    val bw = bmp.width
                    val bh = bmp.height
                    val scale = if (bw > maxSide || bh > maxSide) maxSide.toFloat() / maxOf(bw, bh) else 1f
                    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bw * scale).toInt().coerceAtLeast(1), (bh * scale).toInt().coerceAtLeast(1), true) else bmp
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 62, out)
                    if (scaled !== bmp) scaled.recycle()
                    frames.add(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
                    times.add(tMs)
                } catch (e: Exception) {
                    // skip one bad frame, keep the rest
                } finally {
                    try { bmp?.recycle() } catch (e: Exception) {}
                }
            }
            if (frames.isEmpty()) return@withContext null
            VideoInfo(duration, w, h, frames, times)
        } catch (e: Exception) {
            null
        } finally {
            try { mmr.release() } catch (e: Exception) {}
        }
    }

    /**
     * Copies the first [maxMs] of the audio track into a small .m4a in the cache folder.
     * Returns the file, or null when there is no audio track or the copy fails.
     */
    suspend fun extractAudio(context: Context, uri: Uri, maxMs: Long = 90_000L, maxBytes: Int = 6_000_000): File? = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        val out = File(context.cacheDir, "aether_audio.m4a")
        try {
            extractor.setDataSource(context, uri, null)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return@withContext null
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext null
            // MediaMuxer MP4 supports AAC audio; other codecs are skipped honestly.
            if (!mime.contains("aac", true) && !mime.contains("mp4a", true)) return@withContext null
            if (out.exists()) out.delete()
            muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(format)
            muxer.start()
            val declared = try { format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) } catch (e: Exception) { 0 }
            val maxSample = declared.coerceAtLeast(1024 * 1024)
            val buf = ByteBuffer.allocate(maxSample)
            val info = android.media.MediaCodec.BufferInfo()
            var total = 0
            while (true) {
                buf.clear()
                val size = extractor.readSampleData(buf, 0)
                if (size < 0) break
                val timeUs = extractor.sampleTime
                if (timeUs > maxMs * 1000L) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = timeUs
                info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(outTrack, buf, info)
                total += size
                if (total > maxBytes) break
                if (!extractor.advance()) break
            }
            try { muxer.stop() } catch (e: Exception) {}
            try { muxer.release() } catch (e: Exception) {}
            muxer = null
            if (total <= 0 || !out.exists() || out.length() <= 0) return@withContext null
            out
        } catch (e: Exception) {
            try { muxer?.release() } catch (ex: Exception) {}
            try { if (out.exists()) out.delete() } catch (ex: Exception) {}
            null
        } finally {
            try { extractor.release() } catch (e: Exception) {}
        }
    }

    /** Saves a text report to Downloads/AETHER. Returns the file name, or null on failure. */
    fun saveText(context: Context, name: String, text: String): String? {
        return try {
            val bytes = text.toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AETHER")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                "Downloads/AETHER/$name"
            } else {
                val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                val dir = File(baseDir, "AETHER")
                if (!dir.exists()) dir.mkdirs()
                File(dir, name).writeBytes(bytes)
                File(dir, name).absolutePath
            }
        } catch (e: Exception) {
            null
        }
    }
}
