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
 */
fun discoveryFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is ApiModelCatalogException -> catalogFailureErrorType(cause.errorCode)
        is ProvidedInferenceException.StreamEndedUnexpectedly -> OperationErrorType.NETWORK_OFFLINE
        is ProvidedInferenceException ->
            OperationErrorType.fromHttpStatus(cause.httpStatus).takeIf { it != OperationErrorType.UNKNOWN }
                ?: OperationErrorType.HTTP_5XX
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        else -> OperationErrorType.HTTP_5XX
    }

/**
 * Combined discovery/local error type (ENC-1184): provider/catalog causes keep
 * the discovery mapping; everything else delegates to the local-signal table.
 * Shared dispatch for the Settings and Studio mappers, which both have this
 * exact two-way shape; Chat keeps its extended dispatch.
 */
fun discoveryOrLocalFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is ApiModelCatalogException, is ProvidedInferenceException -> discoveryFailureErrorType(cause)
        else -> localSignalFailureErrorType(cause)
    }

/**
 * Local-signal error type (ENC-1184): the shared tail of the Settings and Chat
 * mappers. Typed local causes map directly; typed network/storage signals
 * delegate to the shared domain table; everything else falls back to the
 * concrete HTTP_5XX bucket so no caller emits UNKNOWN.
 */
fun localSignalFailureErrorType(cause: Throwable): OperationErrorType =
    when (cause) {
        is IllegalArgumentException -> OperationErrorType.VALIDATION_FAILED
        is SecurityException -> OperationErrorType.AUTH_UNAUTHENTICATED
        is FileNotFoundException, is NoSuchElementException -> OperationErrorType.RESOURCE_NOT_FOUND
        else -> typedSignalOperationErrorType(cause) ?: OperationErrorType.HTTP_5XX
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
