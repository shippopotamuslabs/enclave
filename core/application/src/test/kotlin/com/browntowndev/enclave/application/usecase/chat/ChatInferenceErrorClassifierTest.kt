package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.InferenceIOException
import com.browntowndev.enclave.domain.model.error.InferenceModelNotConfiguredException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ChatInferenceErrorClassifierTest {
    @Test
    fun `classifies busy exception by type`() {
        val failure = ChatInferenceErrorClassifier.classify(InferenceBusyException("ignored"))
        assertEquals(ChatInferenceErrorCategory.BUSY, failure.category)
        assertEquals(ChatInferenceFailureKind.BUSY, failure.kind)
        assertNull(failure.providerDetail)
        assertNull(failure.correlationId)
    }

    @Test
    fun `classifies decrypt exception by type`() {
        val failure = ChatInferenceErrorClassifier.classify(ActiveModelConfigurationDecryptException(ModelType.DEFAULT))
        assertEquals(ChatInferenceErrorCategory.DECRYPT_FAILURE, failure.category)
        assertEquals(ChatInferenceFailureKind.DECRYPT_FAILURE, failure.kind)
    }

    @Test
    fun `classifies missing model or BYOK vault exception by type`() {
        val failure =
            ChatInferenceErrorClassifier.classify(
                InferenceModelNotConfiguredException("OpenRouter credentials must be stored in your BYOK vault"),
            )
        assertEquals(ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED, failure.kind)
        assertNull(failure.providerDetail)
    }

    @Test
    fun `classifies ProvidedInferenceException subtypes without reading message strings`() {
        assertEquals(
            ChatInferenceFailureKind.UNAUTHENTICATED,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Unauthenticated()).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.ENTITLEMENT_REQUIRED,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.EntitlementRequired("entitlement_required")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.AllowanceExhausted()).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.RATE_LIMITED,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.RateLimited()).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.TRANSPORT_FAILURE,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.StreamEndedUnexpectedly()).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(502, "upstream_error")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.AUTH_FAILURE,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(401, "unauthorized")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.ACCESS_DENIED,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(403, "forbidden")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.ENDPOINT_NOT_FOUND,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(404, "not_found")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.RATE_LIMITED,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(429, "rate_limited")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.INVALID_REQUEST,
            ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(400, "bad_request")).kind,
        )
    }

    @Test
    fun `classifies network offline and upstream provider exceptions by type and unwraps cause`() {
        assertEquals(
            ChatInferenceFailureKind.NETWORK_OFFLINE,
            ChatInferenceErrorClassifier.classify(InferenceIOException("timeout")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceErrorClassifier.classify(UpstreamProviderException("down")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
            ChatInferenceErrorClassifier
                .classify(UpstreamProviderException("wrapped", ProvidedInferenceException.AllowanceExhausted()))
                .kind,
        )
    }

    @Test
    fun `classifies typed agent failures by kind`() {
        assertEquals(
            ChatInferenceFailureKind.PROMPT_TOO_LARGE,
            ChatInferenceErrorClassifier
                .classify(AgentFailureException(ChatInferenceFailureKind.PROMPT_TOO_LARGE, "too big"))
                .kind,
        )
        assertEquals(
            ChatInferenceFailureKind.AGENT_LIMIT,
            ChatInferenceErrorClassifier
                .classify(AgentFailureException(ChatInferenceFailureKind.AGENT_LIMIT, "max turns"))
                .kind,
        )
    }

    @Test
    fun `unrecognized exception collapses to UNKNOWN with correlation id and ignores message strings`() {
        val failure =
            ChatInferenceErrorClassifier.classify(
                error = RuntimeException("Agent loop failed: status=502 rate limit monthly inference allowance exhausted"),
                correlationIdFactory = { "A7F3-92C1" },
            )
        assertEquals(ChatInferenceErrorCategory.GENERIC, failure.category)
        assertEquals(ChatInferenceFailureKind.UNKNOWN, failure.kind)
        assertEquals("A7F3-92C1", failure.correlationId)
        assertNull(failure.providerDetail)
    }

    @Test
    fun `default correlation id matches XXXX-XXXX hex format`() {
        val failure = ChatInferenceErrorClassifier.classify(IllegalStateException("boom"))
        assertEquals(ChatInferenceFailureKind.UNKNOWN, failure.kind)
        assertNotNull(failure.correlationId)
        assertEquals(true, Regex("^[0-9A-F]{4}-[0-9A-F]{4}$").matches(failure.correlationId!!))
    }
}
