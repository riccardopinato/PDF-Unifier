package com.example

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.Writer

internal const val MAX_EXTRACTED_TEXT_CHARS = 50_000
private const val MAX_EXTRACTION_GLYPHS_PER_PAGE = 100_000
internal class PdfTextExtractionLimit : RuntimeException()
internal class PdfTextExtractionRestricted : IOException()

// Same conservative character budget as OCR. Reject instead of silently truncating
// content destined for Compose and the Android clipboard.
internal class PdfBoundedTextWriter(private val checkActive: () -> Unit) : Writer() {
    private val text = StringBuilder()

    private fun reserve(size: Int, offset: Int, length: Int) {
        checkActive()
        if (offset < 0 || length < 0 || offset > size || length > size - offset) {
            throw IndexOutOfBoundsException()
        }
        if (length > MAX_EXTRACTED_TEXT_CHARS - text.length) throw PdfTextExtractionLimit()
    }

    override fun write(chars: CharArray, offset: Int, length: Int) {
        reserve(chars.size, offset, length)
        text.append(chars, offset, length)
    }

    override fun write(str: String, off: Int, len: Int) {
        reserve(str.length, off, len)
        text.append(str, off, off + len)
    }

    override fun flush() = Unit
    override fun close() = Unit

    fun result(): String {
        checkActive()
        return text.toString().trim()
    }
}

internal fun extractBoundedPdfText(document: PDDocument, checkActive: () -> Unit): String {
    checkActive()
    // Consistent with the existing search path: respect PDF extraction permissions.
    if (!document.currentAccessPermission.canExtractContent()) throw PdfTextExtractionRestricted()
    val writer = PdfBoundedTextWriter(checkActive)
    val stripper = object : PDFTextStripper() {
        private var pageGlyphs = 0
        override fun processPage(page: PDPage) {
            checkActive()
            super.processPage(page)
        }
        override fun startPage(page: PDPage) {
            checkActive()
            pageGlyphs = 0
            super.startPage(page)
        }
        override fun processTextPosition(text: TextPosition) {
            checkActive()
            if (++pageGlyphs > MAX_EXTRACTION_GLYPHS_PER_PAGE) throw PdfTextExtractionLimit()
            super.processTextPosition(text)
        }
    }
    // Use text direction coordinates, like reader search, for rotated pages.
    stripper.sortByPosition = true
    stripper.writeText(document, writer)
    return writer.result()
}

internal suspend fun extractTextFromPdf(inputFile: File, cacheDirectory: File): String {
    val coroutine = currentCoroutineContext()
    coroutine.ensureActive()
    val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(cacheDirectory)
    return PDDocument.load(inputFile, memory).use { document ->
        extractBoundedPdfText(document) { coroutine.ensureActive() }
    }
}
