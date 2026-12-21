package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal fun pdfCopyName(name: String): String {
    val clean = name.replace(Regex("[\\\\/\\p{Cntrl}]"), "_").trim().take(100)
    val base = if (clean.endsWith(".pdf", ignoreCase = true)) clean.dropLast(4) else clean
    return (base.ifBlank { "Document" }) + ".pdf"
}

/** Destination must come from ACTION_CREATE_DOCUMENT, never from an arbitrary existing URI. */
internal suspend fun savePdfCopy(context: Context, source: Uri, destination: Uri, name: String): String =
    withContext(Dispatchers.IO) {
        require(source != destination) { "Source and destination must differ" }
        var staged: File? = null
        try {
            writeNewPdfCopy(context, destination, name) {
                stagePdf(context, source).also { staged = it }
            }
        } finally { staged?.delete() }
    }

/** Copies the measured bytes, not a fresh provider read or a second compression pass. */
internal suspend fun savePreparedPdfCopy(
    context: Context, prepared: PreparedPdfSendCopy, destination: Uri, name: String,
): String = withContext(Dispatchers.IO) {
    // Must stay outside failure cleanup: never delete the original.
    require(prepared.original != destination) { "Source and destination must differ" }
    writeNewPdfCopy(context, destination, name) {
        val file = prepared.file
        if (!prepared.preview.fits || file == null || !file.isFile ||
            file.length() != prepared.preview.report.afterBytes) {
            throw IOException(context.getString(R.string.pdf_save_failed))
        }
        file
    }
}

private suspend fun writeNewPdfCopy(
    context: Context, destination: Uri, name: String, stage: suspend () -> File,
): String {
    val resolver = context.contentResolver
    try {
        // Resolve/stage the input before opening the new destination for writing.
        val source = stage()
        val expectedBytes = source.length()
        val written = (resolver.openOutputStream(destination, "wt")
            ?: throw IOException(context.getString(R.string.pdf_save_failed))).use { output ->
            source.inputStream().use { input -> copyPdfBytes(input, output) }
        }
        if (written != expectedBytes) throw IOException(context.getString(R.string.pdf_save_failed))
        try {
            resolver.takePersistableUriPermission(destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (_: SecurityException) { /* Provider may grant session-only access. */ }
        var actualName = pdfCopyName(name)
        try {
            resolver.query(destination, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) actualName = it.getString(0)
            }
        } catch (_: Exception) { /* Display name is optional; the copy is already complete. */ }
        return actualName
    } catch (failure: Exception) {
        // Only a newly created output is eligible for this cleanup.
        withContext(NonCancellable + Dispatchers.IO) {
            try { DocumentsContract.deleteDocument(resolver, destination) }
            catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
        }
        throw failure
    }
}
