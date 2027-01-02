package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.application.port.repository.ApiModelCatalogErrorCode
import com.browntowndev.enclave.application.port.repository.ApiModelCatalogException
import com.browntowndev.enclave.application.usecase.share.ShareFailureException
import com.browntowndev.enclave.application.usecase.share.ShareFailureKind
import com.browntowndev.enclave.core.ui.error.discoveryFailureErrorType
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.error.ActiveModelConfigurationDecryptException
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ChatFailureErrorTypeTest {
    @Test
    fun `provider causes keep the shared discovery mapping`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, chatFailureErrorType(ProvidedInferenceException.Unauthenticated()))
        assertEquals(OperationErrorType.RATE_LIMITED, chatFailureErrorType(ProvidedInferenceException.RateLimited()))
        assertEquals(OperationErrorType.HTTP_5XX, chatFailureErrorType(ProvidedInferenceException.Upstream(503, "upstream")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, chatFailureErrorType(ProvidedInferenceException.StreamEndedUnexpectedly()))
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            chatFailureErrorType(
                ApiModelCatalogException(ApiModelCatalogErrorCode.UNAUTHENTICATED, "catalog"),
            ),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            discoveryFailureErrorType(ProvidedInferenceException.Unauthenticated()),
        )
    }

    @Test
    fun `typed local causes map directly`() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, chatFailureErrorType(SocketTimeoutException("slow")))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, chatFailureErrorType(UnknownHostException("dns")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, chatFailureErrorType(IllegalArgumentException("bad")))
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, chatFailureErrorType(SecurityException("denied")))
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, chatFailureErrorType(ActiveModelConfigurationDecryptException(ModelType.MAIN)))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, chatFailureErrorType(FileNotFoundException("missing")))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            chatFailureErrorType(IOException("No space left on device")),
        )
    }

    @Test
    fun `cac remote causes map by subtype`() {
        assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, chatFailureErrorType(CacRemoteException.Unauthorized))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, chatFailureErrorType(CacRemoteException.NotConfigured))
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, chatFailureErrorType(CacRemoteException.SessionGone("s1")))
        assertEquals(OperationErrorType.VALIDATION_FAILED, chatFailureErrorType(CacRemoteException.InvalidUrl))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, chatFailureErrorType(CacRemoteException.Unreachable()))
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, chatFailureErrorType(CacRemoteException.TransportIo(SocketTimeoutException("t"))))
        assertEquals(OperationErrorType.VALIDATION_FAILED, chatFailureErrorType(CacRemoteException.NotMcpEndpoint))
        assertEquals(OperationErrorType.HTTP_5XX, chatFailureErrorType(CacRemoteException.DaemonError("boom")))
    }

    @Test
    fun `share causes map by kind`() {
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            chatFailureErrorType(ShareFailureException(ShareFailureKind.SIGN_IN_REQUIRED, RuntimeException("x"))),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            chatFailureErrorType(ShareFailureException(ShareFailureKind.MESSAGE_NOT_FOUND, RuntimeException("x"))),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            chatFailureErrorType(ShareFailureException(ShareFailureKind.NETWORK, RuntimeException("x"))),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            chatFailureErrorType(ShareFailureException(ShareFailureKind.GENERIC, SocketTimeoutException("t"))),
        )
    }

    @Test
    fun `unmapped causes fall back to a concrete type, never UNKNOWN`() {
        assertEquals(OperationErrorType.HTTP_5XX, chatFailureErrorType(IllegalStateException("boom")))
        assertEquals(OperationErrorType.HTTP_5XX, chatFailureErrorType(IOException("disk gone")))
        assertNotEquals(OperationErrorType.UNKNOWN, chatFailureErrorType(RuntimeException("x")))
    }
}
