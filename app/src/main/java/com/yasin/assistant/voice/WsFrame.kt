package com.yasin.assistant.voice

import java.io.ByteArrayOutputStream

/**
 * 1.26.0: minimal RFC 6455 frame codec (no third-party library). Pure Kotlin, unit tested.
 * Client frames are always masked; server frames are not. Handles 7-bit, 16-bit and 64-bit
 * payload lengths and FIN = false continuation frames (the caller joins them).
 */
object WsFrame {
    const val OP_TEXT = 0x1
    const val OP_BINARY = 0x2
    const val OP_CLOSE = 0x8
    const val OP_PING = 0x9
    const val OP_PONG = 0xA
    const val OP_CONT = 0x0

    data class Frame(val fin: Boolean, val opcode: Int, val payload: ByteArray)

    data class Decoded(val frame: Frame, val consumed: Int)

    fun mask(payload: ByteArray, mask: ByteArray): ByteArray {
        if (mask.size != 4) return payload.copyOf()
        val out = ByteArray(payload.size)
        for (i in payload.indices) {
            out[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
        }
        return out
    }

    /** Build one masked client frame. */
    fun encodeClient(opcode: Int, payload: ByteArray, maskKey: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(payload.size + 14)
        out.write(0x80 or (opcode and 0x0F))
        val len = payload.size
        when {
            len <= 125 -> out.write(0x80 or len)
            len <= 0xFFFF -> {
                out.write(0x80 or 126)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x80 or 127)
                var v = len.toLong()
                val bytes = ByteArray(8)
                for (i in 7 downTo 0) { bytes[i] = (v and 0xFF).toByte(); v = v shr 8 }
                out.write(bytes)
            }
        }
        out.write(maskKey, 0, 4)
        out.write(mask(payload, maskKey))
        return out.toByteArray()
    }

    /** Decode one server frame starting at [offset]. Returns null when more bytes are needed. */
    fun decodeServer(buf: ByteArray, offset: Int = 0): Decoded? {
        if (offset < 0 || offset + 2 > buf.size) return null
        val b0 = buf[offset].toInt() and 0xFF
        val b1 = buf[offset + 1].toInt() and 0xFF
        val fin = (b0 and 0x80) != 0
        val opcode = b0 and 0x0F
        val masked = (b1 and 0x80) != 0
        var len = (b1 and 0x7F).toLong()
        var pos = offset + 2
        if (len == 126L) {
            if (pos + 2 > buf.size) return null
            len = (((buf[pos].toInt() and 0xFF) shl 8) or (buf[pos + 1].toInt() and 0xFF)).toLong()
            pos += 2
        } else if (len == 127L) {
            if (pos + 8 > buf.size) return null
            var v = 0L
            for (i in 0 until 8) v = (v shl 8) or (buf[pos + i].toLong() and 0xFF)
            if (v < 0 || v > (8L * 1024 * 1024)) return null
            len = v
            pos += 8
        }
        val maskKey = if (masked) {
            if (pos + 4 > buf.size) return null
            val m = buf.copyOfRange(pos, pos + 4)
            pos += 4
            m
        } else null
        val size = len.toInt()
        if (pos + size > buf.size) return null
        var payload = buf.copyOfRange(pos, pos + size)
        if (maskKey != null) payload = mask(payload, maskKey)
        return Decoded(Frame(fin, opcode, payload), pos + size - offset)
    }

    /** Close frame payload: 2-byte big-endian status code + UTF-8 reason. */
    fun closePayload(code: Int, reason: String = ""): ByteArray {
        val r = reason.toByteArray(Charsets.UTF_8).let { if (it.size > 120) it.copyOf(120) else it }
        val out = ByteArray(2 + r.size)
        out[0] = ((code shr 8) and 0xFF).toByte()
        out[1] = (code and 0xFF).toByte()
        System.arraycopy(r, 0, out, 2, r.size)
        return out
    }

    /** Parse a close frame payload into (code, reason). */
    fun parseClose(payload: ByteArray): Pair<Int, String> {
        if (payload.size < 2) return 1005 to ""
        val code = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
        val reason = if (payload.size > 2) String(payload, 2, payload.size - 2, Charsets.UTF_8) else ""
        return code to reason
    }
}
