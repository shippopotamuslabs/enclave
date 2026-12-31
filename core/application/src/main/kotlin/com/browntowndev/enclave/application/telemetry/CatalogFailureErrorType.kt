package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType

/** Maps a catalog error code onto its bounded telemetry error type. */
fun catalogFailureErrorType(errorCode: ApiModelCatalogErrorCode): OperationErrorType =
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
