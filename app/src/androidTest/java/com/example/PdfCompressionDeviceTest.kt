package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.Random

@RunWith(AndroidJUnit4::class)
class PdfCompressionDeviceTest {
    @Test fun transparentImageKeepsOriginalBytes() { checkImage(transparent = true) }
    @Test fun eligibleOpaqueImageProducesSmallerReadablePdf() { checkImage(transparent = false) }

    @Test fun readyToSendReallyCompressesAnOpaquePdfToOneMegabyte() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(app)
        val input = File.createTempFile("send_size_image_test_", ".pdf", app.cacheDir)
        try {
            createImagePdf(input, transparent = false, size = 1024)
            val limit = 1_000_000L
            val originalBytes = input.readBytes()
            assertTrue(originalBytes.size.toLong() > limit)
            val uri = FileProvider.getUriForFile(app, app.packageName + ".fileprovider", input)
            val prepared = preparePdfSendCopy(app, uri, limit)
            try {
                assertTrue(prepared.preview.fits)
                assertFalse(prepared.preview.report.keptOriginal)
                assertTrue(prepared.preview.report.optimizedImages > 0)
                val copy = checkNotNull(prepared.file)
                assertEquals(copy.length(), prepared.preview.report.afterBytes)
                assertTrue(copy.length() in 1..limit)
                PDDocument.load(copy).use { assertEquals(1, it.numberOfPages) }
                assertArrayEquals(originalBytes, input.readBytes())
            } finally { prepared.file?.delete() }
        } finally { input.delete() }
    }

    private fun createImagePdf(input: File, transparent: Boolean, size: Int) {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        try {
            val random = Random(42)
            val alpha = if (transparent) 0x80000000.toInt() else 0xff000000.toInt()
            val pixels = IntArray(size * size) { alpha or random.nextInt(0x1000000) }
            bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
            bitmap.setHasAlpha(transparent)
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                val image = LosslessFactory.createFromImage(doc, bitmap)
                PDPageContentStream(doc, page).use { it.drawImage(image, 0f, 0f, 512f, 512f) }
                doc.save(input)
            }
        } finally { bitmap.recycle() }
    }

    private fun checkImage(transparent: Boolean) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        PDFBoxResourceLoader.init(app)
        val input = File.createTempFile("compression_test_", ".pdf", app.cacheDir)
        val output = File.createTempFile("compression_out_", ".pdf", app.cacheDir)
        try {
            createImagePdf(input, transparent, size = 512)
            val report = compressPdfOffline(input, output)
            assertTrue(output.length() <= input.length())
            PDDocument.load(output).use { assertEquals(1, it.numberOfPages) }
            if (transparent) {
                assertTrue(report.keptOriginal)
                assertArrayEquals(input.readBytes(), output.readBytes())
            } else {
                assertFalse(report.keptOriginal)
                assertTrue(report.optimizedImages > 0)
            }
        } finally { input.delete(); output.delete() }
    }
}
