package com.browntowndev.enclave.core.infrastructure.inference.telemetry

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind
import com.browntowndev.enclave.domain.model.error.AgentFailureException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import java.io.FileNotFoundException

/**
 * Bounded error type for a failed Rust-loop turn.
 *
 * Precedence: first catalog/provided cause in the causal chain, informative
 * event kind, informative wrapper kind, local signals, remaining kind,
 * HTTP_5XX. A kind is informative unless it is null, UNKNOWN, GENERIC, or
 * AGENT_INTERNAL; those defer to the next step. Unmappable failures fall
 * back to the concrete HTTP_5XX bucket so a failed turn never emits a
 * null/UNKNOWN type. This module cannot depend on
 * `:core:presentation:ui`, so the tables mirror `DiscoveryFailureErrorType`
 * there against the same domain helpers.
 */
internal fun inferenceFailureErrorType(
    failureKind: ChatInferenceFailureKind?,
    cause: Throwable?,
): OperationErrorType {
    val chain = cause?.causeChain().orEmpty()
    chain.firstOrNull { it is ApiModelCatalogException || it is ProvidedInferenceException }?.let { first ->
        return when (first) {
            is ApiModelCatalogException -> catalogFailureErrorType(first.errorCode)
            is ProvidedInferenceException -> providedInferenceErrorType(first)
            else -> OperationErrorType.HTTP_5XX
        }
    }
    return kindOrLocalFailureErrorType(failureKind, cause, chain)
}

private fun kindOrLocalFailureErrorType(
    failureKind: ChatInferenceFailureKind?,
    cause: Throwable?,
    chain: List<Throwable>,
): OperationErrorType {
    val wrapperKind = chain.filterIsInstance<AgentFailureException>().firstOrNull()?.kind
    val informativeEventKind = failureKind?.takeIf { it.isInformativeKind() }
    if (informativeEventKind != null) {
        return kindFailureErrorType(informativeEventKind)
    }
    val informativeWrapperKind = wrapperKind?.takeIf { it.isInformativeKind() }
    if (informativeWrapperKind != null) {
        return kindFailureErrorType(informativeWrapperKind)
    }
    if (cause != null) {
        localSignalFailureErrorType(cause)?.let { return it }
    }
    val remainingKind = failureKind ?: wrapperKind
    if (remainingKind != null) {
        return kindFailureErrorType(remainingKind)
    }
    return OperationErrorType.HTTP_5XX
}

private fun ChatInferenceFailureKind.isInformativeKind(): Boolean =
    this != ChatInferenceFailureKind.UNKNOWN &&
        this != ChatInferenceFailureKind.GENERIC &&
        this != ChatInferenceFailureKind.AGENT_INTERNAL

private fun Throwable.causeChain(): List<Throwable> {
    val chain = mutableListOf<Throwable>()
    val seen = mutableSetOf<Throwable>()
    var current: Throwable? = this
    while (current != null && seen.add(current)) {
        chain += current
        current = current.cause
    }
    return chain
}

