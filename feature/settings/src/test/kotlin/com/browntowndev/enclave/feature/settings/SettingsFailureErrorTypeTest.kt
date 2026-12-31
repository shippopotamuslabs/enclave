package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class SettingsFailureErrorTypeTest {
    @Test
    fun `provider causes keep the discovery mapping`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, settingsFailureErrorType(ProvidedInferenceException.Unauthenticated()))
        assertEquals(OperationErrorType.RATE_LIMITED, settingsFailureErrorType(ProvidedInferenceException.RateLimited()))
        assertEquals(OperationErrorType.HTTP_5XX, settingsFailureErrorType(ProvidedInferenceException.Upstream(503, "upstream")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, settingsFailureErrorType(ProvidedInferenceException.StreamEndedUnexpectedly()))
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            discoveryFailureErrorType(ProvidedInferenceException.Unauthenticated()),
        )
    }

    @Test
    fun `typed local causes map directly`() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, settingsFailureErrorType(SocketTimeoutException("slow")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, settingsFailureErrorType(UnknownHostException("dns")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, settingsFailureErrorType(IllegalArgumentException("bad")))
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, settingsFailureErrorType(SecurityException("denied")))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, settingsFailureErrorType(FileNotFoundException("missing")))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            settingsFailureErrorType(IOException("No space left on device")),
        )
    }

    @Test
    fun `wrapped provider and catalog causes keep their mapping`() {
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            settingsFailureErrorType(RuntimeException("wrap", ProvidedInferenceException.Unauthenticated())),
        )
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            settingsFailureErrorType(RuntimeException("wrap", ProvidedInferenceException.RateLimited())),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            settingsFailureErrorType(RuntimeException("wrap", ProvidedInferenceException.Upstream(503, "upstream"))),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            settingsFailureErrorType(RuntimeException("wrap", ProvidedInferenceException.StreamEndedUnexpectedly())),
        )
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            settingsFailureErrorType(
                RuntimeException(
                    "wrap",
                    ApiModelCatalogException(ApiModelCatalogErrorCode.RATE_LIMITED, "catalog"),
                ),
            ),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            settingsFailureErrorType(
                RuntimeException(
                    "wrap",
                    ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "catalog"),
                ),
            ),
        )
    }

    @Test
    fun `wrapped typed local causes map directly`() {
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            settingsFailureErrorType(RuntimeException("wrap", IllegalArgumentException("bad"))),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            settingsFailureErrorType(RuntimeException("wrap", SecurityException("denied"))),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            settingsFailureErrorType(RuntimeException("wrap", FileNotFoundException("missing"))),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            settingsFailureErrorType(RuntimeException("wrap", NoSuchElementException("missing"))),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            settingsFailureErrorType(RuntimeException("wrap", SocketTimeoutException("slow"))),
        )
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            settingsFailureErrorType(RuntimeException("wrap", IOException("No space left on device"))),
        )
    }

    @Test
    fun `deeply wrapped causes map by the same branches`() {
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            settingsFailureErrorType(
                IllegalStateException("outer", IllegalStateException("inner", IllegalArgumentException("bad"))),
            ),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            settingsFailureErrorType(
                RuntimeException("outer", RuntimeException("inner", ProvidedInferenceException.Unauthenticated())),
            ),
        )
    }

    @Test
    fun `branch precedence holds across depth`() {
        val timeoutOverValidation =
            SocketTimeoutException("slow").apply { initCause(IllegalArgumentException("bad")) }
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            settingsFailureErrorType(RuntimeException("wrap", timeoutOverValidation)),
        )
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            settingsFailureErrorType(
                RuntimeException("wrap", IllegalArgumentException("bad", SecurityException("denied"))),
            ),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            settingsFailureErrorType(ProvidedInferenceException.Unauthenticated(SocketTimeoutException("slow"))),
        )
    }

    @Test
    fun `shallower local cause beats deeper illegal argument`() {
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            settingsFailureErrorType(SecurityException("denied", IllegalArgumentException("bad"))),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            settingsFailureErrorType(FileNotFoundException("missing").apply { initCause(IllegalArgumentException("bad")) }),
        )
    }

    @Test
    fun `cause cycle falls back to a concrete type`() {
        val first = RuntimeException("first")
        val second = IllegalStateException("second")
        first.initCause(second)
        second.initCause(first)
        assertEquals(OperationErrorType.HTTP_5XX, settingsFailureErrorType(first))
    }

    @Test
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, settingsFailureErrorType(IllegalStateException("boom")))
        assertEquals(OperationErrorType.HTTP_5XX, settingsFailureErrorType(IOException("disk gone")))
        assertNotEquals(OperationErrorType.UNKNOWN, settingsFailureErrorType(RuntimeException("x")))
    }
}
