package com.example

// A deliberately narrow opt-in fallback: one ASCII Latin word, one edit.
// No index, extraction, storage, network, alias dictionary or regex expansion.
internal const val PDF_APPROXIMATE_CHAR_LIMIT = 2_000_000
internal class PdfApproximateSearchLimit : RuntimeException()

internal fun canSearchPdfTypos(query: String): Boolean {
    val term = query.trim()
    return term.length in 4..24 && term.all { it.isAsciiLetter() }
}

private fun Char.isAsciiLetter() = this in 'A'..'Z' || this in 'a'..'z'

private fun Char.wordCharacter(): Boolean =
    isLetterOrDigit() || this == '_' || this == '\'' || this == '’' ||
        Character.isSurrogate(this) ||
        when (Character.getType(this)) {
            Character.NON_SPACING_MARK.toInt(),
            Character.COMBINING_SPACING_MARK.toInt(),
            Character.ENCLOSING_MARK.toInt() -> true
            else -> false
        }

internal class PdfApproximateMatcher(query: String, private val checkActive: () -> Unit = {}) {
    private val term = query.trim().lowercase(java.util.Locale.ROOT)
    private var remaining = PDF_APPROXIMATE_CHAR_LIMIT

    init { require(canSearchPdfTypos(query)) }

    // Budget is shared across all searched pages, never silently truncated.
    fun count(text: String): Int {
        checkActive()
        if (text.length > remaining) throw PdfApproximateSearchLimit()
        remaining -= text.length
        var hits = 0
        var index = 0
        while (index < text.length) {
            if (index % 256 == 0) checkActive()
            if (!text[index].wordCharacter()) {
                index++
                continue
            }
            val start = index
            var ascii = true
            while (index < text.length && text[index].wordCharacter()) {
                if (index % 256 == 0) checkActive()
                if (!text[index].isAsciiLetter()) ascii = false
                index++
            }
            val length = index - start
            if (ascii && length in 4..25 && kotlin.math.abs(length - term.length) <= 1) {
                val word = text.substring(start, index).lowercase(java.util.Locale.ROOT)
                if (oneEdit(term, word)) hits++
            }
        }
        checkActive()
        return hits
    }

    private fun oneEdit(a: String, b: String): Boolean {
        if (a == b) return false
        if (a.length == b.length) {
            val first = a.indices.first { a[it] != b[it] }
            val second = ((first + 1) until a.length).firstOrNull { a[it] != b[it] }
                ?: return true
            return second == first + 1 && a[first] == b[second] && a[second] == b[first] &&
                ((second + 1) until a.length).none { a[it] != b[it] }
        }
        val shorter = if (a.length < b.length) a else b
        val longer = if (a.length < b.length) b else a
        if (longer.length - shorter.length != 1) return false
        var offset = 0
        for (i in shorter.indices) {
            if (shorter[i] != longer[i + offset]) {
                if (offset != 0) return false
                offset = 1
                if (shorter[i] != longer[i + offset]) return false
            }
        }
        return true
    }
}
