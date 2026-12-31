package com.yasin.assistant.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

/** 1.17: bounded SAF text/PDF reading, filename search, fallback summary. */
class DocReaderTest {

    @Test
    fun textReadIsBounded() {
        val big = "a".repeat(50_000)
        val r = DocReader.readTextBounded(ByteArrayInputStream(big.toByteArray()), 1000)
        assertEquals(1000, r.text.length)
        assertTrue(r.truncated)
        val small = DocReader.readTextBounded(ByteArrayInputStream("hello world".toByteArray()), 1000)
        assertEquals("hello world", small.text)
        assertFalse(small.truncated)
    }

    @Test
    fun filenameFilterWorks() {
        val names = listOf("invoice_2026.pdf", "notes.txt", "Client Invoice.pdf", "photo.jpg")
        assertEquals(listOf("invoice_2026.pdf", "Client Invoice.pdf"), DocReader.filterNames(names, "invoice"))
        assertEquals(listOf("notes.txt"), DocReader.filterNames(names, "TXT"))
        assertEquals(4, DocReader.filterNames(names, "").size)
        assertEquals(2, DocReader.filterNames(names, "", 2).size)
        assertTrue(DocReader.isPdfName("A.PDF"))
        assertTrue(DocReader.isTextName("readme.md"))
        assertFalse(DocReader.isTextName("video.mp4"))
    }

    @Test
    fun plainPdfTextExtracted() {
        val content = "BT /F1 12 Tf 72 720 Td (Hello AETHER) Tj T* (Second line) Tj ET"
        val pdf = "%PDF-1.4\n4 0 obj\n<< /Length 60 >>\nstream\n$content\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1)
        val text = PdfText.extract(pdf)
        assertTrue(text.contains("Hello AETHER"))
        assertTrue(text.contains("Second line"))
    }

    @Test
    fun flatePdfTextExtractedWithHexAndEscapes() {
        val content = "BT 72 720 Td [(Flate) -10 (Text)] TJ T* <48656C6C6F> Tj (Escaped \\(paren\\) \\101) Tj ET"
        val deflater = Deflater()
        deflater.setInput(content.toByteArray(Charsets.ISO_8859_1))
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        val header = "%PDF-1.5\n5 0 obj\n<< /Filter /FlateDecode /Length ${out.size()} >>\nstream\n".toByteArray(Charsets.ISO_8859_1)
        val footer = "\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1)
        val pdf = header + out.toByteArray() + footer
        val text = PdfText.extract(pdf)
        assertTrue(text.contains("Flate Text"))
        assertTrue(text.contains("Hello"))
        assertTrue(text.contains("Escaped (paren) A"))
    }

    @Test
    fun imageStreamsAreSkipped() {
        val pdf = "%PDF-1.4\n3 0 obj\n<< /Type /XObject /Subtype /Image >>\nstream\nBT (not text) Tj ET\nendstream\nendobj".toByteArray(Charsets.ISO_8859_1)
        assertEquals("", PdfText.extract(pdf))
    }

    @Test
    fun extractiveSummaryIsShort() {
        val text = "AETHER is a private assistant. It runs on the phone and keeps notes. " + "More text here. ".repeat(100)
        val s = DocSummary.extractive(text, 200)
        assertTrue(s.length <= 200)
        assertTrue(s.startsWith("AETHER is a private assistant"))
    }
}
