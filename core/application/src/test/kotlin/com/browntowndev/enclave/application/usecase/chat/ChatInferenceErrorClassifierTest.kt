package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatInferenceErrorCategory
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.InferenceBusyException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/**
 * Classification rules ported from the former domain mapper test (ENC-275).
 * Copy assertions for these classifications live in feature/chat's
 * `ChatInferenceErrorCopyMapperTest`.
 */
class ChatInferenceErrorClassifierTest {
    @Test
    fun `maps rate limit sdk dump with provider reset detail`() {
        val error =
            RuntimeException(
                "model turn failed (TRANSIENT): RateLimitException: 429: Weekly/Monthly Limit Exhausted. " +
                    "Your limit will reset at 2026-06-21 05:51:46 " +
                    "[exception=RateLimitException message=429: Weekly/Monthly Limit Exhausted. " +
                    "Your limit will reset at 2026-06-21 05:51:46 status=429 code=1310 " +
                    "body={code=1310, message=Weekly/Monthly Limit Exhausted. " +
                    "Your limit will reset at 2026-06-21 05:51:46}]",
                RuntimeException(
                    "exception=RateLimitException message=429: Weekly/Monthly Limit Exhausted. " +
                        "Your limit will reset at 2026-06-21 05:51:46 status=429 code=1310 " +
                        "body={code=1310, message=Weekly/Monthly Limit Exhausted. " +
                        "Your limit will reset at 2026-06-21 05:51:46}",
                ),
            )

        val classified = ChatInferenceErrorClassifier.classify(error)

        assertEquals(ChatInferenceErrorCategory.RATE_LIMITED, classified.category)
        assertEquals(ChatInferenceFailureKind.RATE_LIMITED, classified.kind)
        assertTrue(classified.providerDetail.orEmpty().contains("Weekly/Monthly Limit Exhausted"))
        assertTrue(classified.providerDetail.orEmpty().contains("2026-06-21 05:51:46"))
        assertFalse(classified.providerDetail.orEmpty().contains("exception="))
    }

