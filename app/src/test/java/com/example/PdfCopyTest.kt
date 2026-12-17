package com.example

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class PdfCopyTest {
    @Test fun keepsEverySourceByte() = runTest {
        val bytes = ByteArray(200000) { (it % 251).toByte() }
        val output = ByteArrayOutputStream()
        assertEquals(bytes.size.toLong(), copyPdfBytes(ByteArrayInputStream(bytes), output))
        assertArrayEquals(bytes, output.toByteArray())
    }
    @Test fun rejectsAnEmptySource() = runTest {
        try {
            copyPdfBytes(ByteArrayInputStream(byteArrayOf()), ByteArrayOutputStream())
            fail("An empty source must fail")
        } catch (_: IOException) { }
    }
    @Test fun acceptsExactStreamingLimitAndRejectsFirstByteBeyondIt() = runTest {
        fun source(size: Long) = object : InputStream() {
            private var remaining = size
            override fun read(): Int = error("The copier must use bounded bulk reads")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                assertTrue(len <= 64 * 1024)
                if (remaining == 0L) return -1
                val count = minOf(remaining, len.toLong()).toInt()
                remaining -= count
                return count
            }
        }
        var written = 0L
        val sink = object : OutputStream() {
            override fun write(b: Int) = error("The copier must write chunks")
            override fun write(b: ByteArray, off: Int, len: Int) { written += len }
        }
        assertEquals(MAX_PDF_BYTES, copyPdfBytes(source(MAX_PDF_BYTES), sink))
        assertEquals(MAX_PDF_BYTES, written)
        written = 0
        try {
            copyPdfBytes(source(MAX_PDF_BYTES + 1), sink)
            fail("Expected the first extra byte to be refused")
        } catch (_: IOException) {
            assertEquals(MAX_PDF_BYTES, written)
        }
    }

    @Test fun normalizesPdfNames() {
        assertEquals("Document.pdf", pdfCopyName(" "))
        assertEquals("scan.pdf", pdfCopyName("scan.PDF"))
        assertEquals("a_b.pdf", pdfCopyName("a/b"))
        assertEquals("a_b.pdf", pdfCopyName("a\\b"))
    }
}
