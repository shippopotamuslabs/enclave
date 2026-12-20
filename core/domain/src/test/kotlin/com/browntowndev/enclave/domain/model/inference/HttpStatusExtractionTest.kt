package com.browntowndev.enclave.domain.model.inference

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Spec tests for the shared HTTP status extraction helper (ENC-791). */
class HttpStatusExtractionTest {
    private val patterns =
        listOf(
            ModelApiTransportHeuristics.HTTP_STATUS_WORD_REGEX,
            ModelApiTransportHeuristics.BARE_STATUS_PREFIX_REGEX,
        )

    @Test
    fun `extracts the http word form`() {
        assertEquals(429, ModelApiTransportHeuristics.extractHttpStatus("HTTP 429: slow down", patterns))
        assertEquals(401, ModelApiTransportHeuristics.extractHttpStatus("http 401 denied", patterns))
    }

    @Test
    fun `extracts the bare prefix form`() {
        assertEquals(502, ModelApiTransportHeuristics.extractHttpStatus("502: upstream broke", patterns))
    }

    @Test
    fun `caller pattern order decides which form wins`() {
        val message = "502: broke HTTP 429"
        assertEquals(429, ModelApiTransportHeuristics.extractHttpStatus(message, patterns))
        assertEquals(502, ModelApiTransportHeuristics.extractHttpStatus(message, patterns.reversed()))
    }

    @Test
    fun `out of range and absent codes yield null`() {
        assertNull(ModelApiTransportHeuristics.extractHttpStatus("HTTP 999 weird", patterns))
        assertNull(ModelApiTransportHeuristics.extractHttpStatus("no code here", patterns))
        assertNull(ModelApiTransportHeuristics.extractHttpStatus("", patterns))
    }
}
