package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.core.testing.FakeTelemetry
import com.browntowndev.enclave.core.testing.withRecordingDebugLog
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.error.UpstreamProviderException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import java.io.FileNotFoundException
import java.net.SocketTimeoutException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ToolOutcomeTelemetryTest {
    // ENC-315: a failed tool-outcome emit is surfaced once, never swallowed.
    @Test
    fun `emit failure warns through DebugLog exactly once`() =
        runTest {
            withRecordingDebugLog { logging ->
                val telemetry =
                    FakeTelemetry().apply { emitFailure = IllegalStateException("db exploded") }

                telemetry.emitToolExecutionOutcome(
                    startedAtMs = 0L,
                    toolName = "web_search",
                    success = false,
                )

                assertEquals(1, logging.warningCalls.size)
                assertEquals("ToolOutcomeTelemetry", logging.warningCalls.single().first)
                assertTrue(
                    logging.warningCalls
                        .single()
                        .second
                        .contains("db exploded"),
                )
            }
        }

    // ENC-843: the caller's typed error signal reaches the emitted outcome.
    @Test
    fun `error type passes through to the emitted tool outcome`() =
        runTest {
            val telemetry = FakeTelemetry()

            telemetry.emitToolExecutionOutcome(
                startedAtMs = 0L,
                toolName = "web_search",
                success = false,
                errorType = OperationErrorType.NETWORK_OFFLINE,
            )

            val outcome = telemetry.emittedEvents.filterIsInstance<ToolOutcome>().single()
            assertEquals(OperationErrorType.NETWORK_OFFLINE, outcome.errorType)
            assertEquals(com.browntowndev.enclave.domain.model.telemetry.FailureClassification.EXPECTED, outcome.effectiveFailureClass)
        }

    @Test
    fun `error-coded results indicate failure and extract the code`() {
        val resultJson = """{"error":"cac_unauthorized","message":"Tell the user"}"""

        assertTrue(toolResultIndicatesFailure(resultJson))
        assertEquals("cac_unauthorized", toolResultErrorMessage(resultJson))
    }

    @Test
    fun `success false results still indicate failure`() {
        assertTrue(toolResultIndicatesFailure("""{"success":false,"error":"boom"}"""))
    }

    @Test
    fun `plain and null-error results do not indicate failure`() {
        assertTrue(!toolResultIndicatesFailure("""{"ok":true,"count":2}"""))
        assertTrue(!toolResultIndicatesFailure("""{"error":null}"""))
    }

    // ENC-1186: exception kinds pin their bounded error type.
    @Test
    fun `tool exception kinds pin their bounded error type`() {
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            toolExceptionErrorType(IllegalArgumentException("bad args")),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            toolExceptionErrorType(SecurityException("denied")),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            toolExceptionErrorType(FileNotFoundException("missing")),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            toolExceptionErrorType(RuntimeException(SocketTimeoutException("timed out"))),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            toolExceptionErrorType(IllegalStateException("boom")),
        )
    }

    @Test
    fun `typed tool exceptions keep their provider and upstream mapping`() {
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            toolExceptionErrorType(
                UpstreamProviderException("timed out", SocketTimeoutException("timed out")),
            ),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            toolExceptionErrorType(UpstreamProviderException("offline")),
        )
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            toolExceptionErrorType(
                ProvidedSearchProxyException(ProvidedSearchProxyException.CODE_RATE_LIMITED, "slow down"),
            ),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            toolExceptionErrorType(ProvidedInferenceException.Unauthenticated()),
        )
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            toolExceptionErrorType(CacRemoteException.Unauthorized),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            toolExceptionErrorType(CacRemoteException.Unreachable()),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            toolExceptionErrorType(CacRemoteException.NotConfigured),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            toolExceptionErrorType(CacRemoteException.TransportIo()),
        )
        assertEquals(
            OperationErrorType.NETWORK_TIMEOUT,
            toolExceptionErrorType(CacRemoteException.TransportIo(SocketTimeoutException("timed out"))),
        )
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            toolExceptionErrorType(CacRemoteException.NotMcpEndpoint),
        )
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            toolExceptionErrorType(CacRemoteException.InvalidUrl),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            toolExceptionErrorType(CacRemoteException.DaemonError("boom")),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            toolExceptionErrorType(CacRemoteException.SessionGone("session-1")),
        )
    }

    // ENC-1186: every CAC soft-failure code pins its closest bounded type.
    @Test
    fun `every cac soft failure code pins its bounded error type`() {
        val expected =
            mapOf(
                CacToolErrorCode.NO_ACTIVE_CODING_SESSION to OperationErrorType.RESOURCE_NOT_FOUND,
                CacToolErrorCode.CODING_SESSION_PROVISIONING to OperationErrorType.HTTP_5XX,
                CacToolErrorCode.INVALID_PATH to OperationErrorType.VALIDATION_FAILED,
                CacToolErrorCode.CODING_DAEMON_ERROR to OperationErrorType.HTTP_5XX,
                CacToolErrorCode.CAC_NOT_CONFIGURED to OperationErrorType.RESOURCE_NOT_FOUND,
                CacToolErrorCode.INVALID_ARGUMENT to OperationErrorType.VALIDATION_FAILED,
                CacToolErrorCode.CAC_UNAUTHORIZED to OperationErrorType.AUTH_UNAUTHENTICATED,
                CacToolErrorCode.CAC_UNREACHABLE to OperationErrorType.NETWORK_OFFLINE,
                CacToolErrorCode.CAC_INVALID_CONFIGURATION to OperationErrorType.VALIDATION_FAILED,
                CacToolErrorCode.CHECKPOINT_EXPIRED to OperationErrorType.RESOURCE_NOT_FOUND,
                CacToolErrorCode.CHECKPOINT_RESTORE_FAILED to OperationErrorType.HTTP_5XX,
            )

        assertEquals(CacToolErrorCode.entries.toSet(), expected.keys)
        expected.forEach { (code, errorType) ->
            assertEquals(errorType, toolSoftFailureErrorType(code.code), code.name)
        }
    }

    @Test
    fun `provided proxy and literal soft failure codes pin their bounded error type`() {
        assertEquals(
            OperationErrorType.AUTH_UNAUTHENTICATED,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_UNAUTHENTICATED),
        )
        assertEquals(
            OperationErrorType.AUTH_NOT_ENTITLED,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_ENTITLEMENT_REQUIRED),
        )
        assertEquals(
            OperationErrorType.RATE_LIMITED,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_RATE_LIMITED),
        )
        assertEquals(
            OperationErrorType.HTTP_4XX,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_ALLOWANCE_EXHAUSTED),
        )
        assertEquals(
            OperationErrorType.VALIDATION_FAILED,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_INVALID_REQUEST),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_NOT_CONFIGURED),
        )
        assertEquals(
            OperationErrorType.RESOURCE_NOT_FOUND,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_CREDENTIAL_NOT_FOUND),
        )
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_NETWORK_ERROR),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            toolSoftFailureErrorType(ProvidedSearchProxyException.CODE_UPSTREAM_ERROR),
        )
        assertEquals(OperationErrorType.RESOURCE_NOT_FOUND, toolSoftFailureErrorType("unsupported"))
        assertEquals(OperationErrorType.VALIDATION_FAILED, toolSoftFailureErrorType("url_not_allowed"))
        assertEquals(
            OperationErrorType.NETWORK_OFFLINE,
            toolSoftFailureErrorType("Network error: Service Unavailable"),
        )
        assertEquals(
            OperationErrorType.HTTP_5XX,
            toolSoftFailureErrorType("No image generation provider assigned"),
        )
        assertEquals(OperationErrorType.HTTP_5XX, toolSoftFailureErrorType(null))
        assertEquals(OperationErrorType.HTTP_5XX, toolSoftFailureErrorType("something_new"))
    }

}
