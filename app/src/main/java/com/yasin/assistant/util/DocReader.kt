package com.yasin.assistant.util

import java.io.InputStream
import java.util.zip.Inflater

/**
 * 1.17: bounded document reading for SAF files (text and PDF).
 * Text is streamed with a hard character cap. PDF text is extracted from content streams
 * (plain and FlateDecode); scanned image PDFs or exotic font encodings may yield no text.
 * Reading only: never writes, deletes, overwrites or shares a file.
 */
object DocReader {

    data class TextResult(val text: String, val truncated: Boolean, val bytesRead: Int)

    /** Streams text from an input stream; stops at maxChars. Never loads the whole file. */
    fun readTextBounded(input: InputStream, maxChars: Int = 120_000): TextResult {
        val sb = StringBuilder()
        val buf = CharArray(4096)
        val reader = input.bufferedReader(Charsets.UTF_8)
        var truncated = false
        var chars = 0
        try {
            while (sb.length < maxChars) {
                val n = reader.read(buf, 0, minOf(buf.size, maxChars - sb.length + 1))
                if (n <= 0) break
                if (sb.length + n > maxChars) {
                    sb.append(buf, 0, maxChars - sb.length)
                    truncated = true
                    break
                }
                sb.append(buf, 0, n)
                chars += n
            }
        } finally {
            try { reader.close() } catch (e: Exception) {}
        }
        return TextResult(sb.toString(), truncated, chars)
    }

    /** True when a picked file name looks like a text file. */
    fun isTextName(name: String): Boolean {
        val n = name.lowercase()
        return n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".csv") || n.endsWith(".json") ||
            n.endsWith(".log") || n.endsWith(".xml") || n.endsWith(".html") || n.endsWith(".htm") ||
            n.endsWith(".ini") || n.endsWith(".kt") || n.endsWith(".java") || n.endsWith(".py") || n.endsWith(".js")
    }

    fun isPdfName(name: String): Boolean = name.lowercase().endsWith(".pdf")

    /** Filename search for a folder listing. Case-insensitive, empty query returns all (bounded). */
    fun filterNames(names: List<String>, query: String, max: Int = 100): List<String> {
        val q = query.trim().lowercase()
        val out = ArrayList<String>()
        for (n in names) {
            if (out.size >= max) break
            if (q.isEmpty() || n.lowercase().contains(q)) out.add(n)
        }
        return out
    }
}

/** Small PDF text extractor: FlateDecode streams + Tj/TJ/'/\" text operators. */
object PdfText {

