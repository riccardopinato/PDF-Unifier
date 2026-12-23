package com.example

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class PdfBoundedTextWriterTest {
    @Test fun exactLimitAcceptedAndExtraWriteRejectedWithoutPartialAppend() {
        val writer = PdfBoundedTextWriter { }
        val expected = "x".repeat(MAX_EXTRACTED_TEXT_CHARS - 1) + "!"
        writer.write(expected.substring(0, expected.length - 1))
        writer.write(charArrayOf('!'), 0, 1)
        assertEquals(expected, writer.result())
        try { writer.write("z\uD83D\uDE00"); fail("Expected a limit error") }
        catch (_: PdfTextExtractionLimit) { }
        assertEquals(expected, writer.result())
    }

    @Test fun cancellationObservedBeforeAppend() {
        var cancelled = false
        val writer = PdfBoundedTextWriter { if (cancelled) throw CancellationException("fixture") }
        writer.write("before")
        cancelled = true
        try { writer.write("late"); fail("Cancellation must propagate") }
        catch (_: CancellationException) { }
        cancelled = false
        assertEquals("before", writer.result())
    }
}
