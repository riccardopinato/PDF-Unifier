package com.example

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class PdfTextDiffTest {
    @Test fun identicalExtractedTextHasNoChanges() {
        assertTrue(compareExtractedPdfText("one\r\ntwo", "one\ntwo").isEmpty())
    }

    @Test fun replacementUsesOriginalAndRevisedLineNumbers() {
        assertEquals(listOf(
            PdfDiffLine(PdfDiffKind.REMOVED, 2, "old"),
            PdfDiffLine(PdfDiffKind.ADDED, 2, "new")
        ), compareExtractedPdfText("one\nold\nlast", "one\nnew\nlast"))
    }

    @Test fun insertionDoesNotReshuffleUnchangedLines() {
        assertEquals(listOf(PdfDiffLine(PdfDiffKind.ADDED, 2, "inserted")),
            compareExtractedPdfText("repeat\nrepeat", "repeat\ninserted\nrepeat"))
    }

    @Test fun scannedOrBlankTextIsNotTreatedAsIdentical() {
        try {
            compareExtractedPdfText(" ", "\n")
            fail("Expected no-text failure")
        } catch (_: PdfCompareNoText) {}
    }

    @Test fun oversizedLineAndCharacterInputsFailWithoutTruncation() {
        for (tooLarge in listOf(
            (1..PDF_COMPARE_MAX_LINES + 1).joinToString("\n"),
            "x".repeat(MAX_EXTRACTED_TEXT_CHARS + 1)
        )) {
            try {
                compareExtractedPdfText("before", tooLarge)
                fail("Expected bounded comparison failure")
            } catch (_: PdfCompareTooManyLines) {}
        }
    }

    @Test fun cancellationDuringMatrixConstructionDoesNotReturnPartialResult() {
        var calls = 0
        try {
            compareExtractedPdfText("a\nb\nc", "a\nd\nc") {
                if (++calls == 3) throw CancellationException()
            }
            fail("Expected cancellation")
        } catch (_: CancellationException) {}
        assertEquals(3, calls)
    }
}
