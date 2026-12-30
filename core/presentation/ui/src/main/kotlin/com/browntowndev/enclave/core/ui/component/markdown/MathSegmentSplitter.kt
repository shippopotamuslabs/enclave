package com.browntowndev.enclave.core.ui.component.markdown

/**
 * Finds LaTeX math segments in annotated paragraph text.
 *
 * Inline forms: `$...$` and `\(...\)`, same line only. Display forms:
 * `$$...$$` and `\[...\]`, may span lines. The caller excludes inline
 * code spans (the Monospace span filter in MathMarkdownParagraph), so
 * this object only matches delimiters. An opening `$` must be followed
 * by a non-whitespace character and must not follow a letter or digit.
 * A closing `$` must be preceded by a non-whitespace character and must
 * not be followed by a digit. The first rejected closer aborts the
 * opening candidate, so currency pairs such as `$5 and $10` and a
 * formula followed by a digit stay literal while a later well-formed
 * segment still matches. Unclosed delimiters stay literal text.
 */
object MathSegmentSplitter {
    /** A math segment. [start] and [end] delimit the source including delimiters. */
    data class MathSegment(
        val start: Int,
        val end: Int,
        val tex: String,
        val display: Boolean,
    )

    fun findMath(input: String): List<MathSegment> {
        val segments = mutableListOf<MathSegment>()
        var i = 0
        while (i < input.length) {
            val matched = matchAt(input, i)
            matched.segment?.let { segments += it }
            i = matched.nextIndex.coerceAtLeast(i + 1)
        }
        return segments
    }

    private data class Match(val segment: MathSegment?, val nextIndex: Int)

    private fun matchAt(input: String, i: Int): Match {
        val segment =
            matchDisplayDollar(input, i)
                ?: matchDisplayBracket(input, i)
                ?: matchInlineParen(input, i)
                ?: matchInlineDollarIfOpen(input, i)
        return if (segment != null) Match(segment, segment.end) else Match(null, i + 1)
    }

    private fun matchDisplayDollar(input: String, i: Int): MathSegment? {
        if (!input.startsWith("$$", i)) return null
        val close = input.indexOf("$$", i + 2)
        if (close < 0) return null
        val tex = input.substring(i + 2, close)
        return if (tex.isBlank()) null else MathSegment(i, close + 2, tex, display = true)
    }

    private fun matchDisplayBracket(input: String, i: Int): MathSegment? {
        if (!input.startsWith("\\[", i)) return null
        val close = input.indexOf("\\]", i + 2)
        if (close < 0) return null
        val tex = input.substring(i + 2, close)
        return if (tex.isBlank()) null else MathSegment(i, close + 2, tex, display = true)
    }

    private fun matchInlineParen(input: String, i: Int): MathSegment? {
        if (!input.startsWith("\\(", i)) return null
        val lineEnd = lineEnd(input, i)
        val close = input.indexOf("\\)", i + 2)
        if (close < 0 || close > lineEnd) return null
        val tex = input.substring(i + 2, close)
        return if (tex.isBlank()) null else MathSegment(i, close + 2, tex, display = false)
    }

    private fun matchInlineDollarIfOpen(input: String, i: Int): MathSegment? =
        if (input[i] == '$' && isInlineOpen(input, i)) matchInlineDollar(input, i) else null

    private fun matchInlineDollar(input: String, i: Int): MathSegment? {
        var j = i + 1
        val lineEnd = lineEnd(input, i)
        while (j < lineEnd) {
            if (input[j] == '$') {
                if (!isInlineClose(input, j)) return null
                val tex = input.substring(i + 1, j)
                return if (tex.isNotBlank()) MathSegment(i, j + 1, tex, display = false) else null
            }
            j++
        }
        return null
    }

    private fun isInlineOpen(input: String, i: Int): Boolean {
        val next = input.getOrNull(i + 1) ?: return false
        if (next.isWhitespace() || next == '$') return false
        val prev = input.getOrNull(i - 1) ?: return true
        return !prev.isLetterOrDigit() && prev != '\\'
    }

    private fun isInlineClose(input: String, i: Int): Boolean {
        if (input[i - 1].isWhitespace()) return false
        val next = input.getOrNull(i + 1)
        return next == null || !next.isDigit()
    }

    private fun lineEnd(input: String, i: Int): Int {
        val end = input.indexOf('\n', i)
        return if (end < 0) input.length else end
    }
}
