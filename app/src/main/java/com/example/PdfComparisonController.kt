package com.example

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface PdfComparisonState {
    data object Hidden : PdfComparisonState
    data object Running : PdfComparisonState
    data class Result(val lines: List<PdfDiffLine>) : PdfComparisonState
    data class Failed(val resource: Int) : PdfComparisonState
}

internal class PdfComparisonController(
    private val scope: CoroutineScope,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val extract: suspend (Uri) -> String
) {
    var state by mutableStateOf<PdfComparisonState>(PdfComparisonState.Hidden)
        private set
    private var job: Job? = null
    private var busy by mutableStateOf(false)
    val canStart: Boolean get() = state == PdfComparisonState.Hidden && !busy

    fun start(original: Uri, revised: Uri) {
        if (!canStart) return
        if (original == revised) {
            state = PdfComparisonState.Failed(R.string.compare_same_document)
            return
        }
        state = PdfComparisonState.Running
        busy = true
        job = scope.launch {
            try {
                // Sequential extraction: only one bounded staged PDF exists at a time.
                val before = extract(original)
                currentCoroutineContext().ensureActive()
                val after = extract(revised)
                currentCoroutineContext().ensureActive()
                val lines = withContext(computeDispatcher) {
                    val context = currentCoroutineContext()
                    compareExtractedPdfText(before, after) { context.ensureActive() }
                }
                currentCoroutineContext().ensureActive()
                if (state == PdfComparisonState.Running) state = PdfComparisonState.Result(lines)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (state == PdfComparisonState.Running) {
                    state = PdfComparisonState.Failed(when (failure) {
                        is PdfTextExtractionRestricted -> R.string.pdf_extract_restricted
                        is PdfTextExtractionLimit, is PdfCompareTooManyLines -> R.string.compare_limit
                        is InvalidPasswordException -> R.string.pdf_password_required
                        is SecurityException -> R.string.pdf_access_denied
                        is PdfCompareNoText -> R.string.compare_no_text
                        else -> R.string.compare_failed
                    })
                }
            }
        }.also { running -> running.invokeOnCompletion { busy = false } }
    }

    fun dismiss() {
        state = PdfComparisonState.Hidden
        job?.cancel()
    }
}
