package com.example

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class PdfApproximateTextTest {
    @Test fun onlyBoundedSingleLatinWordsAreEligible() {
        assertTrue(canSearchPdfTypos("  Padova "))
        for (invalid in listOf("", "a", "cat", "two words", "caffè", "12pdf", "x".repeat(25))) {
            assertFalse(invalid, canSearchPdfTypos(invalid))
        }
    }

    @Test fun exactlyOneInsertionDeletionSubstitutionOrTransposition() {
        assertEquals(4, PdfApproximateMatcher("padova").count("PADOVA Padov Padoova Padoba Padoav Padoux"))
    }

    @Test fun wholeTokenBoundariesPreserveUnsupportedWordsAndRejectFalseMatches() {
        assertEquals(2, PdfApproximateMatcher("padova").count(
            "padoba, Padoav. padobax extraPadoba 1padoba padoba2 padoba_test padoba’s padobà padoba\u0301 padobaЖ"
        ))
    }

    @Test fun documentBudgetIsSharedAndTooLargeFailsRatherThanReturningTruncatedHits() {
        val matcher = PdfApproximateMatcher("padova")
        assertEquals(0, matcher.count(" ".repeat(PDF_APPROXIMATE_CHAR_LIMIT - 6)))
        assertEquals(1, matcher.count("padoba"))
        try {
            matcher.count("x")
            fail("Expected explicit search budget failure")
        } catch (_: PdfApproximateSearchLimit) {}
    }

    @Test fun cancellationDuringLongTokenDoesNotReturnPartialResult() {
        var checks = 0
        val matcher = PdfApproximateMatcher("padova") {
            if (++checks > 4) throw CancellationException()
        }
        try {
            matcher.count("padoba " + "x".repeat(10_000))
            fail("Expected cancellation")
        } catch (_: CancellationException) {}
    }
}
