package com.example

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfOutputVerificationTest {
    @get:Rule val folder = TemporaryFolder()
    private val bytes = ByteArray(150_000) { (it % 253).toByte() }

    @Test fun verifiesBytesAfterClosingOutput() {
        val source = folder.newFile().apply { writeBytes(bytes) }
        val destination = folder.newFile()
        var closed = false
        writeVerifiedPdf(source, source.length(), {
            object : java.io.FilterOutputStream(destination.outputStream()) {
                override fun close() { super.close(); closed = true }
            }
        }, {
            assertTrue(closed)
            destination.inputStream()
        })
        assertArrayEquals(bytes, destination.readBytes())
        assertArrayEquals(bytes, source.readBytes())
    }

    @Test fun rejectsSilentTailLossEvenWhenWriteDoesNotThrow() {
        val source = folder.newFile().apply { writeBytes(bytes) }
        val output = ByteArrayOutputStream()
        val sink = object : OutputStream() {
            override fun write(b: Int) { if (output.size() < bytes.size / 2) output.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) {
                output.write(b, off, minOf(len, (bytes.size / 2 - output.size()).coerceAtLeast(0)))
            }
        }
        try {
            writeVerifiedPdf(source, source.length(), { sink }, { ByteArrayInputStream(output.toByteArray()) })
            fail("Silently truncated PDF must not be published")
        } catch (_: PdfCopyIntegrity.Mismatch) { }
        assertEquals(bytes.size / 2, output.size())
        assertArrayEquals(bytes, source.readBytes())
    }

    @Test fun rejectsSameLengthCorruption() {
        val source = folder.newFile().apply { writeBytes(bytes) }
        val output = ByteArrayOutputStream()
        try {
            writeVerifiedPdf(source, source.length(), { output }, {
                val changed = output.toByteArray().apply { this[lastIndex] = 127 }
                assertFalse(changed.contentEquals(bytes))
                ByteArrayInputStream(changed)
            })
            fail("Same-length corruption must not be published")
        } catch (_: PdfCopyIntegrity.Mismatch) { }
        assertArrayEquals(bytes, source.readBytes())
    }

    @Test fun readbackUnavailableFailsRatherThanReportingSuccess() {
        val source = folder.newFile().apply { writeBytes(bytes) }
        val output = ByteArrayOutputStream()
        try {
            writeVerifiedPdf(source, source.length(), { output }, { throw IOException("Readback denied") })
            fail("Cannot claim that an unverifiable PDF was published")
        } catch (failure: IOException) { assertEquals("Readback denied", failure.message) }
        assertArrayEquals(bytes, output.toByteArray())
        assertArrayEquals(bytes, source.readBytes())
    }
}
