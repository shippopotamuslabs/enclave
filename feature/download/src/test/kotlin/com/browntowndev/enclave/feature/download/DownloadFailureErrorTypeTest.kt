package com.browntowndev.enclave.feature.download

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

class DownloadFailureErrorTypeTest {
    @Test
    fun `provider causes keep the shared discovery mapping`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, downloadFailureErrorType(ProvidedInferenceException.Unauthenticated()))
        assertEquals(OperationErrorType.RATE_LIMITED, downloadFailureErrorType(ProvidedInferenceException.RateLimited()))
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            downloadFailureErrorType(ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "catalog")),
        )
    }

    @Test
    fun `typed local causes map directly`() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, downloadFailureErrorType(SocketTimeoutException("slow")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, downloadFailureErrorType(UnknownHostException("dns")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, downloadFailureErrorType(IllegalArgumentException("bad")))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, downloadFailureErrorType(FileNotFoundException("missing")))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            downloadFailureErrorType(IOException("No space left on device")),
        )
    }

    @Test
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, downloadFailureErrorType(Exception("Initialization failed")))
        assertEquals(OperationErrorType.HTTP_5XX, downloadFailureErrorType(IllegalStateException("boom")))
        assertNotEquals(OperationErrorType.UNKNOWN, downloadFailureErrorType(RuntimeException("x")))
    }

    @Test
    fun `direct wrapper routes download init failure as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleDownloadFailure(
            operationName = "model.download.init",
            userMessage = "Initialization failed",
            cause = Exception("Initialization failed"),
            devMessage = "App initialization failed",
        )

        val request = handler.handledRequests.single()
        assertEquals("model.download.init", request.operationName)
        assertEquals(FailureClassification.EXPECTED, request.classification)
        assertEquals(OperationErrorType.HTTP_5XX, request.errorType)
        assertEquals("App initialization failed", request.devMessage)
        assertEquals("Initialization failed", request.userMessage)
    }

    @Test
    fun `cancellation emits nothing through the direct wrapper`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleDownloadFailure(
            operationName = "model.download.init",
            userMessage = "Initialization failed",
            cause = CancellationException("cancelled"),
            devMessage = "App initialization failed",
        )

        assertTrue(handler.handledRequests.isEmpty())
    }
}
