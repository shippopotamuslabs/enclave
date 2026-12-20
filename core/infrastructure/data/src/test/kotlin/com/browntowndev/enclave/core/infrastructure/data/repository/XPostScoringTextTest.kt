package com.browntowndev.enclave.core.infrastructure.data.repository

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * ENC-791 slice 4 spec tests for [XPostScoring.normalizeText] and
 * the whitespace splits in [XPostScoring.isSpam]. Pins the URL-cleaning
 * divergence against DeriveXSearchParamsFromPromptUseCase: here URLs and
 * punctuation are removed with an EMPTY replacement, so punctuation JOINS
 * neighbouring tokens instead of separating them.
 */
class XPostScoringTextTest {
    @Test
    fun `normalizeText joins tokens around punctuation`() {
        assertEquals("helloworld", XPostScoring.normalizeText("hello,world"))
    }

    @Test
    fun `normalizeText removes a URL with an empty replacement`() {
        assertEquals("check out", XPostScoring.normalizeText("check https://example.com/path out"))
        assertEquals("see x", XPostScoring.normalizeText("see http://example.com x"))
    }

    @Test
    fun `normalizeText collapses mixed whitespace and lowercases`() {
        assertEquals("a b c d", XPostScoring.normalizeText("A  B\tC\nD"))
    }

    @Test
    fun `normalizeText maps empty and whitespace-only input to empty`() {
        assertEquals("", XPostScoring.normalizeText(""))
        assertEquals("", XPostScoring.normalizeText("   \t\n "))
    }

    @Test
    fun `normalizeText keeps a URL with trailing punctuation fully removed`() {
        assertEquals("read this", XPostScoring.normalizeText("read https://example.com/a,b. this"))
    }

    @Test
    fun `isSpam counts hashtags split on any whitespace run`() {
        assertFalse(XPostScoring.isSpam("#a  #b\t#c", metrics = null, engagementScore = 1.0))
        assertTrue(XPostScoring.isSpam("#a  #b\t#c\n#d", metrics = null, engagementScore = 1.0))
    }
}
