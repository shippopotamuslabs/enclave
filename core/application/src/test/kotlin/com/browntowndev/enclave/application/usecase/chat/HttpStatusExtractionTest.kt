package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * ENC-791 slice 4 spec tests for the HTTP status extraction in
 * [ChatInferenceErrorClassifier]. Pattern order is status= first, then HTTP,
 * then code[=:], then a bare "NNN:" prefix; codes are accepted only in
 * 100..599. ModelTurnFailureClassifier pins a DIFFERENT order (code first, no
 * status= pattern); that divergence is pinned in its own module.
 */
class HttpStatusExtractionTest {
    @Test
    fun `status equals wins over code equals`() {
        val failure = ChatInferenceErrorClassifier.classifyMessage("status=404 code=500")
        assertEquals(ChatInferenceFailureKind.ENDPOINT_NOT_FOUND, failure.kind)
    }

    @Test
    fun `http wins over code equals`() {
        val failure = ChatInferenceErrorClassifier.classifyMessage("code=500 HTTP 429")
        assertEquals(ChatInferenceFailureKind.RATE_LIMITED, failure.kind)
    }

    @Test
    fun `status equals alone is recognised`() {
        val failure = ChatInferenceErrorClassifier.classifyMessage("failed status=503")
        assertEquals(ChatInferenceFailureKind.TRANSPORT_FAILURE, failure.kind)
    }

    @Test
    fun `out of range codes are ignored`() {
        val failure = ChatInferenceErrorClassifier.classifyMessage("HTTP 999 weird")
        assertEquals(ChatInferenceFailureKind.GENERIC, failure.kind)
    }
}
