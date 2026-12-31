package com.browntowndev.enclave.application.telemetry

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CatalogFailureErrorTypeTest {
    @Test
    fun `every catalog error code pins its bounded error type`() {
        // Expected types follow ApiModelCatalogErrorCode declaration order.
        val expectedTypes =
            listOf(
                OperationErrorType.AUTH_UNAUTHENTICATED,
                OperationErrorType.AUTH_NOT_ENTITLED,
                OperationErrorType.RATE_LIMITED,
                OperationErrorType.RESOURCE_NOT_FOUND,
                OperationErrorType.BYOK_VAULT_PROVIDER_UNSUPPORTED,
                OperationErrorType.AUTH_UNAUTHENTICATED,
                OperationErrorType.NETWORK_OFFLINE,
                OperationErrorType.HTTP_5XX,
                OperationErrorType.HTTP_4XX,
                OperationErrorType.HTTP_5XX,
                OperationErrorType.HTTP_5XX,
            )

        assertEquals(ApiModelCatalogErrorCode.entries.size, expectedTypes.size)
        assertEquals(
            ApiModelCatalogErrorCode.entries.zip(expectedTypes).toMap(),
            ApiModelCatalogErrorCode.entries.associateWith { catalogFailureErrorType(it) },
        )
    }
}
