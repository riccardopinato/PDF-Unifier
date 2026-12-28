package com.example

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.BaseColumns
import android.provider.MediaStore
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Implementation
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfSyntheticReleaseQaTest {
    private lateinit var context: Context
    private lateinit var resolver: ShadowContentResolver
    private val source = Uri.parse("content://pdfqa.fixture/document/source")
    private val destination = Uri.parse("content://pdfqa.fixture/document/new")
    private val knownDocument = Uri.parse("content://pdfqa.fixture/document/existing")

    @Before fun init() {
        context = ApplicationProvider.getApplicationContext()
        resolver = shadowOf(context.contentResolver)
        PDFBoxResourceLoader.init(context)
    }

    private fun pdf(pages: Int = 2, password: String? = null, withText: Boolean = false): ByteArray =
        ByteArrayOutputStream().use { output ->
            PDDocument().use { document ->
                repeat(pages) { index ->
                    val page = PDPage(if (index % 2 == 0) PDRectangle.A4 else PDRectangle.LETTER)
                    page.rotation = if (index % 2 == 0) 0 else 90
                    document.addPage(page)
                    if (withText && (index == 0 || index == if (pages >= 3) pages - 2 else pages - 1)) {
                        PDPageContentStream(document, page).use { stream ->
                            stream.beginText()
                            stream.setFont(PDType1Font.HELVETICA, 10f)
                            stream.newLineAtOffset(24f, 600f)
                            stream.showText("Synthetic page ${index + 1}")
                            stream.endText()
                        }
                    }
                }
                if (password != null) {
                    document.protect(StandardProtectionPolicy(password, password, AccessPermission()).apply {
                        encryptionKeyLength = 128
                    })
                }
                document.save(output)
            }
            output.toByteArray()
        }

    private fun fixtureAt(uri: Uri, bytes: ByteArray) {
        resolver.registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
    }

    @Test fun pageCountReadsOneBoundedSnapshotAndPreservesSource() = runBlocking {
        val bytes = pdf(3, withText = true)
        var opened = 0
        var closed = 0
        resolver.registerInputStreamSupplier(source) {
            opened++
            object : ByteArrayInputStream(bytes) {
                override fun close() { closed++; super.close() }
            }
        }
        val before = context.cacheDir.listFiles().orEmpty().toSet()
        assertEquals(3, getPdfPageCount(context, source))
        assertEquals(1, opened)
        assertEquals(1, closed)
        assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
        context.contentResolver.openInputStream(source)!!.use { assertArrayEquals(bytes, it.readBytes()) }
    }

    @Test fun pageCountCancellationClosesProviderAndRemovesPartialSnapshot() = runBlocking {
        val detached = Job()
        var closed = false
        resolver.registerInputStreamSupplier(source) {
            object : InputStream() {
                override fun read(): Int = error("Expected bounded bulk reads")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    detached.cancel()
                    b[off] = 37
                    return 1
                }
                override fun close() { closed = true }
            }
        }
        val before = context.cacheDir.listFiles().orEmpty().toSet()
        try {
            withContext(detached) { getPdfPageCount(context, source) }
            fail("Expected cooperative cancellation")
        } catch (_: CancellationException) { }
        finally { detached.cancel() }
        assertTrue(closed)
        assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
    }

    @Test fun stalledProviderReadFailsInsteadOfLoopingAndLeavesNoSnapshot() = runBlocking {
        var reads = 0
        var closed = false
        resolver.registerInputStreamSupplier(source) {
            object : InputStream() {
                override fun read(): Int = error("Expected bounded bulk reads")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    // A second read would prove that the zero-progress guard
                    // failed, without risking an indefinitely hanging test.
                    check(++reads == 1) { "Unexpected retry after zero progress" }
                    return 0
                }
                override fun close() { closed = true }
            }
        }
        val before = context.cacheDir.listFiles().orEmpty().toSet()
        try {
            getPdfPageCount(context, source)
            fail("Expected no-progress failure")
        } catch (failure: IOException) {
            assertEquals("PDF input read made no progress", failure.message)
        }
        assertEquals(1, reads)
        assertTrue(closed)
        assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
    }

    @Test fun rotateAndProtectRejectProviderNoProgressBeforePublication() = runBlocking {
        for (protect in listOf(false, true)) {
            var reads = 0
            var closed = false
            resolver.registerInputStreamSupplier(source) {
                object : InputStream() {
                    override fun read(): Int = error("Expected bounded bulk reads")
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        check(++reads == 1) { "Unexpected retry after zero progress" }
                        return 0
                    }
                    override fun close() { closed = true }
                }
            }
            val before = context.cacheDir.listFiles().orEmpty().toSet()
            try {
                if (protect) {
                    protectPdfWithPassword(context, source, "test-password") { _, _, _ ->
                        error("Stalled protect must not publish")
                    }
                } else {
                    rotatePdf(context, source, 90) { _, _, _ -> error("Stalled rotate must not publish") }
                }
                fail("Expected no-progress failure")
            } catch (failure: IOException) {
                assertEquals("PDF input read made no progress", failure.message)
            }
            assertEquals(1, reads)
            assertTrue(closed)
            assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
        }
    }

    @Test fun rotateAndProtectCancelProviderReadAndCleanSnapshot() = runBlocking {
        for (protect in listOf(false, true)) {
            val detached = Job()
            var closed = false
            resolver.registerInputStreamSupplier(source) {
                object : InputStream() {
                    override fun read(): Int = error("Expected bounded bulk reads")
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        detached.cancel()
                        b[off] = 37
                        return 1
                    }
                    override fun close() { closed = true }
                }
            }
            val before = context.cacheDir.listFiles().orEmpty().toSet()
            try {
                withContext(detached) {
                    if (protect) {
                        protectPdfWithPassword(context, source, "test-password") { _, _, _ ->
                            error("Cancelled protect must not publish")
                        }
                    } else {
                        rotatePdf(context, source, 90) { _, _, _ -> error("Cancelled rotate must not publish") }
                    }
                }
                fail("Expected cooperative cancellation")
            } catch (_: CancellationException) {
            } finally { detached.cancel() }
            assertTrue(closed)
            assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
        }
    }

    @Test fun boundedRotateAndProtectPreserveDocumentAndUsePrivateTemporaryOutputs() = runBlocking {
        val bytes = pdf(3, withText = true)
        fixtureAt(source, bytes)
        val before = context.cacheDir.listFiles().orEmpty().toSet()
        var publications = 0
        val paths = mutableSetOf<String>()
        val rotated = rotatePdf(context, source, 90) { _, file, name ->
            publications++
            assertTrue(paths.add(file.absolutePath))
            assertTrue(file.name.startsWith("pdf_transform_"))
            assertTrue(name.startsWith("PDF_Ruotato_90deg_"))
            PDDocument.load(file).use { output ->
                assertFalse(output.isEncrypted)
                assertEquals(3, output.numberOfPages)
                assertEquals(listOf(90, 180, 90), output.pages.map { it.rotation })
                assertTrue(extractBoundedPdfText(output) {}.contains("Synthetic page 1"))
            }
            destination
        }
        assertEquals(destination, rotated.first)
        val password = "test-password"
        val protected = protectPdfWithPassword(context, source, password) { _, file, name ->
            publications++
            assertTrue(paths.add(file.absolutePath))
            assertTrue(file.name.startsWith("pdf_transform_"))
            assertTrue(name.startsWith("PDF_Protetto_"))
            try {
                PDDocument.load(file).close()
                fail("Expected password requirement")
            } catch (_: InvalidPasswordException) { }
            PDDocument.load(file, password).use { output ->
                assertTrue(output.isEncrypted)
                assertEquals(3, output.numberOfPages)
                assertEquals(listOf(0, 90, 0), output.pages.map { it.rotation })
                assertTrue(extractBoundedPdfText(output) {}.contains("Synthetic page 1"))
            }
            destination
        }
        assertEquals(destination, protected.first)
        assertEquals(2, publications)
        assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
        context.contentResolver.openInputStream(source)!!.use { assertArrayEquals(bytes, it.readBytes()) }
    }

    @Test fun splitRefusesEmptyPasswordProtectedPdfEvenIfAssemblyIsAllowed() = runBlocking {
        for (canAssemble in listOf(false, true)) {
            val bytes = ByteArrayOutputStream().use { output ->
                PDDocument().use { document ->
                    document.addPage(PDPage())
                    val permissions = AccessPermission().apply { setCanAssembleDocument(canAssemble) }
                    document.protect(StandardProtectionPolicy("synthetic-owner-only", "", permissions).apply {
                        encryptionKeyLength = 128
                    })
                    document.save(output)
                }
                output.toByteArray()
            }
            // These inputs are readable without a password, yet a fresh output would
            // strip their encryption (regardless of the source assembly permission).
            PDDocument.load(bytes).use {
                assertTrue(it.isEncrypted)
                assertEquals(canAssemble, it.currentAccessPermission.canAssembleDocument())
            }
            fixtureAt(source, bytes)
            val before = context.cacheDir.listFiles().orEmpty().toSet()
            for (compress in listOf(false, true)) {
                try {
                    splitPdf(context, source, 1, 1, compress) { _, _, _ ->
                        error("Protected split input must not publish")
                    }
                    fail("Expected protected-input error")
                } catch (failure: IOException) {
                    assertEquals(context.getString(R.string.pdf_split_protected_input), failure.message)
                }
                assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
                context.contentResolver.openInputStream(source)!!.use { assertArrayEquals(bytes, it.readBytes()) }
            }
        }
    }

    @Test fun splitPreservesPageRangeRotationAndTextAndCleansSnapshots() = runBlocking {
        val bytes = pdf(3, withText = true)
        fixtureAt(source, bytes)
        val before = context.cacheDir.listFiles().orEmpty().toSet()
        var publications = 0
        val result = splitPdf(context, source, 2, 3, false) { _, file, name ->
            publications++
            assertTrue(name.endsWith(".pdf"))
            PDDocument.load(file).use { output ->
                assertFalse(output.isEncrypted)
                assertEquals(2, output.numberOfPages)
                assertEquals(90, output.getPage(0).rotation)
                assertEquals(0, output.getPage(1).rotation)
                assertEquals("Synthetic page 2", extractBoundedPdfText(output) {})
            }
            destination
        }
        assertEquals(destination, result.first)
        assertEquals(1, publications)
        assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
        context.contentResolver.openInputStream(source)!!.use { assertArrayEquals(bytes, it.readBytes()) }
    }

    @Test fun cancelledSplitProviderReadDoesNotPublishAndClosesSnapshot() = runBlocking {
        val detached = Job()
        var closed = false
        resolver.registerInputStreamSupplier(source) {
            object : InputStream() {
                override fun read(): Int = error("Expected bounded bulk reads")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    detached.cancel()
                    b[off] = 37
                    return 1
                }
                override fun close() { closed = true }
            }
        }
        val before = context.cacheDir.listFiles().orEmpty().toSet()
        try {
            withContext(detached) {
                splitPdf(context, source, 1, 1, false) { _, _, _ -> error("Cancelled split must not publish") }
            }
            fail("Expected cooperative cancellation")
        } catch (_: CancellationException) { }
        finally { detached.cancel() }
        assertTrue(closed)
        assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
    }

    @Test fun sendSizeAtExactLimitRetainsTheOriginalBytesAndSavesTheSameCopy() = runBlocking {
        val bytes = pdf(withText = true)
        fixtureAt(source, bytes)
        val prepared = preparePdfSendCopy(context, source, bytes.size.toLong())
        try {
            assertTrue(prepared.preview.fits)
            assertTrue(prepared.preview.report.keptOriginal)
            assertEquals(bytes.size.toLong(), prepared.preview.report.afterBytes)
            assertArrayEquals(bytes, checkNotNull(prepared.file).readBytes())
            fixtureAt(source, "source changed after preview".toByteArray())
            val output = ByteArrayOutputStream()
            resolver.registerInputStreamSupplier(destination) { ByteArrayInputStream(output.toByteArray()) }
            resolver.registerOutputStream(destination, output)
            savePreparedPdfCopy(context, prepared, destination, "Ready.pdf")
            assertArrayEquals(bytes, output.toByteArray())
        } finally {
            prepared.file?.delete()
        }
    }

    @Test fun sendSizeAboveTheLimitDoesNotRetainAFile() = runBlocking {
        val bytes = pdf(withText = true)
        fixtureAt(source, bytes)
        val before = context.cacheDir.listFiles().orEmpty().toSet()
        val rejected = preparePdfSendCopy(context, source, bytes.size.toLong() - 1L)
        assertFalse(rejected.preview.fits)
        assertNull(rejected.file)
        assertEquals(bytes.size.toLong(), rejected.preview.report.afterBytes)
        assertEquals(before, context.cacheDir.listFiles().orEmpty().toSet())
    }

    @Test fun sendSizeNeverWritesToTheOriginalUriIfReturnedAsDestination() = runBlocking {
        val bytes = pdf()
        fixtureAt(source, bytes)
        val prepared = preparePdfSendCopy(context, source, bytes.size.toLong())
        val originalOutput = ByteArrayOutputStream()
        resolver.registerOutputStream(source, originalOutput)
        try {
            try {
                savePreparedPdfCopy(context, prepared, source, "Ready.pdf")
                fail("The original URI must be rejected")
            } catch (_: IllegalArgumentException) {
                assertEquals(0, originalOutput.size())
            }
        } finally {
            prepared.file?.delete()
        }
    }

    @Test fun rotatedLongSyntheticPdfCanBeReadAndExtractedInOrder() = runBlocking {
        val pages = 1200
        val bytes = pdf(pages, withText = true)
        fixtureAt(source, bytes)
        val engine = AndroidPdfEngine(context)
        assertEquals(pages, engine.pageCount(source))
        val extracted = engine.extractText(source.toString())
        assertEquals(listOf("1", "1199"), Regex("Synthetic\\s+page\\s+(\\d+)").findAll(extracted).map { it.groupValues[1] }.toList())
        PDDocument.load(bytes).use { assertEquals(90, it.getPage(pages - 1).rotation) }
    }

    @Test fun longExtractionFailsWithoutReturningTruncatedTextAndCleansStaging() = runBlocking {
        val bytes = ByteArrayOutputStream().use { output ->
            PDDocument().use { document ->
                repeat(60) {
                    val page = PDPage(PDRectangle.A4)
                    document.addPage(page)
                    PDPageContentStream(document, page).use { stream ->
                        stream.beginText()
                        stream.setFont(PDType1Font.HELVETICA, 8f)
                        stream.newLineAtOffset(24f, 750f)
                        repeat(20) {
                            stream.showText("x".repeat(60))
                            stream.newLineAtOffset(0f, -12f)
                        }
                        stream.endText()
                    }
                }
                document.save(output)
            }
            output.toByteArray()
        }
        // Negative control: prove this fixture exercises the old unbounded path.
        PDDocument.load(bytes).use {
            assertTrue(com.tom_roush.pdfbox.text.PDFTextStripper().getText(it).length > MAX_EXTRACTED_TEXT_CHARS)
        }
        fixtureAt(source, bytes)
        try {
            AndroidPdfEngine(context).extractText(source.toString())
            fail("A too-large extraction must fail without showing partial text")
        } catch (_: PdfTextExtractionLimit) { }
        assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("pdf_stage_") })
    }

    @Test fun ownerRestrictedExtractionRespectsPermissionWithEmptyUserPassword() = runBlocking {
        val bytes = ByteArrayOutputStream().use { output ->
            PDDocument().use { document ->
                document.addPage(PDPage())
                val permissions = AccessPermission().apply { setCanExtractContent(false) }
                document.protect(StandardProtectionPolicy("synthetic-owner-only", "", permissions).apply {
                    encryptionKeyLength = 128
                })
                document.save(output)
            }
            output.toByteArray()
        }
        PDDocument.load(bytes).use { assertFalse(it.currentAccessPermission.canExtractContent()) }
        fixtureAt(source, bytes)
        try {
            AndroidPdfEngine(context).extractText(source.toString())
            fail("Permission to render is not permission to extract")
        } catch (_: PdfTextExtractionRestricted) { }
        assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("pdf_stage_") })
    }

    @Test fun textExtractionObservesCancellationDuringGlyphProcessing() {
        val bytes = pdf(withText = true)
        PDDocument.load(bytes).use { document ->
            var checks = 0
            try {
                extractBoundedPdfText(document) {
                    if (++checks > 8) throw CancellationException("synthetic cancelled parser callback")
                }
                fail("Expected cooperative interruption during parse")
            } catch (_: CancellationException) { assertTrue(checks > 8) }
        }
    }

    @Test fun malformedPdfDoesNotBecomeAReadableExtractionResult() = runBlocking {
        fixtureAt(source, "%PDF-1.7\ntruncated test fixture; no catalog or trailer".toByteArray())
        try {
            AndroidPdfEngine(context).extractText(source.toString())
            fail("A parser failure must not be handed to the UI as extracted text")
        } catch (_: IOException) {
            assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("temp_extract_") || it.name.startsWith("pdf_stage_") })
        }
    }

    @Test fun passwordProtectionUsesAes128AndPreservesTheSourceDocument() {
        val password = "synthetic-only-password"
        val bytes = pdf(withText = true)
        val input = File.createTempFile("aes-source-", ".pdf", context.cacheDir)
        val output = File.createTempFile("aes-output-", ".pdf", context.cacheDir)
        try {
            input.writeBytes(bytes)
            lockPdf(input, output, password)
            assertArrayEquals(bytes, input.readBytes())
            val encryptedBytes = output.readBytes()
            assertFalse(bytes.contentEquals(encryptedBytes))
            for (invalidPassword in listOf("", "incorrect-fixture-password")) {
                try {
                    PDDocument.load(encryptedBytes, invalidPassword).use { }
                    fail("Password-protected PDF must reject an incorrect password")
                } catch (_: InvalidPasswordException) { }
            }
            PDDocument.load(encryptedBytes, password).use { encrypted ->
                assertTrue(encrypted.isEncrypted)
                val dictionary = checkNotNull(encrypted.encryption)
                assertEquals(4, dictionary.version)
                assertEquals(4, dictionary.revision)
                assertEquals(128, dictionary.length)
                assertEquals(COSName.AESV2, checkNotNull(dictionary.stdCryptFilterDictionary).cryptFilterMethod)
                assertEquals(COSName.STD_CF, dictionary.streamFilterName)
                assertEquals(COSName.STD_CF, dictionary.stringFilterName)
                assertEquals(2, encrypted.numberOfPages)
                assertEquals(0, encrypted.getPage(0).rotation)
                assertEquals(90, encrypted.getPage(1).rotation)
                assertTrue(encrypted.currentAccessPermission.canExtractContent())
                assertEquals(
                    listOf("1", "2"),
                    Regex("Synthetic\\s+page\\s+(\\d+)")
                        .findAll(extractBoundedPdfText(encrypted) {})
                        .map { it.groupValues[1] }.toList()
                )
            }
        } finally {
            input.delete()
            output.delete()
        }
    }

    @Test fun protectedInputPreservesThePasswordErrorInsteadOfDisplayingText() = runBlocking {
        val password = "synthetic-only-password"
        val bytes = pdf(password = password, withText = true)
        fixtureAt(source, bytes)
        try {
            AndroidPdfEngine(context).extractText(source.toString())
            fail("An encrypted input without a password must fail")
        } catch (_: InvalidPasswordException) { }
        PDDocument.load(bytes, password).use {
            assertEquals(2, it.numberOfPages)
            assertTrue(it.isEncrypted)
            // Legacy RC4-128 output must remain readable after correcting new exports.
            assertEquals(2, checkNotNull(it.encryption).version)
            assertEquals(3, checkNotNull(it.encryption).revision)
            assertEquals(128, checkNotNull(it.encryption).length)
            assertEquals(
                listOf("1", "2"),
                Regex("Synthetic\\s+page\\s+(\\d+)")
                    .findAll(extractBoundedPdfText(it) {})
                    .map { match -> match.groupValues[1] }.toList()
            )
        }
    }

    @Test fun cancelledBulkReadDoesNotCommitReturnedBytes() = runBlocking {
        val detached = Job()
        val seen = ByteArrayOutputStream()
        val input = object : InputStream() {
            override fun read(): Int = error("Expected a bounded bulk read")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                detached.cancel()
                b[off] = 17
                return 1
            }
        }
        try {
            withContext(detached) { copyPdfBytes(input, seen) }
            fail("Expected cooperative cancellation")
        } catch (_: CancellationException) {
            assertEquals("No bytes may be written after an observed cancellation", 0, seen.size())
        } finally { detached.cancel() }
    }

    @Test fun successfulSaveCopiesTheEntireSyntheticDocument() = runBlocking {
        val bytes = pdf(withText = true)
        fixtureAt(source, bytes)
        val output = ByteArrayOutputStream()
        resolver.registerInputStreamSupplier(destination) { ByteArrayInputStream(output.toByteArray()) }
        resolver.registerOutputStream(destination, output)
        val provider = DeleteRecorder()
        ShadowContentResolver.registerProviderInternal("pdfqa.fixture", provider)
        assertEquals("provider-name.pdf", savePdfCopy(context, source, destination, "Invoice.PDF"))
        assertArrayEquals(bytes, output.toByteArray())
        assertTrue(provider.deleted.isEmpty())
        assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("pdf_stage_") })
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun silentProviderTailLossIsNotSuccessAndDoesNotDeleteClosedDestination() = runBlocking {
        val bytes = pdf(withText = true)
        fixtureAt(source, bytes)
        val output = ByteArrayOutputStream()
        resolver.registerInputStreamSupplier(destination) { ByteArrayInputStream(output.toByteArray()) }
        resolver.registerOutputStream(destination, object : OutputStream() {
            override fun write(b: Int) { if (output.size() < bytes.size / 2) output.write(b) }
            override fun write(b: ByteArray, off: Int, len: Int) {
                output.write(b, off, minOf(len, (bytes.size / 2 - output.size()).coerceAtLeast(0)))
            }
        })
        PdfCleanupTrackingShadow.deleted.clear()
        try {
            savePdfCopy(context, source, destination, "Copy.pdf")
            fail("Silently truncated document must not be reported as saved")
        } catch (_: PdfCopyIntegrity.Mismatch) { }
        assertEquals(bytes.size / 2, output.size())
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
        context.contentResolver.openInputStream(source)!!.use { assertArrayEquals(bytes, it.readBytes()) }
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun destinationReadbackDeniedDoesNotDeleteClosedCopyOrReportSuccess() = runBlocking {
        val bytes = pdf()
        fixtureAt(source, bytes)
        val output = ByteArrayOutputStream()
        resolver.registerInputStreamSupplier(destination) {
            if (output.size() != 0) throw SecurityException("synthetic readback denial")
            ByteArrayInputStream(byteArrayOf())
        }
        resolver.registerOutputStream(destination, output)
        PdfCleanupTrackingShadow.deleted.clear()
        try {
            savePdfCopy(context, source, destination, "Copy.pdf")
            fail("A copy that cannot be verified must not be reported as saved")
        } catch (_: PdfCopyVerificationUnavailable) { }
        assertArrayEquals(bytes, output.toByteArray())
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun partialExportFailureOnlyRequestsCleanupForTheNewDocument() = runBlocking {
        val bytes = pdf(withText = true)
        fixtureAt(source, bytes)
        fixtureAt(knownDocument, bytes)
        fixtureAt(destination, byteArrayOf())
        val writeFailure = IOException("synthetic disk-full after a partial write")
        val partial = ByteArrayOutputStream()
        resolver.registerOutputStream(destination, object : OutputStream() {
            override fun write(b: Int) = error("Expected a bulk write")
            override fun write(b: ByteArray, off: Int, len: Int) {
                partial.write(b, off, minOf(32, len))
                throw writeFailure
            }
        })
        PdfCleanupTrackingShadow.deleted.clear()
        try {
            savePdfCopy(context, source, destination, "Invoice.PDF")
            fail("Provider failures must not be reported as a successful export")
        } catch (failure: IOException) {
            assertEquals(writeFailure.message, failure.message)
        }
        assertEquals(32, partial.size())
        assertEquals(listOf(destination), PdfCleanupTrackingShadow.deleted.toList())
        val resolver = context.contentResolver
        resolver.openInputStream(knownDocument)!!.use { assertArrayEquals(bytes, it.readBytes()) }
        resolver.openInputStream(source)!!.use { assertArrayEquals(bytes, it.readBytes()) }
        assertFalse(context.cacheDir.listFiles().orEmpty().any { it.name.startsWith("pdf_stage_") })
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun nonemptyDestinationIncludingSourceAliasIsNeverOpenedOrDeleted() = runBlocking {
        val bytes = pdf(withText = true)
        fixtureAt(source, bytes)
        val prepared = preparePdfSendCopy(context, source, bytes.size.toLong())
        try {
            for (target in listOf(destination, knownDocument)) {
                // destination models a distinct provider URI to the original bytes.
                fixtureAt(target, bytes)
                var outputOpens = 0
                resolver.registerOutputStreamSupplier(target) {
                    outputOpens++
                    ByteArrayOutputStream()
                }
                PdfCleanupTrackingShadow.deleted.clear()
                val saves = listOf<suspend () -> String>(
                    { savePdfCopy(context, source, target, "Copy.pdf") },
                    { savePreparedPdfCopy(context, prepared, target, "Copy.pdf") }
                )
                for (save in saves) {
                    try { save(); fail("Occupied provider destination must be refused") }
                    catch (_: IOException) { }
                }
                assertEquals(0, outputOpens)
                assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
                context.contentResolver.openInputStream(target)!!.use { assertArrayEquals(bytes, it.readBytes()) }
            }
            context.contentResolver.openInputStream(source)!!.use { assertArrayEquals(bytes, it.readBytes()) }
        } finally { prepared.file?.delete() }
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun stagingFailureDoesNotOpenOrDeleteAnExistingDestination() = runBlocking {
        fixtureAt(source, byteArrayOf())
        val bytes = pdf()
        fixtureAt(knownDocument, bytes)
        var outputOpens = 0
        resolver.registerOutputStreamSupplier(knownDocument) { outputOpens++; ByteArrayOutputStream() }
        PdfCleanupTrackingShadow.deleted.clear()
        try { savePdfCopy(context, source, knownDocument, "Copy.pdf"); fail("Empty source must fail") }
        catch (_: IOException) { }
        assertEquals(0, outputOpens)
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
        context.contentResolver.openInputStream(knownDocument)!!.use { assertArrayEquals(bytes, it.readBytes()) }
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun unreadableDestinationIsNotOpenedForWritingOrDeleted() = runBlocking {
        fixtureAt(source, pdf())
        resolver.registerInputStreamSupplier(destination) { throw SecurityException("synthetic read denial") }
        var outputOpens = 0
        resolver.registerOutputStreamSupplier(destination) { outputOpens++; ByteArrayOutputStream() }
        PdfCleanupTrackingShadow.deleted.clear()
        try { savePdfCopy(context, source, destination, "Copy.pdf"); fail("Unknown contents must fail") }
        catch (_: SecurityException) { }
        assertEquals(0, outputOpens)
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun ocrTextRefusesOccupiedDestinationIncludingPdfAlias() = runBlocking {
        val replacement = ocrTextUtf8("Synthetic recognized text")
        val originals = listOf(
            source to pdf(withText = true),
            knownDocument to "Existing user text".toByteArray(Charsets.UTF_8)
        )
        for ((target, original) in originals) {
            fixtureAt(target, original)
            var outputOpens = 0
            resolver.registerOutputStreamSupplier(target) {
                outputOpens++
                ByteArrayOutputStream()
            }
            PdfCleanupTrackingShadow.deleted.clear()
            try {
                writeOcrTextDocument(context, target, replacement)
                fail("An occupied provider destination must not be truncated")
            } catch (_: IOException) { }
            assertEquals(0, outputOpens)
            assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
            context.contentResolver.openInputStream(target)!!.use {
                assertArrayEquals(original, it.readBytes())
            }
        }
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun ocrTextRefusesUnreadableDestinationBeforeWriting() = runBlocking {
        resolver.registerInputStreamSupplier(destination) {
            throw SecurityException("synthetic read denial")
        }
        var outputOpens = 0
        resolver.registerOutputStreamSupplier(destination) {
            outputOpens++
            ByteArrayOutputStream()
        }
        PdfCleanupTrackingShadow.deleted.clear()
        try {
            writeOcrTextDocument(context, destination, ocrTextUtf8("Synthetic text"))
            fail("Unknown contents must fail closed")
        } catch (_: SecurityException) { }
        assertEquals(0, outputOpens)
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun ocrTextWritesExactUtf8ToEmptyDestination() = runBlocking {
        val bytes = ocrTextUtf8("Città, qualità\nSeconda riga: € 123")
        val output = ByteArrayOutputStream()
        var outputOpens = 0
        var inputOpens = 0
        resolver.registerInputStreamSupplier(destination) {
            inputOpens++
            // Reopen the current provider bytes: empty at preflight, written at readback.
            ByteArrayInputStream(output.toByteArray())
        }
        resolver.registerOutputStreamSupplier(destination) {
            outputOpens++
            output
        }
        PdfCleanupTrackingShadow.deleted.clear()
        writeOcrTextDocument(context, destination, bytes)
        assertEquals(1, outputOpens)
        assertEquals(2, inputOpens)
        assertArrayEquals(bytes, output.toByteArray())
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun ocrTextCancellationDuringDestinationCheckDoesNotOpenOutput() = runBlocking {
        val detached = Job()
        resolver.registerInputStreamSupplier(destination) {
            object : InputStream() {
                override fun read(): Int {
                    detached.cancel()
                    return -1
                }
            }
        }
        var outputOpens = 0
        resolver.registerOutputStreamSupplier(destination) {
            outputOpens++
            ByteArrayOutputStream()
        }
        PdfCleanupTrackingShadow.deleted.clear()
        try {
            withContext(detached) {
                writeOcrTextDocument(context, destination, ocrTextUtf8("Synthetic text"))
            }
            fail("Cancellation must be observed before opening output")
        } catch (_: CancellationException) {
            assertEquals(0, outputOpens)
            assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
        } finally { detached.cancel() }
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun cancelledOcrChooserDiscardsOnlyItsPrivateSnapshot() = runBlocking {
        val controller = PdfOcrExportController(context, CoroutineScope(coroutineContext))
        val token = controller.prepare("Synthetic text")
        val snapshot = File(context.cacheDir, "ocr_text_exports/$token")
        val original = pdf(withText = true)
        fixtureAt(knownDocument, original)
        var outputOpens = 0
        resolver.registerOutputStreamSupplier(knownDocument) {
            outputOpens++
            ByteArrayOutputStream()
        }
        PdfCleanupTrackingShadow.deleted.clear()
        assertTrue(snapshot.isFile)
        controller.finish(token, null)
        coroutineContext[Job]!!.children.toList().forEach { it.join() }
        assertFalse(controller.busy)
        assertNull(controller.notice)
        assertFalse(snapshot.exists())
        assertEquals(0, outputOpens)
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
        context.contentResolver.openInputStream(knownDocument)!!.use {
            assertArrayEquals(original, it.readBytes())
        }
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun ocrTextWriteFailureDoesNotDeleteExternalDocument() = runBlocking {
        fixtureAt(destination, byteArrayOf())
        var written = 0
        resolver.registerOutputStreamSupplier(destination) {
            object : OutputStream() {
                override fun write(value: Int) {
                    if (written == 1) throw IOException("synthetic partial write")
                    written++
                }
            }
        }
        PdfCleanupTrackingShadow.deleted.clear()
        try {
            writeOcrTextDocument(context, destination, ocrTextUtf8("Synthetic text"))
            fail("A partial provider write must not report success")
        } catch (_: IOException) { }
        assertEquals(1, written)
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun outputOpenFailureDoesNotDeleteTheDestination() = runBlocking {
        fixtureAt(source, pdf())
        fixtureAt(destination, byteArrayOf())
        resolver.registerOutputStreamSupplier(destination) { throw IOException("synthetic output open failure") }
        PdfCleanupTrackingShadow.deleted.clear()
        try { savePdfCopy(context, source, destination, "Copy.pdf"); fail("Open failure must fail") }
        catch (failure: IOException) { assertEquals("synthetic output open failure", failure.message) }
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun outputCloseFailureRequestsCleanupOnlyAfterWriting() = runBlocking {
        val bytes = pdf()
        fixtureAt(source, bytes)
        fixtureAt(destination, byteArrayOf())
        val written = ByteArrayOutputStream()
        resolver.registerOutputStream(destination, object : OutputStream() {
            override fun write(b: Int) = written.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = written.write(b, off, len)
            override fun close() { throw IOException("synthetic close failure") }
        })
        PdfCleanupTrackingShadow.deleted.clear()
        try { savePdfCopy(context, source, destination, "Copy.pdf"); fail("Close failure must fail") }
        catch (failure: IOException) { assertEquals("synthetic close failure", failure.message) }
        assertArrayEquals(bytes, written.toByteArray())
        assertEquals(listOf(destination), PdfCleanupTrackingShadow.deleted.toList())
    }

    @Config(shadows = [PdfCleanupTrackingShadow::class])
    @Test fun metadataCancellationAfterCompleteCopyDoesNotDeleteOutput() = runBlocking {
        val bytes = pdf()
        fixtureAt(source, bytes)
        val output = ByteArrayOutputStream()
        resolver.registerInputStreamSupplier(destination) { ByteArrayInputStream(output.toByteArray()) }
        resolver.registerOutputStream(destination, output)
        ShadowContentResolver.registerProviderInternal("pdfqa.fixture", DeleteRecorder(cancelMetadata = true))
        PdfCleanupTrackingShadow.deleted.clear()
        try { savePdfCopy(context, source, destination, "Copy.pdf"); fail("Cancellation must propagate") }
        catch (_: CancellationException) { }
        assertArrayEquals(bytes, output.toByteArray())
        assertTrue(PdfCleanupTrackingShadow.deleted.isEmpty())
    }

    /** These fixtures exercise the generated output transaction, not PDF syntax. */
    private class PendingMediaRecorder(private val row: Uri, private val onCommit: () -> Unit = {}) : ContentProvider() {
        var inserts = 0
        var commits = 0
        val deleted = mutableListOf<Uri>()
        override fun onCreate() = true
        override fun getType(uri: Uri): String = "application/pdf"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            assertEquals(MediaStore.Files.getContentUri("external"), uri)
            assertEquals(1, requireNotNull(values).getAsInteger(MediaStore.MediaColumns.IS_PENDING).toInt())
            inserts++
            return row
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            assertEquals(row, uri)
            assertEquals(0, requireNotNull(values).getAsInteger(MediaStore.MediaColumns.IS_PENDING).toInt())
            commits++
            onCommit()
            return 1
        }
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            assertEquals(row, uri)
            deleted.add(uri)
            return 1
        }
    }

    @Test fun cancelledGeneratedOutputWriteDoesNotPublishAndDeletesOnlyPendingRow() = runBlocking {
        val bytes = ByteArray(150_000) { (it % 253).toByte() }
        val generated = File.createTempFile("publish_test_", ".pdf", context.cacheDir).apply { writeBytes(bytes) }
        val row = Uri.parse("content://media/external/file/98765")
        val provider = PendingMediaRecorder(row)
        val detached = Job()
        val written = ByteArrayOutputStream()
        var closed = false
        var readbackOpened = false
        ShadowContentResolver.registerProviderInternal("media", provider)
        resolver.registerOutputStream(row, object : OutputStream() {
            override fun write(b: Int) = error("Expected bounded bulk writes")
            override fun write(b: ByteArray, off: Int, len: Int) {
                written.write(b, off, len)
                detached.cancel()
            }
            override fun close() { closed = true }
        })
        resolver.registerInputStreamSupplier(row) {
            readbackOpened = true
            ByteArrayInputStream(written.toByteArray())
        }
        try {
            try {
                withContext(Dispatchers.IO + detached) { publishPdf(context, generated, "Generated.pdf") }
                fail("Cancellation during write must propagate")
            } catch (_: CancellationException) { }
            assertEquals(1, provider.inserts)
            assertEquals(0, provider.commits)
            assertEquals(listOf(row), provider.deleted)
            assertEquals(64 * 1024, written.size())
            assertTrue(closed)
            assertFalse(readbackOpened)
            assertArrayEquals(bytes, generated.readBytes())
        } finally {
            detached.cancel()
            generated.delete()
        }
    }

    @Test fun cancelledGeneratedOutputReadbackDoesNotClearPendingAndClosesStreams() = runBlocking {
        val bytes = ByteArray(150_000) { (it % 251).toByte() }
        val generated = File.createTempFile("publish_test_", ".pdf", context.cacheDir).apply { writeBytes(bytes) }
        val row = Uri.parse("content://media/external/file/98766")
        val provider = PendingMediaRecorder(row)
        val detached = Job()
        val written = ByteArrayOutputStream()
        var outputClosed = false
        var readbackClosed = false
        ShadowContentResolver.registerProviderInternal("media", provider)
        resolver.registerOutputStream(row, object : java.io.FilterOutputStream(written) {
            override fun write(b: ByteArray, off: Int, len: Int) = written.write(b, off, len)
            override fun close() { super.close(); outputClosed = true }
        })
        resolver.registerInputStreamSupplier(row) {
            assertTrue(outputClosed)
            object : ByteArrayInputStream(written.toByteArray()) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val count = super.read(b, off, len)
                    detached.cancel()
                    return count
                }
                override fun close() { readbackClosed = true; super.close() }
            }
        }
        try {
            try {
                withContext(Dispatchers.IO + detached) { publishPdf(context, generated, "Generated.pdf") }
                fail("Cancellation during verification must propagate")
            } catch (_: CancellationException) { }
            assertEquals(1, provider.inserts)
            assertEquals(0, provider.commits)
            assertEquals(listOf(row), provider.deleted)
            assertTrue(outputClosed)
            assertTrue(readbackClosed)
            assertArrayEquals(bytes, written.toByteArray())
            assertArrayEquals(bytes, generated.readBytes())
        } finally {
            detached.cancel()
            generated.delete()
        }
    }

    @Test fun generatedOutputCommitsOnlyAfterVerifiedReadback() = runBlocking {
        val bytes = pdf(3)
        val generated = File.createTempFile("publish_test_", ".pdf", context.cacheDir).apply { writeBytes(bytes) }
        val row = Uri.parse("content://media/external/file/98767")
        val written = ByteArrayOutputStream()
        var readbackClosed = false
        val provider = PendingMediaRecorder(row) { assertTrue(readbackClosed) }
        ShadowContentResolver.registerProviderInternal("media", provider)
        resolver.registerOutputStream(row, written)
        resolver.registerInputStreamSupplier(row) {
            object : ByteArrayInputStream(written.toByteArray()) {
                override fun close() { readbackClosed = true; super.close() }
            }
        }
        try {
            assertEquals(row, withContext(Dispatchers.IO) { publishPdf(context, generated, "Generated.pdf") })
            assertEquals(1, provider.inserts)
            assertEquals(1, provider.commits)
            assertTrue(provider.deleted.isEmpty())
            assertArrayEquals(bytes, written.toByteArray())
            assertArrayEquals(bytes, generated.readBytes())
        } finally { generated.delete() }
    }

    @Test fun cancellationAtSuccessfulPendingCommitPreservesVerifiedDocument() = runBlocking {
        val bytes = pdf(2)
        val generated = File.createTempFile("publish_test_", ".pdf", context.cacheDir).apply { writeBytes(bytes) }
        val row = Uri.parse("content://media/external/file/98768")
        val detached = Job()
        val written = ByteArrayOutputStream()
        val provider = PendingMediaRecorder(row) { detached.cancel() }
        ShadowContentResolver.registerProviderInternal("media", provider)
        resolver.registerOutputStream(row, written)
        resolver.registerInputStreamSupplier(row) { ByteArrayInputStream(written.toByteArray()) }
        try {
            try {
                withContext(Dispatchers.IO + detached) { publishPdf(context, generated, "Generated.pdf") }
                fail("Cancellation must propagate across the caller boundary")
            } catch (_: CancellationException) { }
            assertEquals(1, provider.inserts)
            assertEquals(1, provider.commits)
            assertTrue(provider.deleted.isEmpty())
            assertArrayEquals(bytes, written.toByteArray())
            assertArrayEquals(bytes, generated.readBytes())
        } finally {
            detached.cancel()
            generated.delete()
        }
    }

    /** A provider may mutate its row before the caller observes an update failure. */
    private class AmbiguousMediaRecorder(
        val row: Uri,
        private val ownerPackage: String,
        private val commitBeforeFailure: Boolean = false,
        private val returnZero: Boolean = false,
        private val queryAvailable: Boolean = true,
        private val publishBeforeConditionalDelete: Boolean = false
    ) : ContentProvider() {
        var pending = true
        var queries = 0
        var deleteRequests = 0
        var deletions = 0
        override fun onCreate() = true
        override fun getType(uri: Uri): String = "application/pdf"
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            assertEquals(1, requireNotNull(values).getAsInteger(MediaStore.MediaColumns.IS_PENDING).toInt())
            return row
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            assertEquals(row, uri)
            assertEquals(0, requireNotNull(values).getAsInteger(MediaStore.MediaColumns.IS_PENDING).toInt())
            if (commitBeforeFailure) pending = false
            if (returnZero) return 0
            throw IOException("synthetic ambiguous publication")
        }
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
            assertEquals(row, uri)
            queries++
            if (!queryAvailable) return null
            val columns = arrayOf(BaseColumns._ID, MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME)
            assertEquals(columns.toList(), projection?.toList())
            return MatrixCursor(columns).apply {
                addRow(arrayOf(requireNotNull(row.lastPathSegment).toLong(), if (pending) 1 else 0, ownerPackage))
            }
        }
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            assertEquals(row, uri)
            deleteRequests++
            assertEquals("${BaseColumns._ID} = ? AND ${MediaStore.MediaColumns.IS_PENDING} = ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?", selection)
            assertEquals(listOf(row.lastPathSegment, "1", ownerPackage), selectionArgs?.toList())
            if (publishBeforeConditionalDelete) pending = false
            if (!pending) return 0
            deletions++
            return 1
        }
    }

    private suspend fun ambiguousPublicationFailure(provider: AmbiguousMediaRecorder): IOException {
        val bytes = pdf(2)
        val generated = File.createTempFile("publish_test_", ".pdf", context.cacheDir).apply { writeBytes(bytes) }
        val written = ByteArrayOutputStream()
        ShadowContentResolver.registerProviderInternal("media", provider)
        resolver.registerOutputStream(provider.row, written)
        resolver.registerInputStreamSupplier(provider.row) { ByteArrayInputStream(written.toByteArray()) }
        var original: IOException? = null
        try {
            try {
                withContext(Dispatchers.IO) {
                    try {
                        publishPdf(context, generated, "Generated.pdf")
                    } catch (failure: IOException) {
                        original = failure
                        throw failure
                    }
                }
                throw AssertionError("Ambiguous update must not report success")
            } catch (failure: IOException) {
                assertArrayEquals(bytes, written.toByteArray())
                assertArrayEquals(bytes, generated.readBytes())
                // Coroutines debug stacktrace recovery may copy an IOException
                // across withContext. Its suppressed cleanup evidence stays on
                // the original cause, not the recovered wrapper.
                val recorded = requireNotNull(original)
                assertEquals(recorded.message, failure.message)
                assertTrue(generateSequence<Throwable>(failure) { it.cause }
                    .take(16).any { it === recorded })
                return recorded
            }
        } finally { generated.delete() }
    }

    @Test fun ambiguousCommitThenThrowPreservesAlreadyPublishedVerifiedRow() = runBlocking {
        val provider = AmbiguousMediaRecorder(Uri.parse("content://media/external/file/98769"),
            context.packageName, commitBeforeFailure = true)
        val failure = ambiguousPublicationFailure(provider)
        assertEquals("synthetic ambiguous publication", failure.message)
        assertFalse(provider.pending)
        assertEquals(1, provider.queries)
        assertEquals(0, provider.deleteRequests)
        assertEquals(0, provider.deletions)
        assertTrue(failure.suppressed.any { it.message?.contains("output retained") == true })
    }

    @Test fun ambiguousCommitCountZeroDeletesOnlyPositivelyConfirmedOwnedPendingRow() = runBlocking {
        val provider = AmbiguousMediaRecorder(Uri.parse("content://media/external/file/98770"),
            context.packageName, returnZero = true)
        val failure = ambiguousPublicationFailure(provider)
        assertEquals("Unable to publish the PDF", failure.message)
        assertEquals(1, provider.queries)
        assertEquals(1, provider.deleteRequests)
        assertEquals(1, provider.deletions)
        assertTrue(failure.suppressed.isEmpty())
    }

    @Test fun ambiguousCommitWithUnavailableQueryRetainsRowWithoutDeleteAttempt() = runBlocking {
        val provider = AmbiguousMediaRecorder(Uri.parse("content://media/external/file/98771"),
            context.packageName, queryAvailable = false)
        val failure = ambiguousPublicationFailure(provider)
        assertEquals("synthetic ambiguous publication", failure.message)
        assertEquals(1, provider.queries)
        assertEquals(0, provider.deleteRequests)
        assertEquals(0, provider.deletions)
        assertTrue(failure.suppressed.any { it.message?.contains("output retained") == true })
    }

    @Test fun ambiguousCommitConditionalDeleteCannotRemoveRowPublishedAfterQuery() = runBlocking {
        val provider = AmbiguousMediaRecorder(Uri.parse("content://media/external/file/98772"),
            context.packageName, publishBeforeConditionalDelete = true)
        val failure = ambiguousPublicationFailure(provider)
        assertEquals("synthetic ambiguous publication", failure.message)
        assertFalse(provider.pending)
        assertEquals(1, provider.queries)
        assertEquals(1, provider.deleteRequests)
        assertEquals(0, provider.deletions)
        assertTrue(failure.suppressed.any { it.message?.contains("Unable to remove pending PDF") == true })
    }

    private class DeleteRecorder(private val cancelMetadata: Boolean = false) : ContentProvider() {
        val deleted = mutableListOf<Uri>()
        override fun onCreate() = true
        override fun getType(uri: Uri): String = "application/pdf"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            if (cancelMetadata) throw CancellationException("synthetic metadata cancellation")
            return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { addRow(arrayOf("provider-name.pdf")) }
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        @Suppress("DEPRECATION")
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            if (method == "android:deleteDocument") {
                deleted.add(requireNotNull(extras?.getParcelable<Uri>("uri")))
            }
            return Bundle()
        }
    }
}

/** Verify the framework boundary requested by the app without claiming an OEM provider deletes. */
@Implements(DocumentsContract::class)
class PdfCleanupTrackingShadow {
    companion object {
        val deleted = java.util.concurrent.CopyOnWriteArrayList<Uri>()

        @JvmStatic
        @Implementation
        fun deleteDocument(content: ContentResolver, documentUri: Uri): Boolean {
            deleted.add(documentUri)
            return true
        }
    }
}
