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
import java.util.UUID

/**
 * Pure type-based classifier for chat inference failures.
 *
 * Inspects exception types and structured status codes only; never parses
 * exception message text. Unrecognized failures collapse to [ChatInferenceFailureKind.UNKNOWN]
 * carrying a correlation reference for log matching.
 */
object ChatInferenceErrorClassifier {
    private const val MAX_CAUSE_CHAIN_DEPTH = 32

    data class Failure(
        val category: ChatInferenceErrorCategory,
        val kind: ChatInferenceFailureKind,
        val providerDetail: String? = null,
        val correlationId: String? = null,
    )

    fun newCorrelationId(): String {
        val hex = UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
        return "${hex.substring(0, 4)}-${hex.substring(4, 8)}"
    }

    fun classify(
        error: Throwable,
        correlationIdFactory: () -> String = ::newCorrelationId,
    ): Failure {
        val seen = mutableSetOf<Throwable>()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_CHAIN_DEPTH && seen.add(current)) {
            classifySingle(current)?.let { return it }
            current = current.cause
            depth++
        }
        return Failure(
            category = ChatInferenceErrorCategory.GENERIC,
            kind = ChatInferenceFailureKind.UNKNOWN,
            correlationId = correlationIdFactory(),
        )
    }

    private fun classifySingle(error: Throwable): Failure? =
        when (error) {
            is InferenceBusyException ->
                Failure(ChatInferenceErrorCategory.BUSY, ChatInferenceFailureKind.BUSY)
            is ActiveModelConfigurationDecryptException ->
                Failure(ChatInferenceErrorCategory.DECRYPT_FAILURE, ChatInferenceFailureKind.DECRYPT_FAILURE)
            is InferenceModelNotConfiguredException ->
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED)
            is ProvidedInferenceException -> classifyProvidedError(error)
            is InferenceIOException ->
                Failure(ChatInferenceErrorCategory.TRANSPORT_FAILURE, ChatInferenceFailureKind.NETWORK_OFFLINE)
            is AgentFailureException -> classifyAgentFailure(error)
            is UpstreamProviderException ->
                if (error.cause == null) {
                    Failure(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, ChatInferenceFailureKind.PROVIDER_UNAVAILABLE)
                } else {
                    null
                }
            else -> null
        }

    private fun classifyProvidedError(error: ProvidedInferenceException): Failure =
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
            is ProvidedInferenceException.Upstream -> classifyUpstreamStatus(error.status)
        }

    private fun classifyUpstreamStatus(status: Int): Failure =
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
                    correlationId = newCorrelationId(),
                )
        }

    private fun classifyAgentFailure(error: AgentFailureException): Failure =
        when (error.kind) {
            ChatInferenceFailureKind.PROMPT_TOO_LARGE ->
                Failure(ChatInferenceErrorCategory.PROMPT_TOO_LARGE, ChatInferenceFailureKind.PROMPT_TOO_LARGE)
            ChatInferenceFailureKind.AGENT_LIMIT ->
                Failure(ChatInferenceErrorCategory.AGENT_LIMIT, ChatInferenceFailureKind.AGENT_LIMIT)
            ChatInferenceFailureKind.TOKEN_LIMIT ->
                Failure(ChatInferenceErrorCategory.TOKEN_LIMIT, ChatInferenceFailureKind.TOKEN_LIMIT)
            ChatInferenceFailureKind.MODEL_STOPPED ->
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.MODEL_STOPPED)
            ChatInferenceFailureKind.AGENT_INTERNAL ->
                Failure(ChatInferenceErrorCategory.AGENT_INTERNAL, ChatInferenceFailureKind.AGENT_INTERNAL)
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
            ->
                Failure(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, error.kind)
            ChatInferenceFailureKind.TRANSPORT_FAILURE,
            ChatInferenceFailureKind.NETWORK_OFFLINE,
            ->
                Failure(ChatInferenceErrorCategory.TRANSPORT_FAILURE, error.kind)
            ChatInferenceFailureKind.UNKNOWN ->
                Failure(
                    category = ChatInferenceErrorCategory.GENERIC,
                    kind = ChatInferenceFailureKind.UNKNOWN,
                    correlationId = error.correlationId ?: newCorrelationId(),
                )
            else ->
                Failure(ChatInferenceErrorCategory.GENERIC, error.kind, correlationId = error.correlationId)
        }
}
