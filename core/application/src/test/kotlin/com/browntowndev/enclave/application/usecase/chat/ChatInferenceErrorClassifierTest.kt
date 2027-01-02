package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.EmbeddingModelNotReadyException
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
    fun `classifies embedding-not-ready exception instead of UNKNOWN (ENC-1474)`() {
        val failure =
            ChatInferenceErrorClassifier.classify(
                EmbeddingModelNotReadyException("Utility ONNX unsupported on this ABI [x86_64]"),
            )
        assertEquals(ChatInferenceFailureKind.GENERIC, failure.kind)
        assertEquals(ChatInferenceErrorCategory.GENERIC, failure.category)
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
        val codeCases =
            listOf(
                Triple(500, "provided_model_not_found", ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND),
                Triple(400, "model_not_in_catalog", ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND),
                Triple(400, "byok_model_not_found", ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND),
                Triple(500, "provided_key_not_provisioned", ChatInferenceFailureKind.KEY_NOT_PROVISIONED),
                Triple(403, "key_not_provisioned", ChatInferenceFailureKind.KEY_NOT_PROVISIONED),
                Triple(400, "byok_key_unreadable", ChatInferenceFailureKind.BYOK_KEY_UNREADABLE),
                Triple(500, "byok_key_rejected", ChatInferenceFailureKind.BYOK_KEY_REJECTED),
                Triple(401, "provided_upstream_error", ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR),
                Triple(502, "upstream_error", ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR),
                Triple(404, "byok_upstream_error", ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR),
                Triple(500, "entitlement_required", ChatInferenceFailureKind.ENTITLEMENT_REQUIRED),
                Triple(500, "allowance_exceeded", ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED),
                Triple(402, "allowance_exhausted", ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED),
                Triple(500, "invalid_request", ChatInferenceFailureKind.INVALID_REQUEST),
                Triple(404, "credential_not_found", ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED),
                Triple(500, "unauthenticated", ChatInferenceFailureKind.UNAUTHENTICATED),
                Triple(500, "rate_limited", ChatInferenceFailureKind.RATE_LIMITED),
                Triple(405, "method_not_allowed", ChatInferenceFailureKind.INVALID_REQUEST),
                Triple(500, "internal", ChatInferenceFailureKind.AGENT_INTERNAL),
                Triple(0, "gateway_image_unresolved", ChatInferenceFailureKind.INVALID_REQUEST),
            )
        codeCases.forEach { (status, code, expectedKind) ->
            val failure = ChatInferenceErrorClassifier.classify(ProvidedInferenceException.Upstream(status, code))
            assertEquals(expectedKind, failure.kind, "status=$status code=$code")
            assertEquals(ChatInferenceErrorClassifier.categoryForKind(expectedKind), failure.category, "status=$status code=$code")
        }
        assertEquals(
            ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
            ChatInferenceErrorClassifier.categoryForKind(ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND),
        )
        assertEquals(
            ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
            ChatInferenceErrorClassifier.categoryForKind(ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND),
        )
        assertEquals(
            ChatInferenceErrorCategory.AUTH_FAILURE,
            ChatInferenceErrorClassifier.categoryForKind(ChatInferenceFailureKind.BYOK_KEY_UNREADABLE),
        )
        assertEquals(
            ChatInferenceErrorCategory.AUTH_FAILURE,
            ChatInferenceErrorClassifier.categoryForKind(ChatInferenceFailureKind.BYOK_KEY_REJECTED),
        )
        assertEquals(
            ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceErrorClassifier.categoryForKind(ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR),
        )
        assertEquals(
            ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceErrorClassifier.categoryForKind(ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR),
        )
        val unmapped =
            ChatInferenceErrorClassifier.classify(
                error = ProvidedInferenceException.Upstream(404, "unknown_code"),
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
    fun `unknown code on http 500 collapses to UNKNOWN and unmapped inner code preserves outer fallback`() {
        val fiveHundred =
            ChatInferenceErrorClassifier.classify(
                error = ProvidedInferenceException.Upstream(500, "boom"),
                correlationIdFactory = { "FIVE-0000" },
            )
        assertEquals(ChatInferenceFailureKind.UNKNOWN, fiveHundred.kind)
        assertEquals("FIVE-0000", fiveHundred.correlationId)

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
