package com.browntowndev.enclave.feature.history

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.CancellationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class HistoryFailureErrorTypeTest {
    @Test
    fun `provider causes keep the shared discovery mapping`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, historyFailureErrorType(ProvidedInferenceException.Unauthenticated()))
        assertEquals(OperationErrorType.RATE_LIMITED, historyFailureErrorType(ProvidedInferenceException.RateLimited()))
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            historyFailureErrorType(ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "catalog")),
        )
    }

    @Test
    fun `typed local causes map directly`() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, historyFailureErrorType(SocketTimeoutException("slow")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, historyFailureErrorType(UnknownHostException("dns")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, historyFailureErrorType(IllegalArgumentException("bad")))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, historyFailureErrorType(FileNotFoundException("missing")))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            historyFailureErrorType(IOException("No space left on device")),
        )
    }

    @Test
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, historyFailureErrorType(IllegalStateException("boom")))
        assertEquals(OperationErrorType.HTTP_5XX, historyFailureErrorType(IOException("disk gone")))
        assertNotEquals(OperationErrorType.UNKNOWN, historyFailureErrorType(RuntimeException("x")))
    }

    @Test
    fun `direct wrapper routes every history action as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()
        val operations =
            listOf(
                "chat.history.delete" to "Failed to delete chat",
                "chat.history.rename" to "Failed to rename chat",
                "chat.history.pin" to "Failed to update pin status",
            )

        operations.forEach { (operationName, devMessage) ->
            handler.handleHistoryFailure(
                operationName = operationName,
                userMessage = devMessage,
                cause = IllegalStateException("boom"),
                devMessage = devMessage,
            )
        }

        assertEquals(operations.map { it.first }, handler.handledOperationNames)
        assertEquals(List(operations.size) { FailureClassification.EXPECTED }, handler.handledClassifications)
        assertEquals(List(operations.size) { OperationErrorType.HTTP_5XX }, handler.handledRequests.map { it.errorType })
        assertEquals(operations.map { it.second }, handler.handledRequests.map { it.devMessage })
    }

    @Test
    fun `cancellation emits nothing through the direct wrapper`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleHistoryFailure(
            operationName = "chat.history.delete",
            userMessage = "Failed to delete chat",
            cause = CancellationException("cancelled"),
            devMessage = "Failed to delete chat",
        )

        assertTrue(handler.handledRequests.isEmpty())
    }
}
