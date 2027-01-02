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
import com.browntowndev.enclave.domain.util.telemetry.CorrelationIdGenerator

/**
 * Pure type-based classifier for chat inference failures.
 *
 * Inspects exception types and structured error codes only; never parses
 * exception message text or relies on HTTP status codes. Unrecognized failures
 * collapse to [ChatInferenceFailureKind.UNKNOWN] carrying a support correlation
 * ID from [CorrelationIdGenerator].
 */
object ChatInferenceErrorClassifier {
    private const val MAX_CAUSE_CHAIN_DEPTH = 32

    data class Failure(
        val category: ChatInferenceErrorCategory,
        val kind: ChatInferenceFailureKind,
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
                else -> classifySingle(current)?.let { return it }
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
            // Residual uncaught embedding-not-ready sites (ENC-1474): a missing
            // utility model or unsupported ABI is classifiable, never UNKNOWN.
            is EmbeddingModelNotReadyException ->
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.GENERIC)
            else -> null
        }

    private fun classifyProvidedError(
        error: ProvidedInferenceException,
    ): Failure? =
        when (error) {
            is ProvidedInferenceException.Unauthenticated ->
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.UNAUTHENTICATED)
            is ProvidedInferenceException.EntitlementRequired ->
                Failure(ChatInferenceErrorCategory.ACCESS_DENIED, ChatInferenceFailureKind.ENTITLEMENT_REQUIRED)
            is ProvidedInferenceException.KeyNotProvisioned ->
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.KEY_NOT_PROVISIONED)
            is ProvidedInferenceException.AllowanceExhausted ->
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED)
            is ProvidedInferenceException.RateLimited ->
                Failure(ChatInferenceErrorCategory.RATE_LIMITED, ChatInferenceFailureKind.RATE_LIMITED)
            is ProvidedInferenceException.StreamEndedUnexpectedly ->
                Failure(ChatInferenceErrorCategory.TRANSPORT_FAILURE, ChatInferenceFailureKind.TRANSPORT_FAILURE)
            is ProvidedInferenceException.Upstream -> classifyProvidedCode(error.code)
        }

    private fun classifyProvidedCode(code: String): Failure? = PROVIDED_CODE_FAILURES[code]

    private val PROVIDED_CODE_FAILURES: Map<String, Failure> =
        mapOf(
            "provided_model_not_found" to
                Failure(ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND, ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND),
            "model_not_in_catalog" to
                Failure(ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND, ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND),
            "byok_model_not_found" to
                Failure(ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND, ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND),
            "provided_key_not_provisioned" to
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.KEY_NOT_PROVISIONED),
            "key_not_provisioned" to
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.KEY_NOT_PROVISIONED),
            "byok_key_unreadable" to
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.BYOK_KEY_UNREADABLE),
            "byok_key_rejected" to
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.BYOK_KEY_REJECTED),
            "provided_upstream_error" to
                Failure(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR),
            "upstream_error" to
                Failure(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR),
            "byok_upstream_error" to
                Failure(ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE, ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR),
            "entitlement_required" to
                Failure(ChatInferenceErrorCategory.ACCESS_DENIED, ChatInferenceFailureKind.ENTITLEMENT_REQUIRED),
            "allowance_exceeded" to
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED),
            "allowance_exhausted" to
                Failure(ChatInferenceErrorCategory.GENERIC, ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED),
            "invalid_request" to
                Failure(ChatInferenceErrorCategory.INVALID_REQUEST, ChatInferenceFailureKind.INVALID_REQUEST),
            "credential_not_found" to
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED),
            "unauthenticated" to
                Failure(ChatInferenceErrorCategory.AUTH_FAILURE, ChatInferenceFailureKind.UNAUTHENTICATED),
            "rate_limited" to
                Failure(ChatInferenceErrorCategory.RATE_LIMITED, ChatInferenceFailureKind.RATE_LIMITED),
            "method_not_allowed" to
                Failure(ChatInferenceErrorCategory.INVALID_REQUEST, ChatInferenceFailureKind.INVALID_REQUEST),
            "internal" to
                Failure(ChatInferenceErrorCategory.AGENT_INTERNAL, ChatInferenceFailureKind.AGENT_INTERNAL),
            "gateway_image_unresolved" to
                Failure(ChatInferenceErrorCategory.INVALID_REQUEST, ChatInferenceFailureKind.INVALID_REQUEST),
        )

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
            ChatInferenceFailureKind.KEY_NOT_PROVISIONED to ChatInferenceErrorCategory.GENERIC,
            ChatInferenceFailureKind.ACCESS_DENIED to ChatInferenceErrorCategory.ACCESS_DENIED,
            ChatInferenceFailureKind.RATE_LIMITED to ChatInferenceErrorCategory.RATE_LIMITED,
            ChatInferenceFailureKind.ENDPOINT_NOT_FOUND to ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
            ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND to ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
            ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND to ChatInferenceErrorCategory.ENDPOINT_NOT_FOUND,
            ChatInferenceFailureKind.BYOK_KEY_UNREADABLE to ChatInferenceErrorCategory.AUTH_FAILURE,
            ChatInferenceFailureKind.BYOK_KEY_REJECTED to ChatInferenceErrorCategory.AUTH_FAILURE,
            ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR to ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR to ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE to ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED to ChatInferenceErrorCategory.PROVIDER_UNAVAILABLE,
            ChatInferenceFailureKind.NETWORK_OFFLINE to ChatInferenceErrorCategory.TRANSPORT_FAILURE,
            ChatInferenceFailureKind.TRANSPORT_FAILURE to ChatInferenceErrorCategory.TRANSPORT_FAILURE,
            ChatInferenceFailureKind.INTERRUPTED to ChatInferenceErrorCategory.GENERIC,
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
