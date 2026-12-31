package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.typedSignalOperationErrorType
import java.io.FileNotFoundException

/**
 * Discovery error type (ENC-1171, hoisted ENC-1184): catalog failures map by code;
 * provided-inference failures keep their HTTP mapping. Never UNKNOWN: discovery has
 * no generic bucket, so unmappable causes fall back to a concrete type
 * (blank-credential validation, stream EOF as offline, everything else as upstream 5xx).
 * Shared by Settings and Chat so the provider/catalog table has one home.
 *
 * Cause depth (ENC-1219): every branch considers the whole cause chain, the same
 * depth rule the typed network/storage signals already used. The first (shallowest)
 * matching node wins within a branch group, and the existing branch precedence is
 * preserved across depth: provider/catalog and direct local signals anywhere in the
 * chain beat typed network/storage signals anywhere in the chain. Unwrapped
 * (top-level) causes map exactly as before.
 */
fun discoveryFailureErrorType(cause: Throwable): OperationErrorType =
    firstInChain(cause, ::discoveryNodeErrorType) ?: OperationErrorType.HTTP_5XX

/**
 * Combined discovery/local error type (ENC-1184): provider/catalog causes keep
 * the discovery mapping; everything else delegates to the local-signal table.
 * Shared dispatch for the Settings and Studio mappers, which both have this
 * exact two-way shape; Chat keeps its extended dispatch. Same whole-chain depth
 * rule as [discoveryFailureErrorType] (ENC-1219).
 */
fun discoveryOrLocalFailureErrorType(cause: Throwable): OperationErrorType =
    firstInChain(cause, ::discoveryNodeErrorType)
        ?: firstInChain(cause, ::localNodeErrorType)
        ?: typedSignalOperationErrorType(cause)
        ?: OperationErrorType.HTTP_5XX

/**
 * Local-signal error type (ENC-1184): the shared tail of the Settings and Chat
 * mappers. Typed local causes map directly; typed network/storage signals
 * delegate to the shared domain table; everything else falls back to the
 * concrete HTTP_5XX bucket so no caller emits UNKNOWN. Same whole-chain depth
 * rule as [discoveryFailureErrorType] (ENC-1219): direct local signals anywhere
 * in the chain beat typed network/storage signals anywhere in the chain.
 */
fun localSignalFailureErrorType(cause: Throwable): OperationErrorType =
    firstInChain(cause, ::localNodeErrorType)
        ?: typedSignalOperationErrorType(cause)
        ?: OperationErrorType.HTTP_5XX

/** Per-node discovery mapping, or null when this node carries no discovery signal. */
private fun discoveryNodeErrorType(cause: Throwable): OperationErrorType? =
    when (cause) {
        is ApiModelCatalogException -> catalogFailureErrorType(cause.errorCode)
        is ProvidedInferenceException.StreamEndedUnexpectedly -> OperationErrorType.NETWORK_OFFLINE
        is ProvidedInferenceException ->
            OperationErrorType.fromHttpStatus(cause.httpStatus).takeIf { it != OperationErrorType.UNKNOWN }
                ?: OperationErrorType.HTTP_5XX
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        else -> null
    }

/** Per-node direct local mapping, or null when this node carries no direct local signal. */
private fun localNodeErrorType(cause: Throwable): OperationErrorType? =
    when (cause) {
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
        is FileNotFoundException, is NoSuchElementException -> OperationErrorType.RESOURCE_NOT_FOUND
        else -> null
    }

/**
 * First non-null per-node mapping walking the cause chain from the head,
 * cycle-safe (same guard as `typedSignalOperationErrorType`). Returns null when
 * no node in the chain carries the group's signal.
 */
private fun firstInChain(
    cause: Throwable,
    nodeErrorType: (Throwable) -> OperationErrorType?,
): OperationErrorType? {
    var current: Throwable? = cause
    val seen = mutableSetOf<Throwable>()
    while (current != null && seen.add(current)) {
        nodeErrorType(current)?.let { return it }
        current = current.cause
    }
    return null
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
