package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest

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

internal class PdfCopyVerificationUnavailable(cause: Exception) : IOException(cause)

private suspend fun writeNewPdfCopy(
    context: Context, destination: Uri, name: String, stage: suspend () -> File,
): String {
    val resolver = context.contentResolver
    var outputOpened = false
    var writeComplete = false
    try {
        // ACTION_CREATE_DOCUMENT promises a new document, not replacement.
        // Fail closed on a provider that returns occupied or unreadable content.
        val source = stage()
        val expectedBytes = source.length()
        if (expectedBytes <= 0) throw IOException(context.getString(R.string.pdf_save_failed))
        val digest = MessageDigest.getInstance("SHA-256")
        val written = DigestInputStream(source.inputStream(), digest).use { input ->
            (resolver.openInputStream(destination)
                ?: throw IOException(context.getString(R.string.pdf_save_failed))).use { current ->
                if (current.read() != -1) throw IOException(context.getString(R.string.pdf_save_failed))
            }
            currentCoroutineContext().ensureActive()
            // Providers do not guarantee an atomic check-and-open operation.
            val output = resolver.openOutputStream(destination, "wt")
                ?: throw IOException(context.getString(R.string.pdf_save_failed))
            outputOpened = true
            output.use { copyPdfBytes(input, it) }
        }
        if (written != expectedBytes) throw IOException(context.getString(R.string.pdf_save_failed))
        // A provider can accept a stream without actually storing those bytes.
        // Do not remove a closed destination on a verification failure: provider
        // races or delayed visibility make cleanup ownership uncertain.
        writeComplete = true
        val copyContext = currentCoroutineContext()
        try {
            (resolver.openInputStream(destination)
                ?: throw IOException(context.getString(R.string.pdf_save_failed))).use { actual ->
                PdfCopyIntegrity.verify(actual, expectedBytes, digest.digest()) { copyContext.ensureActive() }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (mismatch: PdfCopyIntegrity.Mismatch) { throw mismatch }
        catch (failure: Exception) { throw PdfCopyVerificationUnavailable(failure) }
        try {
            resolver.takePersistableUriPermission(destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Provider may grant session-only access. Copy is already complete. */ }
        var actualName = pdfCopyName(name)
        try {
            resolver.query(destination, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) actualName = it.getString(0)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Display name is optional; the copy is already complete. */ }
        return actualName
    } catch (failure: Exception) {
        // Best-effort cleanup only after observing an empty CreateDocument
        // destination and obtaining its write stream, never on a prewrite
        // failure or after a complete copy. Provider races are not atomic.
        if (outputOpened && !writeComplete) {
            withContext(NonCancellable + Dispatchers.IO) {
                try { DocumentsContract.deleteDocument(resolver, destination) }
                catch (cleanup: Exception) { failure.addSuppressed(cleanup) }
            }
        }
        throw failure
    }
}
