package com.browntowndev.enclave.core.ui.error

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.telemetry.catalogFailureErrorType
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
 * Causes are matched across the whole cause chain.
 */
fun discoveryFailureErrorType(cause: Throwable): OperationErrorType =
    firstInChain(cause, ::discoveryNodeErrorType) ?: OperationErrorType.HTTP_5XX

/**
 * Combined discovery/local error type (ENC-1184): provider/catalog causes keep
 * the discovery mapping; everything else delegates to the local-signal table.
 * Shared dispatch for the Settings and Studio mappers, which both have this
 * exact two-way shape; Chat keeps its extended dispatch.
 */
fun discoveryOrLocalFailureErrorType(cause: Throwable): OperationErrorType =
    firstInChain(cause) { node -> discoveryNodeErrorType(node) ?: localNodeErrorType(node) }
        ?: typedSignalOperationErrorType(cause)
        ?: OperationErrorType.HTTP_5XX

/**
 * Local-signal error type (ENC-1184): the shared tail of the Settings and Chat
 * mappers. Typed local causes map directly; typed network/storage signals
 * delegate to the shared domain table; everything else falls back to the
 * concrete HTTP_5XX bucket so no caller emits UNKNOWN.
 * Causes are matched across the whole cause chain.
 */
fun localSignalFailureErrorType(cause: Throwable): OperationErrorType =
    firstInChain(cause, ::localNodeErrorType)
        ?: typedSignalOperationErrorType(cause)
        ?: OperationErrorType.HTTP_5XX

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

private fun localNodeErrorType(cause: Throwable): OperationErrorType? =
    when (cause) {
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
        is FileNotFoundException, is NoSuchElementException -> OperationErrorType.RESOURCE_NOT_FOUND
        else -> null
    }

private fun firstInChain(
    cause: Throwable,
    nodeErrorType: (Throwable) -> OperationErrorType?,
): OperationErrorType? {
    var current: Throwable? = cause
    // The seen set terminates cyclic cause chains.
    val seen = mutableSetOf<Throwable>()
    while (current != null && seen.add(current)) {
        nodeErrorType(current)?.let { return it }
        current = current.cause
    }
    return null
}