    @Test
    fun `maps guardrail retry exhaustion with embedded provider message as detail`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "Agent loop failed: Guardrail exceeded: model_api_retries_exhausted: " +
                        "RateLimitException: 429: Weekly/Monthly Limit Exhausted. " +
                        "Your limit will reset at 2026-06-21 05:51:46",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.RATE_LIMITED, classified.category)
        assertEquals(ChatInferenceFailureKind.RATE_LIMITED, classified.kind)
        assertTrue(classified.providerDetail.orEmpty().contains("Weekly/Monthly Limit Exhausted"))
        assertTrue(classified.providerDetail.orEmpty().contains("2026-06-21 05:51:46"))
        assertFalse(classified.providerDetail.orEmpty().contains("model_api_retries_exhausted"))
    }

    @Test
    fun `maps completeSingleTurn failed sdk dump with provider reset detail`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "completeSingleTurn failed: exception=RateLimitException " +
                        "message=429: Weekly/Monthly Limit Exhausted. " +
                        "Your limit will reset at 2026-06-21 05:51:46 status=429 code=1310 " +
                        "body={code=1310, message=Weekly/Monthly Limit Exhausted. " +
                        "Your limit will reset at 2026-06-21 05:51:46}",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.RATE_LIMITED, classified.category)
        assertTrue(classified.providerDetail.orEmpty().contains("Weekly/Monthly Limit Exhausted"))
        assertTrue(classified.providerDetail.orEmpty().contains("2026-06-21 05:51:46"))
    }

    @Test
    fun `maps model api retries exhausted without internal kind jargon`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException("Agent loop failed: Guardrail exceeded: model_api_retries_exhausted"),
            )

        assertEquals(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, classified.category)
        assertEquals(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED, classified.kind)
        assertNull(classified.providerDetail)
    }

    @ParameterizedTest
    @MethodSource("httpStatusCases")
    fun `maps http status codes to actionable categories`(
        rawMessage: String,
        expectedProviderDetail: String,
        expectedCategory: ChatInferenceErrorCategory,
    ) {
        val classified = ChatInferenceErrorClassifier.classify(RuntimeException(rawMessage))
        assertEquals(expectedProviderDetail, classified.providerDetail)
        assertEquals(expectedCategory, classified.category)
    }

    @Test
    fun `maps auth failure when status only appears in metadata`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException("exception=AuthException message=Unauthorized status=401 body={}"),
            )

        assertEquals("Unauthorized", classified.providerDetail)
        assertEquals(ChatInferenceErrorCategory.AUTH_FAILURE, classified.category)
        assertEquals(ChatInferenceFailureKind.AUTH_FAILURE, classified.kind)
    }

    @Test
    fun `redacts api key material from provider detail`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "HTTP 401: Incorrect API key provided: sk-proj-1234567890abcdef",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.AUTH_FAILURE, classified.category)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `maps model api unavailable stream termination`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "Agent loop failed: Model API unavailable: stream ended unexpectedly (attempts=3)",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.TRANSPORT_FAILURE, classified.category)
        assertEquals(ChatInferenceFailureKind.TRANSPORT_FAILURE, classified.kind)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `maps bare model stream termination without provider names`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "Model stream ended unexpectedly without finish signal (provider=openai model=gpt-4)",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.TRANSPORT_FAILURE, classified.category)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `maps pipeline compaction ceiling to prompt too large category`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "Agent loop failed: Compaction failed (tier=pipeline): " +
                        "Projected prompt 120000 tokens exceeds hard ceiling 100000 tokens after compaction",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.PROMPT_TOO_LARGE, classified.category)
        assertEquals(ChatInferenceFailureKind.PROMPT_TOO_LARGE, classified.kind)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `maps agent internal errors to agent internal kind without leaking detail`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "Agent loop failed: Invalid state transition from 'AwaitingModel' to 'ExecuteTools'",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.AGENT_INTERNAL, classified.category)
        assertEquals(ChatInferenceFailureKind.AGENT_INTERNAL, classified.kind)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `maps max tokens stop to token limit category`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException("Model stopped before completion: max_tokens"),
            )

        assertEquals(ChatInferenceErrorCategory.TOKEN_LIMIT, classified.category)
        assertEquals(ChatInferenceFailureKind.TOKEN_LIMIT, classified.kind)
    }

    @Test
    fun `maps model stopped without token limit to model stopped kind`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException("Model stopped before completion: stream closed"),
            )

        assertEquals(ChatInferenceErrorCategory.GENERIC, classified.category)
        assertEquals(ChatInferenceFailureKind.MODEL_STOPPED, classified.kind)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `maps bare compaction failed to agent internal category`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException("Agent loop failed: Compaction failed"),
            )

        assertEquals(ChatInferenceErrorCategory.AGENT_INTERNAL, classified.category)
    }

    @Test
    fun `maps unrecognized guardrail with rate limit status`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "Guardrail exceeded: custom_policy status=429 message=429: Too many requests",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.RATE_LIMITED, classified.category)
        assertTrue(classified.providerDetail.orEmpty().contains("Too many requests"))
    }

    @Test
    fun `collectMessages terminates on cyclic cause chain`() {
        val errorA = RuntimeException("limit reset at tomorrow")
        val errorB = RuntimeException("secondary", errorA)
        errorA.initCause(errorB)

        val classified = ChatInferenceErrorClassifier.classify(errorA)

        assertEquals(ChatInferenceErrorCategory.GENERIC, classified.category)
        assertTrue(classified.providerDetail.orEmpty().contains("limit reset at tomorrow"))
    }

    @Test
    fun `maps max tool turns guardrail`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException("Guardrail exceeded: max_tool_turns"),
            )

        assertEquals(ChatInferenceErrorCategory.AGENT_LIMIT, classified.category)
        assertEquals(ChatInferenceFailureKind.AGENT_LIMIT, classified.kind)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `maps busy and decrypt failures via typed exceptions`() {
        val busy = ChatInferenceErrorClassifier.classify(InferenceBusyException())
        assertEquals(ChatInferenceErrorCategory.BUSY, busy.category)
        assertEquals(ChatInferenceFailureKind.BUSY, busy.kind)
        assertTrue(busy.providerDetail.orEmpty().contains("in progress"))

        val decrypt =
            ChatInferenceErrorClassifier.classify(
                ActiveModelConfigurationDecryptException(
                    modelType = ModelType.FAST,
                ),
            )
        assertEquals(ChatInferenceErrorCategory.DECRYPT_FAILURE, decrypt.category)
        assertEquals(ChatInferenceFailureKind.DECRYPT_FAILURE, decrypt.kind)
        assertNull(decrypt.providerDetail)
    }

    @Test
    fun `sanitizes custom busy exception messages`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                InferenceBusyException("response was killed by Android due to thermal shutdown"),
            )

        assertEquals(ChatInferenceErrorCategory.BUSY, classified.category)
        assertTrue(classified.providerDetail.orEmpty().contains("thermal shutdown"))
    }

    @Test
    fun `maps monthly allowance exhausted to allowance kind for typed and wrapped errors`() {
        val typed = ChatInferenceErrorClassifier.classify(ProvidedInferenceException.AllowanceExhausted())

        assertEquals(ChatInferenceErrorCategory.GENERIC, typed.category)
        assertEquals(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED, typed.kind)
        assertNull(typed.providerDetail)

        val wrapped =
            ChatInferenceErrorClassifier.classifyMessage(
                "Agent loop failed: Monthly inference allowance exhausted.",
            )

        assertEquals(ChatInferenceErrorCategory.GENERIC, wrapped.category)
        assertEquals(ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED, wrapped.kind)
        assertNull(wrapped.providerDetail)
    }

    @Test
    fun `unknown errors classify generic without raw exception class names`() {
        val classified = ChatInferenceErrorClassifier.classify(RuntimeException())

        assertEquals(ChatInferenceErrorCategory.GENERIC, classified.category)
        assertEquals(ChatInferenceFailureKind.GENERIC, classified.kind)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `blank message maps to generic failure`() {
        val classified = ChatInferenceErrorClassifier.classifyMessage("   ")
        assertEquals(ChatInferenceErrorCategory.GENERIC, classified.category)
        assertEquals(ChatInferenceFailureKind.GENERIC, classified.kind)
    }

    @Test
    fun `stack trace content is not carried as provider detail`() {
        val classified =
            ChatInferenceErrorClassifier.classify(
                RuntimeException(
                    "Agent loop failed: Guardrail exceeded: model_api_retries_exhausted\n" +
                        "\tat com.example.Service.stream(Service.kt:973)\n" +
                        "Caused by: java.lang.IllegalStateException: hidden",
                ),
            )

        assertEquals(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, classified.category)
        assertEquals(ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED, classified.kind)
        assertNull(classified.providerDetail)
    }

    @Test
    fun `detects prompt too large from legacy wrapped error text`() {
        val legacy =
            "Sorry, something went wrong. Please try again.\n\n" +
                "Error: Agent loop failed: tier=pipeline, " +
                "reason=Projected prompt exceeds hard ceiling"

        val classified = ChatInferenceErrorClassifier.classifyMessage(legacy)

        assertEquals(ChatInferenceErrorCategory.PROMPT_TOO_LARGE, classified.category)
    }

    @ParameterizedTest
    @MethodSource("agentProducerMessageCases")
    fun `maps agent producer message formats`(
        producerMessage: String,
        expectedCategory: ChatInferenceErrorCategory,
    ) {
        val classified = ChatInferenceErrorClassifier.classify(RuntimeException(producerMessage))
        assertEquals(expectedCategory, classified.category)
    }

    companion object {
        @JvmStatic
        fun httpStatusCases(): List<Arguments> =
            listOf(
                Arguments.of(
                    "HTTP 401: Invalid API key",
                    "Invalid API key",
                    ChatInferenceErrorCategory.AUTH_FAILURE,
                ),
                Arguments.of(
                    "HTTP 403: Permission denied",
                    "Permission denied",
                    ChatInferenceErrorCategory.ACCESS_DENIED,
                ),
                Arguments.of(
                    "HTTP 404: Not Found",
                    "Not Found",
                    ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
                ),
                Arguments.of(
                    "HTTP 400: Invalid tool call in messages",
                    "Invalid tool call in messages",
                    ChatInferenceErrorCategory.INVALID_REQUEST,
                ),
                Arguments.of(
                    "HTTP 408: Request Timeout",
                    "Request Timeout",
                    ChatInferenceErrorCategory.TRANSPORT_FAILURE,
                ),
                Arguments.of(
                    "HTTP 502: Bad Gateway",
                    "Bad Gateway",
                    ChatInferenceErrorCategory.TRANSPORT_FAILURE,
                ),
                Arguments.of(
                    "HTTP 503: Service Unavailable",
                    "Service Unavailable",
                    ChatInferenceErrorCategory.TRANSPORT_FAILURE,
                ),
            )

        @JvmStatic
        fun agentProducerMessageCases(): List<Arguments> =
            listOf(
                Arguments.of(
                    "Guardrail exceeded: model_api_retries_exhausted",
                    ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
                ),
                Arguments.of(
                    "Compaction failed (tier=pipeline): Projected prompt 1 tokens exceeds hard ceiling 1 tokens",
                    ChatInferenceErrorCategory.PROMPT_TOO_LARGE,
                ),
                Arguments.of(
                    "Model API unavailable: HTTP 401: bad key (attempts=2)",
                    ChatInferenceErrorCategory.AUTH_FAILURE,
                ),
                Arguments.of(
                    "Model stopped before completion: max_tokens",
                    ChatInferenceErrorCategory.TOKEN_LIMIT,
                ),
                Arguments.of(
                    "Guardrail exceeded: max_tool_turns",
                    ChatInferenceErrorCategory.AGENT_LIMIT,
                ),
                Arguments.of(
                    "Invalid state transition from 'a' to 'b'",
                    ChatInferenceErrorCategory.AGENT_INTERNAL,
                ),
            )
    }
}