private fun kindFailureErrorType(kind: ChatInferenceFailureKind): OperationErrorType =
    when (kind) {
        ChatInferenceFailureKind.RATE_LIMITED, ChatInferenceFailureKind.BUSY -> OperationErrorType.RATE_LIMITED
        ChatInferenceFailureKind.NETWORK_OFFLINE, ChatInferenceFailureKind.TRANSPORT_FAILURE ->
            OperationErrorType.NETWORK_OFFLINE
        ChatInferenceFailureKind.UNAUTHENTICATED,
        ChatInferenceFailureKind.AUTH_FAILURE,
        ChatInferenceFailureKind.CREDENTIAL_VAULT_REQUIRED,
        ChatInferenceFailureKind.BYOK_KEY_UNREADABLE,
        ChatInferenceFailureKind.BYOK_KEY_REJECTED,
        ChatInferenceFailureKind.DECRYPT_FAILURE,
        -> OperationErrorType.AUTH_UNAUTHENTICATED
        ChatInferenceFailureKind.ENTITLEMENT_REQUIRED,
        ChatInferenceFailureKind.ACCESS_DENIED,
        ChatInferenceFailureKind.KEY_NOT_PROVISIONED,
        -> OperationErrorType.AUTH_NOT_ENTITLED
        ChatInferenceFailureKind.ALLOWANCE_EXHAUSTED -> OperationErrorType.HTTP_4XX
        ChatInferenceFailureKind.ENDPOINT_NOT_FOUND,
        ChatInferenceFailureKind.PROVIDED_MODEL_NOT_FOUND,
        ChatInferenceFailureKind.BYOK_MODEL_NOT_FOUND,
        -> OperationErrorType.RESOURCE_NOT_FOUND
        ChatInferenceFailureKind.INVALID_REQUEST,
        ChatInferenceFailureKind.PROMPT_TOO_LARGE,
        ChatInferenceFailureKind.TOKEN_LIMIT,
        ChatInferenceFailureKind.AGENT_LIMIT,
        -> OperationErrorType.VALIDATION_FAILED
        ChatInferenceFailureKind.PROVIDER_UNAVAILABLE,
        ChatInferenceFailureKind.PROVIDER_UNAVAILABLE_RETRY_EXHAUSTED,
        ChatInferenceFailureKind.PROVIDED_UPSTREAM_ERROR,
        ChatInferenceFailureKind.BYOK_UPSTREAM_ERROR,
        ChatInferenceFailureKind.GENERIC,
        ChatInferenceFailureKind.UNKNOWN,
        ChatInferenceFailureKind.INTERRUPTED,
        ChatInferenceFailureKind.MODEL_STOPPED,
        ChatInferenceFailureKind.TOOL_BLOCKED,
        ChatInferenceFailureKind.AGENT_INTERNAL,
        -> OperationErrorType.HTTP_5XX
    }

private fun providedInferenceErrorType(cause: ProvidedInferenceException): OperationErrorType =
    when (cause) {
        is ProvidedInferenceException.StreamEndedUnexpectedly -> OperationErrorType.NETWORK_OFFLINE
        else ->
            OperationErrorType.fromHttpStatus(cause.httpStatus).takeIf { it != OperationErrorType.UNKNOWN }
                ?: OperationErrorType.HTTP_5XX
    }

private fun localSignalFailureErrorType(cause: Throwable): OperationErrorType? {
    for (current in cause.causeChain()) {
        val direct =
            when (current) {
                is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
                is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
                is FileNotFoundException, is NoSuchElementException -> OperationErrorType.RESOURCE_NOT_FOUND
                else -> null
            }
        if (direct != null) {
            return direct
        }
    }
    return typedSignalOperationErrorType(cause)
}

private fun catalogFailureErrorType(errorCode: ApiModelCatalogErrorCode): OperationErrorType =
    when (errorCode) {
        ApiModelCatalogErrorCode.UNAUTHENTICATED,
        ApiModelCatalogErrorCode.INVALID_CREDENTIAL,
        -> OperationErrorType.AUTH_UNAUTHENTICATED
        ApiModelCatalogErrorCode.NOT_ENTITLED -> OperationErrorType.AUTH_NOT_ENTITLED
        ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR -> OperationErrorType.HTTP_4XX
        ApiModelCatalogErrorCode.RATE_LIMITED -> OperationErrorType.RATE_LIMITED
        ApiModelCatalogErrorCode.NETWORK_ERROR -> OperationErrorType.NETWORK_OFFLINE
        ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR,
        ApiModelCatalogErrorCode.UPSTREAM_ERROR,
        ApiModelCatalogErrorCode.MALFORMED_RESPONSE,
        -> OperationErrorType.HTTP_5XX
        ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED -> OperationErrorType.RESOURCE_NOT_FOUND
        ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER -> OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED
    }
