package com.browntowndev.enclave.domain.util.telemetry

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TelemetryPiiScrubberTest {
    @Test
    fun `scrub redacts email addresses`() {
        val result = TelemetryPiiScrubber.scrub("Contact user@example.com for help")
        assertEquals("Contact ${TelemetryPiiScrubber.REDACTED_EMAIL} for help", result)
    }

    @Test
    fun `scrub redacts spaced credit card numbers`() {
        val result = TelemetryPiiScrubber.scrub("Payment failed for card 4111 1111 1111 1111")
        assertEquals("Payment failed for card ${TelemetryPiiScrubber.REDACTED_CARD}", result)
    }

    @Test
    fun `scrub redacts dashed credit card numbers`() {
        val result = TelemetryPiiScrubber.scrub("Invalid card 3782-822463-10005")
        assertEquals("Invalid card ${TelemetryPiiScrubber.REDACTED_CARD}", result)
    }

    @Test
    fun `scrub redacts unix paths`() {
        val result = TelemetryPiiScrubber.scrub("Missing file /home/user/secret.txt")
        assertEquals("Missing file ${TelemetryPiiScrubber.REDACTED_PATH}", result)
    }

    @Test
    fun `scrub leaves null and blank unchanged`() {
        assertNull(TelemetryPiiScrubber.scrub(null))
        assertEquals("", TelemetryPiiScrubber.scrub(""))
    }

    @Test
    fun `scrub applies all redactions in one pass`() {
        val input = "user@example.com paid with 4111-1111-1111-1111 at /home/user/wallet.txt"
        val result = TelemetryPiiScrubber.scrub(input).orEmpty()
        assertFalse(result.contains("user@example.com"))
        assertFalse(result.contains("4111-1111-1111-1111"))
        assertFalse(result.contains("/home/user/wallet.txt"))
    }

    @Test
    fun `scrub redacts auth headers and provider API tokens`() {
        val input =
            listOf(
                "Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9",
                "Authorization: Key fal-secret-1234567890",
                "x-goog-api-key: AIzaSyDummyGoogleApiKey1234567890",
                "x-api-key=sk-ant-api03-secretTokenValue123456",
                "Bearer openAiToken1234567890",
                "Key falTokenValue1234567890",
                "key=sk-proj-abc123def456ghi789",
                "token=glc_eyJvIjoiMTIzNDU2In0=",
                "tavily=tvly-abcdef1234567890",
            ).joinToString(" | ")

        val scrubbed = TelemetryPiiScrubber.scrub(input).orEmpty()

        assertTrue(scrubbed.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(scrubbed.contains("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"))
        assertFalse(scrubbed.contains("fal-secret-1234567890"))
        assertFalse(scrubbed.contains("AIzaSyDummyGoogleApiKey1234567890"))
        assertFalse(scrubbed.contains("sk-ant-api03-secretTokenValue123456"))
        assertFalse(scrubbed.contains("openAiToken1234567890"))
        assertFalse(scrubbed.contains("falTokenValue1234567890"))
        assertFalse(scrubbed.contains("sk-proj-abc123def456ghi789"))
        assertFalse(scrubbed.contains("glc_eyJvIjoiMTIzNDU2In0="))
        assertFalse(scrubbed.contains("tvly-abcdef1234567890"))
    }

    @Test
    fun `scrub removes bare JWTs and scheme-less authorization values`() {
        val jwt = "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturepart123456"
        val scrubbedBare = TelemetryPiiScrubber.scrub("token $jwt end").orEmpty()
        assertFalse(scrubbedBare.contains(jwt))
        assertTrue(scrubbedBare.contains(TelemetryPiiScrubber.REDACTED_SECRET))

        val scrubbedHeader = TelemetryPiiScrubber.scrub("Authorization: $jwt").orEmpty()
        assertFalse(scrubbedHeader.contains(jwt))
    }

    @Test
    fun `sanitizeThrowable scrubs secrets across causes, bounds length, and preserves stack trace`() {
        val rootCause = IllegalStateException("Auth failed for user@example.com with Key fal-secret-1234567890")
        val oversizedBody = "HTTP 500 x-api-key=sk-ant-secretValue123456789 " + "x".repeat(1_000)
        val outer = RuntimeException(oversizedBody, rootCause)

        val sanitized = TelemetryPiiScrubber.sanitizeThrowable(outer)

        assertNotSame(outer, sanitized)
        val sanitizedMsg = sanitized.message.orEmpty()
        assertTrue(sanitizedMsg.contains("RuntimeException"))
        assertTrue(sanitizedMsg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(sanitizedMsg.contains("sk-ant-secretValue123456789"))
        assertTrue(sanitizedMsg.endsWith("..."))
        assertTrue(sanitizedMsg.length < 600)

        val sanitizedCauseMsg = sanitized.cause?.message.orEmpty()
        assertTrue(sanitizedCauseMsg.contains("IllegalStateException"))
        assertTrue(sanitizedCauseMsg.contains(TelemetryPiiScrubber.REDACTED_EMAIL))
        assertTrue(sanitizedCauseMsg.contains(TelemetryPiiScrubber.REDACTED_SECRET))
        assertFalse(sanitizedCauseMsg.contains("user@example.com"))
        assertFalse(sanitizedCauseMsg.contains("fal-secret-1234567890"))
        assertEquals(outer.stackTrace.toList(), sanitized.stackTrace.toList())
    }
}
