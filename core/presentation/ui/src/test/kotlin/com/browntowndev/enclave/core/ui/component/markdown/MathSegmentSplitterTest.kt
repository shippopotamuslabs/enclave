package com.browntowndev.enclave.core.ui.component.markdown

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MathSegmentSplitterTest {
    private fun math(input: String): List<Pair<String, Boolean>> =
        MathSegmentSplitter.findMath(input).map { it.tex to it.display }

    @Test
    fun inlineDollarIsMath() {
        assertEquals(listOf("x^2" to false), math("before \$x^2\$ after"))
    }

    @Test
    fun inlineParenIsMath() {
        assertEquals(listOf("x^2" to false), math("before \\(x^2\\) after"))
    }

    @Test
    fun displayDollarIsMath() {
        assertEquals(listOf("x^2" to true), math("before \$\$x^2\$\$ after"))
    }

    @Test
    fun displayBracketIsMath() {
        assertEquals(listOf("x^2" to true), math("before \\[x^2\\] after"))
    }

    @Test
    fun displayMathMaySpanLines() {
        assertEquals(listOf("x\n+y" to true), math("\$\$x\n+y\$\$"))
        assertEquals(listOf("x\n+y" to true), math("\\[x\n+y\\]"))
    }

    @Test
    fun inlineMathStaysOnOneLine() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\$x\ny\$"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\\(x\ny\\)"))
    }

    @Test
    fun currencyPairsStayText() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("It costs \$5 and \$10 total"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\$5 and \$10 and \$15"))
    }

    @Test
    fun spaceRulesRejectNonMath() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\$ x\$"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\$x \$"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\$x\$10"))
    }

    @Test
    fun openingDollarAfterLetterStaysText() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("word\$x\$word"))
    }

    @Test
    fun unclosedDelimitersStayText() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("before \$x^2"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("before \$\$x^2"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("before \\(x^2"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("before \\[x^2"))
    }

    @Test
    fun emptyMathStaysText() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\$\$\$\$"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\$\$ \$\$"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\\(\\)"))
        assertEquals(emptyList<Pair<String, Boolean>>(), math("\\[ \\]"))
    }

    @Test
    fun singleDollarInsideDisplayIsContent() {
        assertEquals(listOf("a\$b" to true), math("\$\$a\$b\$\$"))
    }

    @Test
    fun mathAdjacentToPunctuationAndEmphasis() {
        assertEquals(listOf("x" to false), math("(**\$x\$**)."))
        assertEquals(listOf("x" to false), math("He said \"\$x\$\"."))
        assertEquals(listOf("x" to false), math("_\$x\$_"))
    }

    @Test
    fun escapedDollarStaysText() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("pay \\\$5 now"))
    }

    @Test
    fun multipleSegmentsInOrder() {
        val input = "a \$x\$ b \$\$y\$\$ c \\(z\\) d \\[w\\] e"
        assertEquals(
            listOf("x" to false, "y" to true, "z" to false, "w" to true),
            math(input),
        )
    }

    @Test
    fun segmentsCarrySourceRanges() {
        val input = "ab \$x\$ cd"
        val found = MathSegmentSplitter.findMath(input)
        assertEquals(1, found.size)
        assertEquals(3, found[0].start)
        assertEquals(6, found[0].end)
        assertEquals("\$x\$", input.substring(found[0].start, found[0].end))
    }

    @Test
    fun plainTextHasNoMath() {
        assertEquals(emptyList<Pair<String, Boolean>>(), math("plain text, no dollars"))
    }

    @Test
    fun rejectedCloserAbortsOpeningCandidate() {
        assertEquals(listOf("y" to false), math("\$x\$2 and \$y\$"))
        assertEquals(listOf("x" to false), math("\$5 and \$10 is \$x\$"))
    }

    @Test
    fun mathFollowedByDigitKeepsLaterValidSpan() {
        assertEquals(listOf("y" to false), math("\$x\$10 then \$y\$"))
    }
}
