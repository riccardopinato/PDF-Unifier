package com.example

import android.net.Uri
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfComparisonControllerTest {
    private val original = Uri.parse("content://fixture/original")
    private val revised = Uri.parse("content://fixture/revised")

    @Test fun comparesSequentiallyAndRejectsDuplicateStart() = runTest {
        val calls = mutableListOf<Uri>()
        val controller = PdfComparisonController(this, StandardTestDispatcher(testScheduler)) {
            calls.add(it)
            delay(10)
            if (it == original) "old" else "new"
        }
        controller.start(original, revised)
        controller.start(original, revised)
        advanceUntilIdle()
        assertEquals(listOf(original, revised), calls)
        val result = controller.state as PdfComparisonState.Result
        assertEquals(listOf(
            PdfDiffLine(PdfDiffKind.REMOVED, 1, "old"),
            PdfDiffLine(PdfDiffKind.ADDED, 1, "new")
        ), result.lines)
        controller.dismiss()
        assertTrue(controller.canStart)
    }

    @Test fun secondDocumentRestrictionCannotExposePartialResult() = runTest {
        val controller = PdfComparisonController(this, StandardTestDispatcher(testScheduler)) {
            if (it == original) "private original" else throw PdfTextExtractionRestricted()
        }
        controller.start(original, revised)
        advanceUntilIdle()
        assertEquals(PdfComparisonState.Failed(R.string.pdf_extract_restricted), controller.state)
    }

    @Test fun sameUriNeverExtracted() = runTest {
        val controller = PdfComparisonController(this, StandardTestDispatcher(testScheduler)) {
            fail("Same URI must not be read")
            ""
        }
        controller.start(original, original)
        assertEquals(PdfComparisonState.Failed(R.string.compare_same_document), controller.state)
    }

    @Test fun dismissCancelsAndPreventsOverlapEvenWhenProviderReturnsLate() = runTest {
        var calls = 0
        val controller = PdfComparisonController(this, StandardTestDispatcher(testScheduler)) {
            calls++
            withContext(NonCancellable) { delay(100) }
            "late"
        }
        controller.start(original, revised)
        runCurrent()
        controller.dismiss()
        assertEquals(PdfComparisonState.Hidden, controller.state)
        assertFalse(controller.canStart)
        controller.start(original, revised)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertEquals(PdfComparisonState.Hidden, controller.state)
        assertTrue(controller.canStart)
    }
}
