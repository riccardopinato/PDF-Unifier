package com.example

internal const val PDF_COMPARE_MAX_LINES = 400

internal class PdfCompareNoText : Exception()
internal class PdfCompareTooManyLines : Exception()

internal enum class PdfDiffKind { REMOVED, ADDED }

internal data class PdfDiffLine(val kind: PdfDiffKind, val lineNumber: Int, val text: String)

// Only extracted text is compared. Line numbers are extracted-text lines, not pages.
internal fun compareExtractedPdfText(
    original: String,
    revised: String,
    checkActive: () -> Unit = {}
): List<PdfDiffLine> {
    checkActive()
    if (original.isBlank() || revised.isBlank()) throw PdfCompareNoText()
    if (original.length > MAX_EXTRACTED_TEXT_CHARS || revised.length > MAX_EXTRACTED_TEXT_CHARS) {
        throw PdfCompareTooManyLines()
    }
    val before = original.lines()
    val after = revised.lines()
    if (before.size > PDF_COMPARE_MAX_LINES || after.size > PDF_COMPARE_MAX_LINES) {
        throw PdfCompareTooManyLines()
    }
    // Bounded LCS, deterministic deletion-first tie-break, linear bounded output.
    val lcs = Array(before.size + 1) { IntArray(after.size + 1) }
    for (i in before.lastIndex downTo 0) {
        checkActive()
        for (j in after.lastIndex downTo 0) {
            lcs[i][j] = if (before[i] == after[j]) 1 + lcs[i + 1][j + 1]
            else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }
    }
    val changes = mutableListOf<PdfDiffLine>()
    var i = 0
    var j = 0
    while (i < before.size || j < after.size) {
        checkActive()
        when {
            i < before.size && j < after.size && before[i] == after[j] -> { i++; j++ }
            i < before.size && (j == after.size || lcs[i + 1][j] >= lcs[i][j + 1]) -> {
                changes.add(PdfDiffLine(PdfDiffKind.REMOVED, i + 1, before[i]))
                i++
            }
            else -> {
                changes.add(PdfDiffLine(PdfDiffKind.ADDED, j + 1, after[j]))
                j++
            }
        }
    }
    checkActive()
    return changes.toList()
}
