package com.browntowndev.enclave.application.usecase.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

/**
 * ENC-791 slice 4 spec tests for the URL-cleaning pair in
 * [DeriveXSearchParamsFromPromptUseCase]. Pins the divergence against
 * XPostScoring.normalizeText: here URLs and punctuation are replaced with a
 * SPACE, so punctuation SEPARATES neighbouring tokens.
 */
class DeriveXSearchParamsUrlCleaningTest {
    private val useCase = DeriveXSearchParamsFromPromptUseCase()

    @Test
    fun `punctuation separates tokens`() {
        val result = useCase("hello,world zeta")
        assertEquals(listOf("hello", "world", "zeta"), result.params?.keywords)
    }

    @Test
    fun `url is stripped and does not leak host tokens`() {
        val result = useCase("read https://example.com/path about cats")
        val keywords = result.params?.keywords.orEmpty()
        assertFalse(keywords.any { it.contains("example") || it.contains("http") })
        assertEquals(listOf("read", "cats"), keywords)
    }

    @Test
    fun `mixed whitespace splits tokens`() {
        val result = useCase("alpha  beta\tgamma\ndelta")
        assertEquals(listOf("alpha", "beta", "gamma", "delta"), result.params?.keywords)
    }

    @Test
    fun `whitespace-only prompt yields no search terms`() {
        val result = useCase("   \t\n ")
        assertEquals(null, result.params)
        assertEquals("No search terms extracted", result.skipReason)
    }
}
