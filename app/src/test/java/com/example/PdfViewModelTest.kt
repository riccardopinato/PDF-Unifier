package com.example

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PdfViewModelTest {
    private class FakeEngine(private val pageCountGate: CompletableDeferred<Int> =
        CompletableDeferred<Int>().apply { complete(3) }) : PdfEngine {
        val gate = CompletableDeferred<Unit>()
        val requests = mutableListOf<PdfRequest>()
        override suspend fun generate(request: PdfRequest): Pair<Uri, String> {
            requests.add(request)
            gate.await()
            return Uri.parse("content://test/result") to "result.pdf"
        }
        override suspend fun pageCount(uri: Uri) = pageCountGate.await()
        override suspend fun extractText(uriOrPath: String): String = throw IOException("Unreadable PDF")
    }
    private class FakeHistory(private val fail: Boolean = false) : PdfHistory {
        val types = mutableListOf<String>()
        override suspend fun load() = emptyList<HistoryItem>()
        override suspend fun add(name: String, uri: String, type: String) {
            if (fail) throw IOException("Database unavailable")
            types.add(type)
        }
        override suspend fun delete(id: Int) {}
        override suspend fun clear() {}
    }
    private fun seed(model: PdfViewModel) {
        model.fileList.add(SelectedPdfItem(uri = Uri.parse("content://test/a"), name = "a.pdf", sizeString = "1 KB"))
        model.fileList.add(SelectedPdfItem(uri = Uri.parse("content://test/b"), name = "b.pdf", sizeString = "1 KB"))
    }

    @Test fun requestKeepsOriginalInputsAndRejectsDoubleStart() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val app = ApplicationProvider.getApplicationContext<Context>()
            val engine = FakeEngine()
            val history = FakeHistory()
            val model = PdfViewModel(app, engine, history)
            seed(model)
            model.performAction(false)
            model.performAction(false)
            model.currentMode.value = AppMode.IMAGE_TO_PDF
            model.fileList.clear()
            runCurrent()
            assertEquals(1, engine.requests.size)
            assertEquals(PdfAction.MERGE, engine.requests.single().action)
            assertEquals(2, engine.requests.single().uris.size)
            engine.gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(listOf("MERGE"), history.types)
            assertFalse(model.isProcessing.value)
            assertNotNull(model.resultUri.value)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun historyFailureKeepsExportAndShareAvailable() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val engine = FakeEngine().apply { gate.complete(Unit) }
            val model = PdfViewModel(ApplicationProvider.getApplicationContext<Context>(), engine, FakeHistory(true))
            seed(model)
            model.performAction(true)
            advanceUntilIdle()
            assertNotNull(model.resultUri.value)
            assertEquals(model.resultUri.value, model.pendingShare.value)
            assertNotNull(model.historyWarning.value)
            assertNull(model.errorMessage.value)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun extractionFailureIsNotShownAsExtractedText() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val model = PdfViewModel(ApplicationProvider.getApplicationContext<Context>(), FakeEngine(), FakeHistory())
            model.extractedTextResult.value = "old sensitive text"
            model.extractText("content://test/broken")
            advanceUntilIdle()
            assertNotNull(model.errorMessage.value)
            assertFalse(model.showExtractedTextSheet.value)
            assertNull(model.extractedTextResult.value)
            assertFalse(model.isProcessing.value)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun splitWaitsForPageCountAndRejectsInvalidText() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val pages = CompletableDeferred<Int>()
            val engine = FakeEngine(pages).apply { gate.complete(Unit) }
            val model = PdfViewModel(ApplicationProvider.getApplicationContext<Context>(), engine, FakeHistory())
            val uri = Uri.parse("content://test/a")
            model.currentMode.value = AppMode.SPLIT_PDF
            model.fileList.add(SelectedPdfItem(uri = uri, name = "a.pdf", sizeString = "1 KB"))
            model.inspectPdfPageCount(uri)
            runCurrent()
            assertEquals(0, model.splitTotalPages.intValue)
            model.performAction(false)
            runCurrent()
            assertTrue(engine.requests.isEmpty())
            assertFalse(model.isProcessing.value)
            pages.complete(3)
            advanceUntilIdle()
            assertEquals(3, model.splitTotalPages.intValue)
            assertEquals("3", model.splitToPageText.value)
            for ((from, to) in listOf("" to "3", "1" to "", "0" to "3", "3" to "2", "1" to "4", "999999999999" to "3")) {
                model.splitFromPageText.value = from
                model.splitToPageText.value = to
                model.performAction(false)
                runCurrent()
                assertTrue(engine.requests.isEmpty())
            }
            model.splitFromPageText.value = "2"
            model.splitToPageText.value = "3"
            model.performAction(false)
            advanceUntilIdle()
            val request = engine.requests.single()
            assertEquals(PdfAction.SPLIT, request.action)
            assertEquals(2, request.fromPage)
            assertEquals(3, request.toPage)
            assertNotNull(model.resultUri.value)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun missingPageCountReportsFailureAndDoesNotSplit() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val engine = FakeEngine(CompletableDeferred<Int>().apply { complete(0) }).apply { gate.complete(Unit) }
            val model = PdfViewModel(ApplicationProvider.getApplicationContext<Context>(), engine, FakeHistory())
            val uri = Uri.parse("content://test/a")
            model.currentMode.value = AppMode.SPLIT_PDF
            model.fileList.add(SelectedPdfItem(uri = uri, name = "a.pdf", sizeString = "1 KB"))
            model.inspectPdfPageCount(uri)
            advanceUntilIdle()
            assertNotNull(model.errorMessage.value)
            assertEquals(0, model.splitTotalPages.intValue)
            model.performAction(true)
            advanceUntilIdle()
            assertTrue(engine.requests.isEmpty())
            assertNull(model.pendingShare.value)
            assertEquals(1, model.fileList.size)
        } finally { Dispatchers.resetMain() }
    }

    @Test fun sameStoreRetainsSelectionAndRunningOperation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val store = ViewModelStore()
        try {
            val app = ApplicationProvider.getApplicationContext<Context>()
            val engine = FakeEngine()
            val factory = object : ViewModelProvider.Factory {
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                    @Suppress("UNCHECKED_CAST")
                    return PdfViewModel(app, engine, FakeHistory()) as T
                }
            }
            val first = ViewModelProvider(store, factory)[PdfViewModel::class.java]
            seed(first)
            first.performAction(false)
            runCurrent()
            val retained = ViewModelProvider(store, factory)[PdfViewModel::class.java]
            assertSame(first, retained)
            assertEquals(2, retained.fileList.size)
            assertTrue(retained.isProcessing.value)
            engine.gate.complete(Unit)
            advanceUntilIdle()
            assertNotNull(retained.resultUri.value)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }
}
