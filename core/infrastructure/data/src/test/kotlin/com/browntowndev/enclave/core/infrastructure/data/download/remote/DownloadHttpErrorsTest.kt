package com.browntowndev.enclave.core.infrastructure.data.download.remote

import com.browntowndev.enclave.domain.model.error.FileDownloadException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class DownloadHttpErrorsTest {
    @Test
    fun isNonRetryable_returnsTrueFor404() {
        assertTrue(DownloadHttpErrors.isNonRetryable("HTTP 404: "))
    }

    @Test
    fun isNonRetryable_returnsTrueFor403() {
        assertTrue(DownloadHttpErrors.isNonRetryable("HTTP 403: Forbidden"))
    }

    @Test
    fun isNonRetryable_returnsFalseFor408And429() {
        assertFalse(DownloadHttpErrors.isNonRetryable("HTTP 408: Request Timeout"))
        assertFalse(DownloadHttpErrors.isNonRetryable("HTTP 429: Too Many Requests"))
    }

    @Test
    fun isNonRetryable_returnsTrueForIntegrityFailures() {
        assertTrue(DownloadHttpErrors.isNonRetryable("SHA-256 hash mismatch after download"))
        assertTrue(DownloadHttpErrors.isNonRetryable("Incomplete download"))
    }

    @Test
    fun isNonRetryable_returnsFalseFor5xxAndNull() {
        assertFalse(DownloadHttpErrors.isNonRetryable("HTTP 503: Service Unavailable"))
        assertFalse(DownloadHttpErrors.isNonRetryable(null))
        assertFalse(DownloadHttpErrors.isNonRetryable("Connection reset"))
    }

    @Test
    fun operationErrorType_mapsIntegrityAndHttpMessages() {
        assertEquals(
            OperationErrorType.SHA256_MISMATCH,
            DownloadHttpErrors.operationErrorType(DownloadHttpErrors.SHA256_MISMATCH_MESSAGE),
        )
        assertEquals(OperationErrorType.RATE_LIMITED, DownloadHttpErrors.operationErrorType("HTTP 429: Too Many Requests"))
        assertEquals(OperationErrorType.HTTP_4XX, DownloadHttpErrors.operationErrorType("HTTP 404: Not Found"))
        assertEquals(OperationErrorType.HTTP_5XX, DownloadHttpErrors.operationErrorType("HTTP 503: Service Unavailable"))
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, DownloadHttpErrors.operationErrorType("HTTP 408: Request Timeout"))
    }

    @Test
    fun operationErrorType_mapsUseCaseCollapseMarkersAndFinalizeMessages() {
        assertEquals(OperationErrorType.NETWORK_TIMEOUT, DownloadHttpErrors.operationErrorType("Download timed out: timeout"))
        assertEquals(OperationErrorType.NETWORK_OFFLINE, DownloadHttpErrors.operationErrorType("Connection reset: Broken pipe"))
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            DownloadHttpErrors.operationErrorType("No space left on device"),
        )
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, DownloadHttpErrors.operationErrorType("Asset not found: some-id"))
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            DownloadHttpErrors.operationErrorType("Missing required input for restore: target model id"),
        )
        assertEquals(OperationErrorType.UNKNOWN, DownloadHttpErrors.operationErrorType(null as String?))
        assertEquals(OperationErrorType.UNKNOWN, DownloadHttpErrors.operationErrorType("something else broke"))
    }

    @Test
    fun operationErrorType_prefersTypedThrowableSignalsInCauseChain() {
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            DownloadHttpErrors.operationErrorType(SocketTimeoutException("read timed out")),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            DownloadHttpErrors.operationErrorType(UnknownHostException("example.com")),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            DownloadHttpErrors.operationErrorType(FileDownloadException(null, SocketTimeoutException("t"))),
        )
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            DownloadHttpErrors.operationErrorType(FileDownloadException("No space left on device", IOException("No space left on device"))),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            DownloadHttpErrors.operationErrorType(FileDownloadException("HTTP 500: Internal Server Error")),
        )
        assertEquals(OperationErrorType.UNKNOWN, DownloadHttpErrors.operationErrorType(null as Throwable?))
    }

    @Test
    fun operationErrorType_appliesMessageMappingAcrossCauseChain() {
        // Outer message carries no signal; the HTTP status lives only on the cause.
        assertEquals(
            OperationErrorType.HTTP_5XX,
            DownloadHttpErrors.operationErrorType(
                FileDownloadException(null, IOException("HTTP 503: Service Unavailable")),
            ),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            DownloadHttpErrors.operationErrorType(
                FileDownloadException("download failed", IOException("Download timed out: read")),
            ),
        )
        assertEquals(
            OperationErrorType.SHA256_MISMATCH,
            DownloadHttpErrors.operationErrorType(
                FileDownloadException(null, IOException(DownloadHttpErrors.SHA256_MISMATCH_MESSAGE)),
            ),
        )
    }

    @Test
    fun operationErrorTypeOrFallback_throwable_keepsMappedTypeAndFallsBackWhenUnknown() {
        assertEquals(
            OperationErrorType.INSUFFICIENT_STORAGE,
            DownloadHttpErrors.operationErrorTypeOrFallback(
                IOException("No space left on device"),
                OperationErrorType.HTTP_5XX,
            ),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            DownloadHttpErrors.operationErrorTypeOrFallback(
                RuntimeException("boom"),
                OperationErrorType.HTTP_5XX,
            ),
        )
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            DownloadHttpErrors.operationErrorTypeOrFallback(
                RuntimeException("boom"),
                OperationErrorType.VALIDATION_FAILED,
            ),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            DownloadHttpErrors.operationErrorTypeOrFallback(
                null as Throwable?,
                OperationErrorType.HTTP_5XX,
            ),
        )
    }

    @Test
    fun operationErrorTypeOrFallback_message_keepsMappedTypeAndFallsBackWhenUnknown() {
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            DownloadHttpErrors.operationErrorTypeOrFallback(
                "HTTP 429: Too Many Requests",
                OperationErrorType.HTTP_5XX,
            ),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            DownloadHttpErrors.operationErrorTypeOrFallback(
                "something else broke",
                OperationErrorType.HTTP_5XX,
            ),
        )
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            DownloadHttpErrors.operationErrorTypeOrFallback(
                null as String?,
                OperationErrorType.VALIDATION_FAILED,
            ),
        )
    }

    @Test
    fun operationErrorType_typedCauseSignalBeatsOuterMessageSignal() {
        // Typed precedence preserved: a typed cause anywhere in the chain
        // wins over an outer message that would map by text.
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            DownloadHttpErrors.operationErrorType(
                FileDownloadException("HTTP 500: Internal Server Error", SocketTimeoutException("read timed out")),
            ),
        )
    }
}
