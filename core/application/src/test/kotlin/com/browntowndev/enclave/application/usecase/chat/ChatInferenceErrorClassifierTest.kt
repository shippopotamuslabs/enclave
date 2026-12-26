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
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatInferenceErrorClassifierTest {
    @Test
    fun `classifies busy exception by type`() {
        val failure = ChatInferenceErrorClassifier.classify(InferenceBusyException("ignored"))
        assertEquals(ChatInferenceErrorCategory.BUSY, failure.category)
        assertEquals(ChatInferenceFailureKind.BUSY, failure.kind)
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
        val keyNotProvisioned = ChatInferenceErrorClassifier.classify(ProvidedInferenceException.KeyNotProvisioned())
        assertEquals(ChatInferenceFailureKind.KEY_NOT_PROVISIONED, keyNotProvisioned.kind)
        assertEquals(ChatInferenceErrorCategory.GENERIC, keyNotProvisioned.category)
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
        listOf(408, 502, 503, 504).forEach { status ->
            assertEquals(
                ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(status, "upstream")).kind,
            )
        }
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
        val unmapped =
            ChatInferenceErrorClassifier.classify(
                error = ProvidedInferenceException.Upstream(418, "teapot"),
                correlationIdFactory = { "ABCD-2345" },
            )
        assertEquals(ChatInferenceFailureKind.UNKNOWN, unmapped.kind)
        assertEquals("ABCD-2345", unmapped.correlationId)
    }

    @Test
    fun `classifies network offline and upstream provider fallback and cause unwrapping`() {
        assertEquals(
            ChatInferenceFailureKind.NETWORK_OFFLINE,
            ChatInferenceErrorClassifier.classify(InferenceIOException("timeout")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceErrorClassifier.classify(UpstreamProviderException("down")).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceErrorClassifier
                .classify(UpstreamProviderException("wrapped", RuntimeException("unrecognized")))
                .kind,
        )
        assertEquals(
            ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED,
            ChatInferenceErrorClassifier
                .classify(UpstreamProviderException("wrapped", ProvidedInferenceException.AllowanceExhausted()))
                .kind,
        )
    }

    @Test
    fun `classifies typed agent failures by kind and preserves cause precedence for fallback kinds`() {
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
        assertEquals(
            ChatInferenceFailureKind.RATE_LIMITED,
            ChatInferenceErrorClassifier
                .classify(
                    AgentFailureException(
                        kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                        message = "retries exhausted",
                        cause = ProvidedInferenceException.RateLimited(),
                    ),
                ).kind,
        )
        assertEquals(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
            ChatInferenceErrorClassifier
                .classify(
                    AgentFailureException(
                        kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
                        message = "retries exhausted",
                        cause = RuntimeException("unrecognized"),
                    ),
                ).kind,
        )
        assertEquals(
            ChatInferenceErrorCategory.RATE_LIMITED,
            ChatInferenceErrorClassifier
                .classify(AgentFailureException(ChatInferenceFailureKind.RATE_LIMITED, "429"))
                .category,
        )
        val unknownAgent =
            ChatInferenceErrorClassifier.classify(
                error = AgentFailureException(ChatInferenceFailureKind.UNKNOWN, "mystery"),
                correlationIdFactory = { "WXYZ-6789" },
            )
        assertEquals(ChatInferenceFailureKind.UNKNOWN, unknownAgent.kind)
        assertEquals("WXYZ-6789", unknownAgent.correlationId)
    }

    @Test
    fun `terminates on cyclic cause chain and falls back to UNKNOWN`() {
        val first = RuntimeException("first")
        val second = RuntimeException("second", first)
        first.initCause(second)

        val failure = ChatInferenceErrorClassifier.classify(first) { "CYCL-2345" }
        assertEquals(ChatInferenceFailureKind.UNKNOWN, failure.kind)
        assertEquals("CYCL-2345", failure.correlationId)
        ChatInferenceFailureKind.entries.forEach { kind ->
            ChatInferenceErrorClassifier.categoryForKind(kind)
        }
    }

    @Test
    fun `unrecognized exception collapses to UNKNOWN with CorrelationIdGenerator alphabet and ignores message strings`() {
        val failure =
            ChatInferenceErrorClassifier.classify(
                RuntimeException("Agent loop failed: status=502 rate limit monthly inference allowance exhausted"),
            )
        assertEquals(ChatInferenceErrorCategory.GENERIC, failure.category)
        assertEquals(ChatInferenceFailureKind.UNKNOWN, failure.kind)
        val correlationId = requireNotNull(failure.correlationId) { "Expected correlationId for UNKNOWN failure" }
        val chars = Regex("^[${CorrelationIdGenerator.ALPHABET}]{4}-[${CorrelationIdGenerator.ALPHABET}]{4}$")
        assertTrue(chars.matches(correlationId), "Unexpected correlationId format: $correlationId")
    }

    @Test
    fun `http 500 maps to provider unavailable and unmapped inner status preserves outer fallback`() {
        val fiveHundred = ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(500, "boom"))
        assertEquals(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE, fiveHundred.kind)

        val wrapped =
            UpstreamProviderException(
                message = "openrouter",
                cause = ProvidedInferenceException.Upstream(418, "teapot"),
            )
        val fallback = ChatInferenceErrorClassifier.classify(wrapped)
        assertEquals(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE, fallback.kind)
        assertNull(fallback.correlationId)
    }
}