    fun extract(bytes: ByteArray, maxChars: Int = 60_000): String {
        val text = StringBuilder()
        val s = String(bytes, Charsets.ISO_8859_1)
        var i = 0
        while (i < s.length && text.length < maxChars) {
            val st = s.indexOf("stream", i)
            if (st < 0) break
            var p = st + 6
            if (p < s.length && s[p] == '\r') p++
            if (p < s.length && s[p] == '\n') p++
            val en = s.indexOf("endstream", p)
            if (en < 0) break
            if (en > p) {
                val dict = s.substring(maxOf(0, st - 500), st)
                val skip = dict.contains("/Image") || dict.contains("/FontFile") || dict.contains("/Length1")
                if (!skip) {
                    val raw = bytes.copyOfRange(p, en)
                    val data = if (dict.contains("FlateDecode")) inflate(raw) else raw
                    if (data != null && data.isNotEmpty()) {
                        val content = String(data, Charsets.ISO_8859_1)
                        if (content.contains("BT") && (content.contains("Tj") || content.contains("TJ") || content.contains("'"))) {
                            extractFromContent(content, text, maxChars)
                        }
                    }
                }
            }
            i = en + 9
        }
        return text.toString().replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    /** Extracts plain text from a decoded PDF content stream. Pure function, unit tested. */
    fun extractFromContent(content: String, out: StringBuilder, maxChars: Int) {
        var i = 0
        val n = content.length
        var inText = false
        val pending = StringBuilder()
        fun flush() {
            if (pending.isNotEmpty()) {
                if (out.isNotEmpty() && out.last() != '\n' && out.last() != ' ') out.append(' ')
                out.append(pending)
                pending.setLength(0)
                if (out.length > maxChars) out.setLength(maxChars)
            }
        }
        while (i < n && out.length < maxChars) {
            val c = content[i]
            when {
                c == '(' -> {
                    val sb = StringBuilder()
                    i = readLiteral(content, i + 1, sb)
                    if (inText && sb.isNotEmpty()) {
                        if (pending.isNotEmpty() && pending.last() != ' ') pending.append(' ')
                        pending.append(sb)
                    }
                    continue
                }
                c == '<' && (i + 1 >= n || content[i + 1] != '<') -> {
                    val end = content.indexOf('>', i + 1)
                    if (end < 0) { i++; continue }
                    val hex = content.substring(i + 1, end).filter { it.isLetterOrDigit() }
                    if (inText) {
                        if (pending.isNotEmpty() && pending.last() != ' ') pending.append(' ')
                        pending.append(decodeHex(hex))
                    }
                    i = end + 1
                    continue
                }
                c == 'B' && content.startsWith("BT", i) && (i == 0 || !content[i - 1].isLetter()) && (i + 2 >= n || !content[i + 2].isLetter()) -> {
                    inText = true; pending.setLength(0); i += 2; continue
                }
                c == 'E' && content.startsWith("ET", i) && (i == 0 || !content[i - 1].isLetter()) && (i + 2 >= n || !content[i + 2].isLetter()) -> {
                    flush(); out.append('\n'); inText = false; i += 2; continue
                }
                c.isLetter() -> {
                    var j = i
                    while (j < n && (content[j].isLetter() || content[j] == '*' || content[j] == '\'' || content[j] == '"')) j++
                    val op = content.substring(i, j)
                    if (inText) {
                        when (op) {
                            "Tj", "TJ", "'", "\"" -> flush()
                            "Td", "TD", "T*" -> { flush(); if (out.isNotEmpty() && out.last() != '\n') out.append(' ') }
                        }
                    }
                    i = j
                    continue
                }
                else -> { i++; continue }
            }
            i++
        }
        flush()
    }

    /** Reads a PDF literal string starting after '(' and returns the index after ')'. */
    private fun readLiteral(s: String, start: Int, out: StringBuilder): Int {
        var i = start
        var depth = 0
        val bytes = ArrayList<Byte>()
        while (i < s.length) {
            val ch = s[i]
            when (ch) {
                '\\' -> {
                    if (i + 1 < s.length) {
                        val e = s[i + 1]
                        when (e) {
                            'n' -> { bytes.add('\n'.code.toByte()); i += 2 }
                            'r' -> { bytes.add('\r'.code.toByte()); i += 2 }
                            't' -> { bytes.add('\t'.code.toByte()); i += 2 }
                            'b' -> { bytes.add(8); i += 2 }
                            'f' -> { bytes.add(12); i += 2 }
                            '(', ')', '\\' -> { bytes.add(e.code.toByte()); i += 2 }
                            '\r', '\n' -> { i += 2; if (e == '\r' && i < s.length && s[i] == '\n') i++ }
                            in '0'..'7' -> {
                                var v = 0; var k = 0
                                while (k < 3 && i + 1 + k < s.length && s[i + 1 + k] in '0'..'7') {
                                    v = v * 8 + (s[i + 1 + k] - '0'); k++
                                }
                                bytes.add((v and 0xFF).toByte()); i += 1 + k
                            }
                            else -> { bytes.add(e.code.toByte()); i += 2 }
                        }
                    } else i++
                }
                '(' -> { depth++; bytes.add('('.code.toByte()); i++ }
                ')' -> {
                    if (depth == 0) { i++; break }
                    depth--; bytes.add(')'.code.toByte()); i++
                }
                else -> { bytes.add(ch.code.toByte()); i++ }
            }
        }
        out.append(decodePdfBytes(bytes.toByteArray()))
        return i
    }

    private fun decodePdfBytes(b: ByteArray): String {
        if (b.size >= 2 && b[0].toInt() and 0xFF == 0xFE && b[1].toInt() and 0xFF == 0xFF) {
            return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        }
        // UTF-8 when valid, else Latin-1
        return try {
            val dec = Charsets.UTF_8.newDecoder()
            dec.decode(java.nio.ByteBuffer.wrap(b)).toString()
        } catch (e: Exception) {
            String(b, Charsets.ISO_8859_1)
        }
    }

    private fun decodeHex(hex: String): String {
        val clean = if (hex.length % 2 == 1) hex + "0" else hex
        val b = ByteArray(clean.length / 2)
        for (i in b.indices) {
            b[i] = ((Character.digit(clean[i * 2], 16) shl 4) or Character.digit(clean[i * 2 + 1], 16)).toByte()
        }
        return decodePdfBytes(b)
    }

    private fun inflate(raw: ByteArray): ByteArray? {
        val inf = Inflater()
        return try {
            inf.setInput(raw)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (!inf.finished() && total < 8_000_000) {
                val n = inf.inflate(buf)
                if (n == 0) {
                    if (inf.needsInput() || inf.needsDictionary()) break
                    continue
                }
                out.write(buf, 0, n)
                total += n
            }
            out.toByteArray()
        } catch (e: Exception) {
            null
        } finally {
            inf.end()
        }
    }
}

/** Offline fallback summary (first informative lines/sentences) when the AI is not available. */
object DocSummary {

    fun extractive(text: String, maxChars: Int = 700): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return ""
        val parts = clean.split(Regex("(?<=[।.!?])\\s+")).map { it.trim() }.filter { it.length >= 8 }
        val sb = StringBuilder()
        for (p in parts) {
            if (sb.length + p.length > maxChars && sb.isNotEmpty()) break
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(p)
            if (sb.length >= maxChars / 2) break
        }
        if (sb.isEmpty()) return clean.take(maxChars)
        return sb.toString().take(maxChars).trim()
    }
}
