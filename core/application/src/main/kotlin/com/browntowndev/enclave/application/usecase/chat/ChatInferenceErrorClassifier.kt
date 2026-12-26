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
import com.browntowndev.enclave.domain.model.inference.ModelApiTransportHeuristics
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator

/**
 * Pure type-based classifier for chat inference failures.
 *
 * Inspects exception types and structured status codes only; never parses
 * exception message text. Unrecognized failures collapse to [ChatInferenceFailureKind.UNKNOWN]
 * carrying a support correlation ID from [CorrelationIdGenerator].
 */
object ChatInferenceErrorClassifier {
    private const val MAX_CAUSE_CHAIN_DEPTH = 32

    data class Failure(
        val category: ChatInferenceErrorCategory,
        val kind: ChatInferenceFailureKind,
        val providerDetail: String? = null,
        val correlationId: String? = null,
    )

    fun classify(
        error: Throwable,
        correlationIdFactory: () -> String = CorrelationIdGenerator::generate,
    ): Failure {
        val seen = mutableSetOf<Throwable>()
        var fallback: Failure? = null
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_CHAIN_DEPTH && seen.add(current)) {
            when (current) {
                is UpstreamProviderException -> {
                    fallback =
                        fallback ?: Failure(
                            category = ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
                            kind = ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
                        )
                }
                is AgentFailureException -> {
                    if (current.kind in FALLBACK_AGENT_KINDS && current.cause != null) {
                        fallback =
                            fallback ?: Failure(
                                category = categoryForKind(current.kind),
                                kind = current.kind,
                                correlationId = current.correlationId,
                            )
                    } else {
                        return failureForAgentKind(current.kind, current.correlationId, correlationIdFactory)
                    }
                }
                else -> classifySingle(current, correlationIdFactory)?.let { return it }
            }
            current = current.cause
            depth++
        }
        return resolveFallback(fallback, correlationIdFactory)
    }

    private fun resolveFallback(
        fallback: Failure?,
        correlationIdFactory: () -> String,
    ): Failure {
        val pending =
            fallback ?: return Failure(
                category = ChatInferenceErrorCategory.GENERIC,
                kind = ChatInferenceFailureKind.UNKNOWN,
                correlationId = correlationIdFactory(),
            )
        return if (pending.kind == ChatInferenceFailureKind.UNKNOWN && pending.correlationId == null) {
            pending.copy(correlationId = correlationIdFactory())
        } else {
            pending
        }
    }

    private fun classifySingle(
        error: Throwable,
        correlationIdFactory: () -> String,
    ): Failure? =
        when (error) {
            is InferenceBusyException ->
                Failure(ChatInferenceErrorCategory.BUSY, ChatInferenceFailureKind.BUSY)
            is ActiveModelConfigurationDecryptException ->
                Failure(ChatInferenceErrorCategory.DECRYPT_FAILURE, ChatInferenceFailureKind.DECRYPT_FAILURE)
            is InferenceModelNotConfiguredException ->
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED)
            is ProvidedInferenceException -> classifyProvidedError(error, correlationIdFactory)
            is InferenceIOException ->
                Failure(ChatInferenceErrorCategory.TRANSPORT_FAILURE, ChatInferenceFailureKind.NETWORK_OFFLINE)
            else -> null
        }

    private fun classifyProvidedError(
        error: ProvidedInferenceException,
        correlationIdFactory: () -> String,
    ): Failure =
        when (error) {
            is ProvidedInferenceException.Unauthenticated ->
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.UNAUTHENTICATED)
            is ProvidedInferenceException.EntitlementRequired ->
                Failure(ChatInferenceErrorCategory.ACCESS_DENIED, ChatInferenceFailureKind.ENTITLEMENT_REQUIRED)
            is ProvidedInferenceException.AllowanceExhausted ->
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED)
            is ProvidedInferenceException.RateLimited ->
                Failure(ChatInferenceErrorCategory.RATE_LIMITED, ChatInferenceFailureKind.RATE_LIMITED)
            is ProvidedInferenceException.StreamEndedUnexpectedly ->
                Failure(ChatInferenceErrorCategory.TRANSPORT_FAILURE, ChatInferenceFailureKind.TRANSPORT_FAILURE)
            is ProvidedInferenceException.Upstream -> classifyUpstreamStatus(error.status, correlationIdFactory)
        }

    private fun classifyUpstreamStatus(
        status: Int,
        correlationIdFactory: () -> String,
    ): Failure =
        when (status) {
            ModelApiTransportHeuristics.HTTP_UNAUTHORIZED ->
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.AUTH_FAILURE)
            ModelApiTransportHeuristics.HTTP_FORBIDDEN ->
                Failure(ChatInferenceErrorCategory.ACCESS_DENIED, ChatInferenceFailureKind.ACCESS_DENIED)
            ModelApiTransportHeuristics.HTTP_NOT_FOUND ->
                Failure(ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND, ChatInferenceFailureKind.ENDPOINT_NOT_FOUND)
            ModelApiTransportHeuristics.HTTP_TOO_MANY_REQUESTS ->
                Failure(ChatInferenceErrorCategory.RATE_LIMITED, ChatInferenceFailureKind.RATE_LIMITED)
            ModelApiTransportHeuristics.HTTP_BAD_REQUEST ->
                Failure(ChatInferenceErrorCategory.INVALID_REQUEST, ChatInferenceFailureKind.INVALID_REQUEST)
            ModelApiTransportHeuristics.HTTP_REQUEST_TIMEOUT,
            ModelApiTransportHeuristics.HTTP_BAD_GATEWAY,
            ModelApiTransportHeuristics.HTTP_SERVICE_UNAVAILABLE,
            ModelApiTransportHeuristics.HTTP_GATEWAY_TIMEOUT,
            ->
                Failure(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, ChatInferenceFailureKind.PROVIDER_UNAVAILABLE)
            else ->
                Failure(
                    category = ChatInferenceErrorCategory.GENERIC,
                    kind = ChatInferenceFailureKind.UNKNOWN,
                    correlationId = correlationIdFactory(),
                )
        }

    private fun failureForAgentKind(
        kind: ChatInferenceFailureKind,
        existingCorrelationId: String?,
        correlationIdFactory: () -> String,
    ): Failure =
        Failure(
            category = categoryForKind(kind),
            kind = kind,
            correlationId =
                if (kind == ChatInferenceFailureKind.UNKNOWN) {
                    existingCorrelationId ?: correlationIdFactory()
                } else {
                    existingCorrelationId
                },
        )

    internal fun categoryForKind(kind: ChatInferenceFailureKind): ChatInferenceErrorCategory =
        CATEGORY_BY_KIND.getValue(kind)

    private val CATEGORY_BY_KIND: Map<ChatInferenceFailureKind, ChatInferenceErrorCategory> =
        mapOf(
            ChatInferenceFailureKind.GENERIC to ChatInferenceErrorCategory.GENERIC,
            ChatInferenceFailureKind.UNKNOWN to ChatInferenceErrorCategory.GENERIC,
            ChatInferenceFailureKind.MODEL_STOPPED to ChatInferenceErrorCategory.GENERIC,
            ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED to ChatInferenceErrorCategory.GENERIC,
            ChatInferenceFailureKind.TOOL_BLOCKED to ChatInferenceErrorCategory.GENERIC,
            ChatInferenceFailureKind.PROMPT_TOO_LARGE to ChatInferenceErrorCategory.PROMPT_TOO_LARGE,
            ChatInferenceFailureKind.BUSY to ChatInferenceErrorCategory.BUSY,
            ChatInferenceFailureKind.DECRYPT_FAILURE to ChatInferenceErrorCategory.DECRYPT_FAILURE,
            ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED to ChatInferenceErrorCategory.AUTH_FAILURE,
            ChatInferenceFailureKind.UNAUTHENTICATED to ChatInferenceErrorCategory.AUTH_FAILURE,
            ChatInferenceFailureKind.AUTH_FAILURE to ChatInferenceErrorCategory.AUTH_FAILURE,
            ChatInferenceFailureKind.ENTITLEMENT_REQUIRED to ChatInferenceErrorCategory.ACCESS_DENIED,
            ChatInferenceFailureKind.ACCESS_DENIED to ChatInferenceErrorCategory.ACCESS_DENIED,
            ChatInferenceFailureKind.RATE_LIMITED to ChatInferenceErrorCategory.RATE_LIMITED,
            ChatInferenceFailureKind.ENDPOINT_NOT_FOUND to ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE to ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED to ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.NETWORK_OFFLINE to ChatInferenceErrorCategory.TRANSPORT_FAILURE,
            ChatInferenceFailureKind.TRANSPORT_FAILURE to ChatInferenceErrorCategory.TRANSPORT_FAILURE,
            ChatInferenceFailureKind.INVALID_REQUEST to ChatInferenceErrorCategory.INVALID_REQUEST,
            ChatInferenceFailureKind.AGENT_LIMIT to ChatInferenceErrorCategory.AGENT_LIMIT,
            ChatInferenceFailureKind.TOKEN_LIMIT to ChatInferenceErrorCategory.TOKEN_LIMIT,
            ChatInferenceFailureKind.AGENT_INTERNAL to ChatInferenceErrorCategory.AGENT_INTERNAL,
        )

    private val FALLBACK_AGENT_KINDS =
        setOf(
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
            ChatInferenceFailureKind.UNKNOWN,
        )
}
