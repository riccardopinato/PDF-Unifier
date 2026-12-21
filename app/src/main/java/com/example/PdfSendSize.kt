package com.example

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal val pdfSendSizeOptionsMb = listOf(1, 2, 5, 10, 20, 25)

internal data class PdfSendSizePreview(val limitBytes: Long, val report: CompressionReport) {
    val fits: Boolean get() = report.afterBytes in 1..limitBytes
}

internal data class PreparedPdfSendCopy(
    val original: Uri,
    val preview: PdfSendSizePreview,
    val file: File?,
)

/** Prepare one exact copy in the app cache. No MediaStore write, sharing, or history. */
internal suspend fun preparePdfSendCopy(context: Context, uri: Uri, limitBytes: Long): PreparedPdfSendCopy {
    require(limitBytes in 1..MAX_PDF_BYTES)
    var retained: File? = null
    try {
        return withContext(Dispatchers.IO) {
            val original = stagePdf(context, uri)
            var candidate: File? = null
            try {
                val before = original.length()
                val (output, report) = if (before <= limitBytes) {
                    val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(context.cacheDir)
                    PDDocument.load(original, memory).use {
                        require(it.numberOfPages > 0) { "PDF has no pages" }
                    }
                    original to CompressionReport(before, before, 0, true)
                } else {
                    val compressed = File.createTempFile("pdf_send_copy_", ".pdf", context.cacheDir)
                        .also { candidate = it }
                    compressed to compressPdfOffline(original, compressed)
                }
                val preview = PdfSendSizePreview(limitBytes, report)
                retained = output.takeIf { preview.fits && it.length() == report.afterBytes }
                PreparedPdfSendCopy(uri, preview, retained)
            } finally {
                original.takeIf { it != retained }?.delete()
                candidate?.takeIf { it != retained }?.delete()
            }
        }
    } catch (failure: Throwable) {
        retained?.delete()
        throw failure
    }
}
