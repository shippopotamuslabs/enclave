package com.browntowndev.enclave.core.agent

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-791 slice 4 spec tests for the HTTP status extraction in
 * [ModelTurnFailureClassifier]. Pattern order is code[=:] first, then HTTP,
 * then a bare "NNN:" prefix; there is NO status= pattern, and codes are
 * accepted only in 100..599. ChatInferenceErrorClassifier pins a different
 * order (status= first, HTTP before code); that divergence is pinned in its
 * own module.
 */
class ModelTurnHttpStatusTest {
    private fun statusOf(message: String): UShort? =
        ModelTurnFailureClassifier.classify(RuntimeException(message), partialOutputChars = 0).httpStatus

    @Test
    fun `code equals wins over http`() {
        assertEquals(500.toUShort(), statusOf("code=500 HTTP 429"))
    }

    @Test
    fun `status equals form is not recognised`() {
        assertNull(statusOf("failed status=404"))
    }

    @Test
    fun `http form is recognised`() {
        assertEquals(401.toUShort(), statusOf("HTTP 401: Invalid API key"))
    }

    @Test
    fun `bare code colon form is recognised at its first match`() {
        assertEquals(200.toUShort(), statusOf("200: no wait 502: upstream broke"))
    }

    @Test
    fun `out of range codes are ignored`() {
        assertNull(statusOf("HTTP 999 weird"))
    }
}
