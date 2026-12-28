package com.example

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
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
class PdfSearchControllerTest {
    @Test fun noSearchBeforeReaderSnapshotIsReady() = runTest {
        val calls = mutableListOf<String>()
        val expected = PdfSearchResult(listOf(PdfSearchHit(2, 1)), 3, 3, true)
        val controller = PdfSearchController(this) { query ->
            calls.add(query)
            expected
        }
        controller.edit("  snapshot  ")
        controller.submit()
        advanceUntilIdle()
        assertTrue(calls.isEmpty())
        assertNull(controller.ui.result)
        assertFalse(controller.ui.running)

        controller.bind()
        controller.submit()
        advanceUntilIdle()
        assertEquals(listOf("snapshot"), calls)
        assertEquals(expected, controller.ui.result)
        assertEquals(2, controller.move(1))
    }

    @Test fun cancelledSearchCannotReplaceNewSnapshotQuery() = runTest {
        val calls = mutableListOf<String>()
        val controller = PdfSearchController(this) { query ->
            calls.add(query)
            if (query == "first") withContext(NonCancellable) { delay(100) }
            PdfSearchResult(listOf(PdfSearchHit(if (query == "first") 0 else 2, 1)), 3, 3, true)
        }
        controller.bind()
        controller.edit("first")
        controller.submit()
        runCurrent()
        controller.edit("second")
        controller.submit()
        advanceUntilIdle()
        assertEquals(listOf("first", "second"), calls)
        assertEquals("second", controller.ui.query)
        assertEquals(listOf(PdfSearchHit(2, 1)), controller.ui.result?.hits)
        assertFalse(controller.ui.running)
    }
}
