package com.example

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

internal const val MAX_PDF_BYTES = 256L * 1024 * 1024

internal suspend fun copyPdfBytes(input: InputStream, output: OutputStream, beforeWrite: (Int) -> Unit = {}): Long {
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        // A provider read can return after the caller cancelled the export.
        currentCoroutineContext().ensureActive()
        if (count < 0) break
        // A broken provider must not spin indefinitely on a zero-byte read.
        if (count == 0) throw IOException("PDF input read made no progress")
        total += count
        if (total > MAX_PDF_BYTES) throw IOException("PDF exceeds 256 MiB")
        beforeWrite(count)
        output.write(buffer, 0, count)
    }
    if (total == 0L) throw IOException("Empty PDF")
    return total
}

internal suspend fun stagePdf(context: Context, uri: Uri, beforeWrite: (Int) -> Unit = {}): File {
    var staged: File? = null
    try {
        return withContext(Dispatchers.IO) {
            val file = File.createTempFile("pdf_stage_", ".pdf", context.cacheDir)
            staged = file
            (context.contentResolver.openInputStream(uri)
                ?: throw IOException(context.getString(R.string.pdf_input_unreadable))).use { input ->
                file.outputStream().use { output -> copyPdfBytes(input, output, beforeWrite) }
            }
            file
        }
    } catch (failure: Throwable) {
        withContext(NonCancellable + Dispatchers.IO) { staged?.delete() }
        throw failure
    }
}

// Best-effort cache budget, not an OS reservation or output-size guarantee.
internal const val PDF_MERGE_CACHE_RESERVE = 32L * 1024 * 1024
private const val PDFBOX_SCRATCH_BLOCK = 16L * 4096
internal class PdfMergeDiskBudget(
    private val freeBytes: () -> Long,
    private val errorMessage: String
) {
    private val initialFree = freeBytes().coerceAtLeast(0)
    private var stagedBytes = 0L
    private fun availableAfterReserve(): Long =
        (freeBytes().coerceAtLeast(0) - PDF_MERGE_CACHE_RESERVE).coerceAtLeast(0)
    private fun fail(): Nothing = throw IOException(errorMessage)

    fun beforeStageWrite(count: Int) {
        require(count >= 0)
        // Bound both actual current free space and aggregate staged bytes even if
        // platform free-space sampling lags behind buffered writes.
        val aggregateRemaining = (initialFree - PDF_MERGE_CACHE_RESERVE - stagedBytes).coerceAtLeast(0)
        if (count.toLong() > minOf(aggregateRemaining, availableAfterReserve())) fail()
        stagedBytes += count.toLong()
    }

    fun checkAdditional(bytes: Long) {
        require(bytes >= 0)
        val available = availableAfterReserve()
        if (available <= 0L || bytes > available) fail()
    }

    fun scratchLimit(sourceCount: Int, compress: Boolean): Long {
        require(sourceCount in 2..100)
        val remaining = minOf(
            (initialFree - PDF_MERGE_CACHE_RESERVE - stagedBytes).coerceAtLeast(0),
            availableAfterReserve()
        )
        // Output size is not inferable from source lengths. This conservative
        // headroom keeps one input-sized output (two if making compression copy).
        val outputHeadroom = stagedBytes * (if (compress) 2L else 1L)
        val partitions = sourceCount + 1L // PDFBox legacy merger divides max storage here.
        val blockPerPartition = ((remaining - outputHeadroom).coerceAtLeast(0) / partitions / PDFBOX_SCRATCH_BLOCK) * PDFBOX_SCRATCH_BLOCK
        if (blockPerPartition < PDFBOX_SCRATCH_BLOCK) fail() // zero would mean unlimited in PDFBox!
        return blockPerPartition * partitions
    }

    fun isLowSpace(failure: IOException): Boolean = availableAfterReserve() <= 0L ||
        generateSequence<Throwable>(failure) { it.cause }.take(16).any {
            it.message?.let { text ->
                text.contains("ENOSPC", ignoreCase = true) ||
                    text.contains("No space left on device", ignoreCase = true) ||
                    text.contains("Maximum allowed scratch file memory exceeded", ignoreCase = true)
            } == true
        }
}
