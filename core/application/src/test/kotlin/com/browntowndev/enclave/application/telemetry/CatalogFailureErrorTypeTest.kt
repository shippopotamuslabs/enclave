package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CatalogFailureErrorTypeTest {
    @Test
    fun `every catalog error code pins its bounded error type`() {
        val expected =
            mapOf(
                ApiModelCatalogErrorCode.UNAUTHENTICATED to OperationErrorType.AUTH_UNAUTHENTICATED,
                ApiModelCatalogErrorCode.NOT_ENTITLED to OperationErrorType.AUTH_NOT_ENTITLED,
                ApiModelCatalogErrorCode.RATE_LIMITED to OperationErrorType.RATE_LIMITED,
                ApiModelCatalogErrorCode.CATALOG_NOT_CONFIGURED to OperationErrorType.RESOURCE_NOT_FOUND,
                ApiModelCatalogErrorCode.UNSUPPORTED_PROVIDER to OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                ApiModelCatalogErrorCode.INVALID_CREDENTIAL to OperationErrorType.AUTH_UNAUTHENTICATED,
                ApiModelCatalogErrorCode.NETWORK_ERROR to OperationErrorType.NETWORK_OFFLINE,
                ApiModelCatalogErrorCode.MALFORMED_RESPONSE to OperationErrorType.HTTP_5XX,
                ApiModelCatalogErrorCode.UPSTREAM_CLIENT_ERROR to OperationErrorType.HTTP_4XX,
                ApiModelCatalogErrorCode.UPSTREAM_SERVER_ERROR to OperationErrorType.HTTP_5XX,
                ApiModelCatalogErrorCode.UPSTREAM_ERROR to OperationErrorType.HTTP_5XX,
            )

        assertEquals(ApiModelCatalogErrorCode.entries.toSet(), expected.keys)
        expected.forEach { (code, errorType) ->
            assertEquals(
                errorType,
                catalogFailureErrorType(code),
                code.name,
            )
        }
    }
}
