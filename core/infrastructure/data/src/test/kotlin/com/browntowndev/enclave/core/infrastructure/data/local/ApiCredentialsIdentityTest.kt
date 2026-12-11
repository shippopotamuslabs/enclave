package com.browntowndev.enclave.core.infrastructure.data.local

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ApiCredentialsIdentityTest {
    @Test
    fun `SCN-SIGNATURE-002 Different Base URL Yields Different Signature`() {
        val sigA =
            buildApiCredentialsIdentitySignature(
                provider = "OPENAI",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-1",
            )
        val sigB =
            buildApiCredentialsIdentitySignature(
                provider = "OPENAI",
                baseUrl = "https://proxy.example/v1",
                apiKey = "sk-1",
            )
        assertNotEquals(sigA, sigB)
    }

    private val dekA = ByteArray(32) { 0xA1.toByte() }
    private val dekB = ByteArray(32) { 0xB2.toByte() }

    @Test
    fun `ENC-356 HMAC signature is deterministic per DEK and inputs`() {
        val first =
            buildApiCredentialsIdentityHmacSignature(
                provider = "OPENAI",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-1",
                dek = dekA,
            )
        val again =
            buildApiCredentialsIdentityHmacSignature(
                provider = "OPENAI",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-1",
                dek = dekA,
            )

        assertEquals(first, again)
        assertTrue(first.startsWith("hmacv1:"))
        assertEquals("hmacv1:".length + 64, first.length)
    }

    @Test
    fun `ENC-356 HMAC signature differs across DEKs and from the legacy unsalted digest`() {
        val hmacA =
            buildApiCredentialsIdentityHmacSignature(
                provider = "OPENAI",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-1",
                dek = dekA,
            )
        val hmacB =
            buildApiCredentialsIdentityHmacSignature(
                provider = "OPENAI",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-1",
                dek = dekB,
            )
        val legacy =
            buildApiCredentialsIdentitySignature(
                provider = "OPENAI",
                baseUrl = "https://api.openai.com/v1",
                apiKey = "sk-1",
            )

        assertNotEquals(hmacA, hmacB)
        assertNotEquals(hmacA, legacy)
        assertTrue(isLegacyApiCredentialsSignature(legacy))
        assertTrue(!isLegacyApiCredentialsSignature(hmacA))
    }

    @Test
    fun `SCN-SIGNATURE-001 Dedupe Ignores Preset Model Identity`() {
        val signature =
            buildApiCredentialsIdentitySignature(
                provider = "DEEPSEEK",
                baseUrl = "https://api.deepseek.com",
                apiKey = "same-key",
            )
        val signatureAgain =
            buildApiCredentialsIdentitySignature(
                provider = "DEEPSEEK",
                baseUrl = "https://api.deepseek.com",
                apiKey = "same-key",
            )
        assertEquals(signature, signatureAgain)
    }

}
