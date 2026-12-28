package com.browntowndev.enclave.feature.settings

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
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, settingsFailureErrorType(IllegalStateException("boom")))
        assertEquals(OperationErrorType.HTTP_5XX, settingsFailureErrorType(IOException("disk gone")))
        assertNotEquals(OperationErrorType.UNKNOWN, settingsFailureErrorType(RuntimeException("x")))
    }
}
