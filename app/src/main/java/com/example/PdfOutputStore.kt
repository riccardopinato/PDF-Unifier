package com.example

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.BaseColumns
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID

/** Verify retained bytes after destination closes, before exposing output. */
internal fun writeVerifiedPdf(
    source: File,
    expectedBytes: Long,
    openOutput: () -> OutputStream,
    openReadback: () -> InputStream,
    checkActive: () -> Unit = {}
) {
    val digest = MessageDigest.getInstance("SHA-256")
    checkActive()
    val copied = openOutput().use { output ->
        DigestInputStream(source.inputStream(), digest).use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                checkActive()
                val count = input.read(buffer)
                checkActive()
                if (count < 0) break
                if (count == 0) throw IOException("PDF source read made no progress")
                if (count.toLong() > expectedBytes - total) throw IOException("PDF source changed during write")
                output.write(buffer, 0, count)
                total += count
            }
            total
        }
    }
    checkActive()
    if (copied != expectedBytes) throw IOException("Incomplete PDF write")
    openReadback().use { actual ->
        PdfCopyIntegrity.verify(actual, expectedBytes, digest.digest()) { checkActive() }
    }
    checkActive()
}

/** After an ambiguous commit, only a positively identified still-pending owned row is eligible. */
private fun ownedPendingRow(context: Context, uri: Uri): Boolean {
    val id = ContentUris.parseId(uri)
    val resolver = context.contentResolver
    val columns = arrayOf(
        BaseColumns._ID,
        MediaStore.MediaColumns.IS_PENDING,
        MediaStore.MediaColumns.OWNER_PACKAGE_NAME
    )
    return resolver.query(uri, columns, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use false
        val idIndex = cursor.getColumnIndexOrThrow(BaseColumns._ID)
        val pendingIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.IS_PENDING)
        val ownerIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
        val matches = !cursor.isNull(idIndex) && cursor.getLong(idIndex) == id &&
            !cursor.isNull(pendingIndex) && cursor.getInt(pendingIndex) == 1 &&
            !cursor.isNull(ownerIndex) && cursor.getString(ownerIndex) == context.packageName
        matches && !cursor.moveToNext()
    } ?: false
}

/** Call from Dispatchers.IO, after closing the generated PDF. */
internal suspend fun publishPdf(context: Context, source: File, fileName: String): Uri {
    val coroutine = currentCoroutineContext()
    coroutine.ensureActive()
    require(fileName.isNotBlank() && fileName == File(fileName).name) {
        "Invalid PDF file name"
    }
    val expectedBytes = source.length()
    if (!source.isFile || expectedBytes <= 0L) {
        throw IOException("The generated PDF is empty or missing")
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
            put(MediaStore.MediaColumns.RELATIVE_PATH,
                "${Environment.DIRECTORY_DOCUMENTS}/PDF_Unifier")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Files.getContentUri("external"), values)
            ?: throw IOException("Unable to create the destination PDF")
        var commitAttempted = false
        try {
            writeVerifiedPdf(source, expectedBytes,
                openOutput = {
                    resolver.openOutputStream(uri, "w")
                        ?: throw IOException("Unable to open the destination PDF")
                },
                openReadback = {
                    resolver.openInputStream(uri)
                        ?: throw IOException("Unable to verify the destination PDF")
                },
                checkActive = { coroutine.ensureActive() })
            // IS_PENDING clear is the commit boundary. Cancellation before it
            // removes only this newly inserted row; after a successful update
            // the verified document remains even if result delivery is cancelled.
            coroutine.ensureActive()
            // Binder/provider failures can occur after the update has committed.
            commitAttempted = true
            val published = resolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
            if (published != 1) throw IOException("Unable to publish the PDF")
            return uri
        } catch (failure: Exception) {
            withContext(NonCancellable) {
                try {
                    val deleted = if (!commitAttempted) {
                        resolver.delete(uri, null, null)
                    } else {
                        // Never delete a public, missing, unreadable or ambiguously
                        // owned row. A conditional delete protects against a race
                        // between this positive query and the actual deletion.
                        if (!ownedPendingRow(context, uri)) {
                            failure.addSuppressed(IOException("Pending PDF ownership/state not confirmed; output retained"))
                            return@withContext
                        }
                        resolver.delete(uri,
                            "${BaseColumns._ID} = ? AND ${MediaStore.MediaColumns.IS_PENDING} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
                            arrayOf(ContentUris.parseId(uri).toString(), "1", context.packageName))
                    }
                    if (deleted != 1) {
                        failure.addSuppressed(IOException("Unable to remove pending PDF"))
                    }
                } catch (cleanupFailure: Exception) {
                    failure.addSuppressed(cleanupFailure)
                }
            }
            throw failure
        }
    }

    // Android 7–9: retain the existing app-specific storage behavior.
    val root = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        ?: throw IOException("Document storage is unavailable")
    val directory = File(root, "PDF_Unifier/${UUID.randomUUID()}")
    if (!directory.mkdirs()) throw IOException("Unable to create the output folder")
    val destination = File(directory, fileName)
    try {
        writeVerifiedPdf(source, expectedBytes, destination::outputStream, destination::inputStream) {
            coroutine.ensureActive()
        }
        coroutine.ensureActive()
        return FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", destination
        )
    } catch (failure: Exception) {
        withContext(NonCancellable) {
            try {
                if (destination.exists() && !destination.delete()) {
                    failure.addSuppressed(IOException("Unable to remove partial PDF"))
                }
                if (directory.exists() && !directory.delete()) {
                    failure.addSuppressed(IOException("Unable to remove output folder"))
                }
            } catch (cleanupFailure: Exception) {
                failure.addSuppressed(cleanupFailure)
            }
        }
        throw failure
    }
}
