package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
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
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfMergeStagingTest {
    private lateinit var context: Context
    private lateinit var resolver: ShadowContentResolver
    private val first = Uri.parse("content://merge.fixture/document/first")
    private val second = Uri.parse("content://merge.fixture/document/second")
    private val resultUri = Uri.parse("content://merge.fixture/document/output")

    @Before fun init() {
        context = ApplicationProvider.getApplicationContext()
        resolver = shadowOf(context.contentResolver)
        PDFBoxResourceLoader.init(context)
    }

    private fun pdf(label: String, rotation: Int = 0, fieldName: String? = null, isProtected: Boolean = false): ByteArray =
        ByteArrayOutputStream().use { output ->
            PDDocument().use { document ->
                val page = PDPage(PDRectangle.A4).apply { this.rotation = rotation }
                document.addPage(page)
                PDPageContentStream(document, page).use { stream ->
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 10f)
                    stream.newLineAtOffset(24f, 600f)
                    stream.showText(label)
                    stream.endText()
                }
                if (fieldName != null) {
                    val form = PDAcroForm(document)
                    document.documentCatalog.acroForm = form
                    form.defaultResources = PDResources().apply { put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA) }
                    form.defaultAppearance = "/Helv 10 Tf 0 g"
                    val field = PDTextField(form).apply { partialName = fieldName }
                    form.fields.add(field)
                    val widget = field.widgets.single()
                    widget.rectangle = PDRectangle(24f, 500f, 180f, 20f)
                    widget.page = page
                    page.annotations.add(widget)
                    // A fixture of the stored field value, not a visual appearance test.
                    field.cosObject.setString(COSName.V, label)
                }
                if (isProtected) {
                    val permissions = AccessPermission().apply { setCanAssembleDocument(false) }
                    document.protect(StandardProtectionPolicy("synthetic-owner-only", "", permissions).apply {
                        encryptionKeyLength = 128
                    })
                }
                document.save(output)
            }
            output.toByteArray()
        }

    private fun mergeTemps(): Set<String> = context.cacheDir.listFiles().orEmpty()
        .map { it.name }.filter { it.startsWith("pdf_stage_") || it.startsWith("pdf_merge_") || it.startsWith("PDFBox") }.toSet()

    @Test fun boundedExtractionPreservesWholeWordsOnRotatedPages() {
        PDDocument.load(pdf("FIRST", fieldName = "firstField")).use {
            assertEquals("FIRST", extractBoundedPdfText(it) {})
        }
        PDDocument.load(pdf("SECOND", rotation = 90, fieldName = "secondField")).use {
            assertEquals("SECOND", extractBoundedPdfText(it) {})
        }
    }

    @Test fun exclusiveProviderCanMergeInOrderAndKeepFormFields() = runBlocking {
        val a = pdf("FIRST", fieldName = "firstField")
        val b = pdf("SECOND", rotation = 90, fieldName = "secondField")
        // PDFBox's default stripper uses page-rotated coordinates and may split
        // a word into lines when the page is rotated. Check each page using text
        // direction coordinates instead, and verify that the input fixtures
        // themselves satisfy the same exact-content assertion.
        fun pageText(document: PDDocument, page: Int): String =
            PDFTextStripper().apply {
                sortByPosition = true
                startPage = page
                endPage = page
            }.getText(document).trim()
        PDDocument.load(a).use { assertEquals("Fixture first page", "FIRST", pageText(it, 1)) }
        PDDocument.load(b).use { assertEquals("Fixture rotated second page", "SECOND", pageText(it, 1)) }
        val open = AtomicBoolean(false)
        val opens = AtomicInteger()
        val closes = AtomicInteger()
        fun register(uri: Uri, bytes: ByteArray) {
            resolver.registerInputStreamSupplier(uri) {
                if (!open.compareAndSet(false, true)) throw FileNotFoundException("Only one provider reader at a time")
                opens.incrementAndGet()
                object : ByteArrayInputStream(bytes) {
                    private val closed = AtomicBoolean(false)
                    override fun close() {
                        if (closed.compareAndSet(false, true)) {
                            closes.incrementAndGet()
                            open.set(false)
                        }
                        super.close()
                    }
                }
            }
        }
        register(first, a)
        register(second, b)
        // Negative control reproduces the old open-all-before-merge pattern.
        context.contentResolver.openInputStream(first)!!.use {
            try {
                context.contentResolver.openInputStream(second)?.close()
                fail("The old simultaneous open pattern must fail in this provider fixture")
            } catch (_: FileNotFoundException) { }
        }
        val before = mergeTemps()
        var publications = 0
        val result = mergeMultiplePdfs(context, listOf(first, second), false) { _, file, name ->
            publications++
            assertFalse("Provider streams must close before publication", open.get())
            assertTrue("Published file must be PDF", name.endsWith(".pdf"))
            PDDocument.load(file).use { document ->
                assertEquals(2, document.numberOfPages)
                assertEquals(0, document.getPage(0).rotation)
                assertEquals(90, document.getPage(1).rotation)
                assertEquals("First source content must remain on page 1", "FIRST", pageText(document, 1))
                assertEquals("Second source content must remain on rotated page 2", "SECOND", pageText(document, 2))
                val form = requireNotNull(document.documentCatalog.acroForm)
                assertEquals("FIRST", form.getField("firstField").valueAsString)
                assertEquals("SECOND", form.getField("secondField").valueAsString)
            }
            resultUri
        }
        assertEquals(resultUri, result.first)
        assertEquals(1, publications)
        assertEquals(3, opens.get())
        assertEquals(opens.get(), closes.get())
        assertEquals(before, mergeTemps())
    }

    @Test fun sourceReadFailureClosesProviderAndRemovesAllSnapshots() = runBlocking {
        resolver.registerInputStreamSupplier(first) { ByteArrayInputStream(pdf("FIRST")) }
        var closed = false
        resolver.registerInputStreamSupplier(second) {
            object : InputStream() {
                private var started = false
                override fun read(): Int = error("Expected bounded bulk reads")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (started) throw IOException("Synthetic provider read failure")
                    started = true
                    b[off] = 37
                    return 1
                }
                override fun close() { closed = true }
            }
        }
        val before = mergeTemps()
        try {
            mergeMultiplePdfs(context, listOf(first, second), false) { _, _, _ -> error("Failed merge must not publish") }
            fail("Expected provider read failure")
        } catch (failure: IOException) { assertEquals("Synthetic provider read failure", failure.message) }
        assertTrue(closed)
        assertEquals(before, mergeTemps())
    }

    @Test fun cancellationDuringSecondSnapshotCannotPublishAndCleansFirstSnapshot() = runBlocking {
        val detached = Job()
        resolver.registerInputStreamSupplier(first) { ByteArrayInputStream(pdf("FIRST")) }
        var closed = false
        resolver.registerInputStreamSupplier(second) {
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
        val before = mergeTemps()
        try {
            withContext(detached) {
                mergeMultiplePdfs(context, listOf(first, second), false) { _, _, _ -> error("Cancelled merge must not publish") }
            }
            fail("Expected cooperative cancellation")
        } catch (_: CancellationException) { }
        finally { detached.cancel() }
        assertTrue(closed)
        assertEquals(before, mergeTemps())
    }

    @Test fun protectedSourceReadableWithEmptyPasswordIsNotSilentlyDecrypted() = runBlocking {
        val protectedBytes = pdf("PROTECTED", isProtected = true)
        PDDocument.load(protectedBytes).use {
            assertTrue(it.isEncrypted)
            assertFalse(it.currentAccessPermission.canAssembleDocument())
        }
        resolver.registerInputStreamSupplier(first) { ByteArrayInputStream(pdf("FIRST")) }
        resolver.registerInputStreamSupplier(second) { ByteArrayInputStream(protectedBytes) }
        val before = mergeTemps()
        try {
            mergeMultiplePdfs(context, listOf(first, second), false) { _, _, _ -> error("Protected input must not publish plaintext") }
            fail("Expected protected-input error")
        } catch (failure: IOException) { assertEquals(context.getString(R.string.pdf_merge_protected_input), failure.message) }
        assertEquals(before, mergeTemps())
    }

    @Test fun publicationFailureStillRemovesMergeScratchAndSnapshots() = runBlocking {
        resolver.registerInputStreamSupplier(first) { ByteArrayInputStream(pdf("FIRST")) }
        resolver.registerInputStreamSupplier(second) { ByteArrayInputStream(pdf("SECOND")) }
        val before = mergeTemps()
        try {
            mergeMultiplePdfs(context, listOf(first, second), false) { _, _, _ -> throw IOException("Synthetic publication failure") }
            fail("Expected publication failure")
        } catch (failure: IOException) { assertEquals("Synthetic publication failure", failure.message) }
        assertEquals(before, mergeTemps())
    }

    @Test fun lowCacheBeforeStagingNeverOpensProviderOrPublishes() = runBlocking {
        resolver.registerInputStreamSupplier(first) { error("Low-space preflight must not open a provider") }
        val before = mergeTemps()
        try {
            mergeMultiplePdfs(context, listOf(first, second), false,
                availableCacheBytes = { PDF_MERGE_CACHE_RESERVE }) { _, _, _ -> error("Low-space merge must not publish") }
            fail("Expected insufficient cache error")
        } catch (failure: IOException) {
            assertEquals(context.getString(R.string.pdf_merge_storage_insufficient), failure.message)
        }
        assertEquals(before, mergeTemps())
    }

    @Test fun midstreamCacheDepletionClosesProviderAndRemovesEarlierSnapshots() = runBlocking {
        val a = pdf("FIRST")
        resolver.registerInputStreamSupplier(first) { ByteArrayInputStream(a) }
        var free = PDF_MERGE_CACHE_RESERVE + 16L * 1024 * 1024
        var closed = false
        var reads = 0
        resolver.registerInputStreamSupplier(second) {
            object : InputStream() {
                override fun read(): Int = error("Expected bounded bulk reads")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    reads++
                    if (reads == 2) free = PDF_MERGE_CACHE_RESERVE
                    b[off] = 37
                    return 1
                }
                override fun close() { closed = true }
            }
        }
        val before = mergeTemps()
        try {
            mergeMultiplePdfs(context, listOf(first, second), false,
                availableCacheBytes = { free }) { _, _, _ -> error("Low-space merge must not publish") }
            fail("Expected insufficient cache error")
        } catch (failure: IOException) {
            assertEquals(context.getString(R.string.pdf_merge_storage_insufficient), failure.message)
        }
        assertTrue(closed)
        assertEquals(2, reads)
        assertEquals(before, mergeTemps())
        context.contentResolver.openInputStream(first)!!.use { assertArrayEquals(a, it.readBytes()) }
    }

    @Test fun budgetCapsAggregateEvenIfFreeSpaceSampleLagsAndScratchNeverBecomesUnlimited() {
        val block = 64L * 1024
        val reserve = PDF_MERGE_CACHE_RESERVE
        val aggregate = PdfMergeDiskBudget({ reserve + 10L }, "low")
        aggregate.beforeStageWrite(6)
        aggregate.beforeStageWrite(4)
        try { aggregate.beforeStageWrite(1); fail("Expected aggregate rejection") }
        catch (failure: IOException) { assertEquals("low", failure.message) }
        var free = reserve + 256 + 3 * block
        val scratch = PdfMergeDiskBudget({ free }, "low")
        scratch.beforeStageWrite(128)
        assertEquals(3 * block, scratch.scratchLimit(2, false))
        free = reserve + 128 + 3 * block - 1
        try { scratch.scratchLimit(2, false); fail("Zero PDFBox partition would become unlimited") }
        catch (failure: IOException) { assertEquals("low", failure.message) }
        free = reserve + 128 + 3 * block
        try { scratch.scratchLimit(2, true); fail("Expected compression headroom rejection") }
        catch (failure: IOException) { assertEquals("low", failure.message) }
    }
}
