package com.browntowndev.enclave.presentation

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.ui.error.ViewModelOperationNames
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
import kotlin.coroutines.EmptyCoroutineContext

class AppFailureErrorTypeTest {
    @Test
    fun `provider causes keep the shared discovery mapping`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, appFailureErrorType(ProvidedInferenceException.Unauthenticated()))
        assertEquals(OperationErrorType.RATE_LIMITED, appFailureErrorType(ProvidedInferenceException.RateLimited()))
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            appFailureErrorType(ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "catalog")),
        )
    }

    @Test
    fun `typed local causes map directly`() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, appFailureErrorType(SocketTimeoutException("slow")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, appFailureErrorType(UnknownHostException("dns")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, appFailureErrorType(IllegalArgumentException("bad")))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, appFailureErrorType(FileNotFoundException("missing")))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            appFailureErrorType(IOException("No space left on device")),
        )
    }

    @Test
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, appFailureErrorType(IllegalStateException("boom")))
        assertEquals(OperationErrorType.HTTP_5XX, appFailureErrorType(IOException("disk gone")))
        assertNotEquals(OperationErrorType.UNKNOWN, appFailureErrorType(RuntimeException("x")))
    }

    @Test
    fun `launch wrapper routes every app operation as EXPECTED with mapped type`() {
        val handler = FakeViewModelErrorHandler()
        val operations =
            listOf(
                ViewModelOperationNames.AUTH_GOOGLE_SIGNIN to "Failed to sign in with Google",
                "vault.unlock" to "Failed to unlock vault",
                "vault.unlock.biometric" to "Failed to unlock vault with biometrics",
                ViewModelOperationNames.VAULT_CLOUD_ADOPT to "Failed to adopt cloud vault",
            )
        val cause = SocketTimeoutException("slow")

        operations.forEach { (operationName, devMessage) ->
            handler
                .appCoroutineExceptionHandler(operationName, devMessage, "Failed to unlock")
                .handleException(EmptyCoroutineContext, cause)
        }

        assertEquals(operations.map { it.first }, handler.handledOperationNames)
        assertEquals(List(operations.size) { FailureClassification.EXPECTED }, handler.handledClassifications)
        assertEquals(List(operations.size) { OperationErrorType.NETWORK_TIMEOUT }, handler.handledRequests.map { it.errorType })
        assertEquals(operations.map { it.second }, handler.handledRequests.map { it.devMessage })
    }

    @Test
    fun `exceptional wrapper keeps EXCEPTIONAL and adds the mapped type`() {
        val handler = FakeViewModelErrorHandler()

        handler.handleAppExceptionalFailure(
            operationName = "app.initialize",
            cause = IllegalStateException("boom"),
            devMessage = "Critical failure during app initialization",
            userMessage = MainViewModel.MODEL_INITIALIZATION_ERROR,
        )
        handler.handleAppExceptionalFailure(
            operationName = "app.initialize.models",
            cause = FileNotFoundException("models"),
            devMessage = "Failed to initialize models after vault unlock",
            userMessage = MainViewModel.MODEL_INITIALIZATION_ERROR,
        )

        assertEquals(listOf("app.initialize", "app.initialize.models"), handler.handledOperationNames)
        assertEquals(List(2) { FailureClassification.EXCEPTIONAL }, handler.handledClassifications)
        assertEquals(
            listOf(OperationErrorType.HTTP_5XX, OperationErrorType.RESOURCE_NOT_FOUND),
            handler.handledRequests.map { it.errorType },
        )
        assertEquals(
            listOf("Critical failure during app initialization", "Failed to initialize models after vault unlock"),
            handler.handledRequests.map { it.devMessage },
        )
    }

    @Test
    fun `cancellation emits nothing through either wrapper`() {
        val handler = FakeViewModelErrorHandler()

        handler
            .appCoroutineExceptionHandler("vault.unlock", "Failed to unlock vault", "Failed to unlock")
            .handleException(EmptyCoroutineContext, CancellationException("cancelled"))
        handler.handleAppExceptionalFailure(
            operationName = "app.initialize",
            cause = CancellationException("cancelled"),
            devMessage = "Critical failure during app initialization",
            userMessage = MainViewModel.MODEL_INITIALIZATION_ERROR,
        )

        assertTrue(handler.handledRequests.isEmpty())
    }
}
