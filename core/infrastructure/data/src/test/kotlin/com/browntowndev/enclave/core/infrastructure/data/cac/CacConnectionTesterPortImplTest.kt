package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacConnectionTestRequest
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.FakeTelemetryEventPort
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcomeKind
import com.browntowndev.enclave.domain.util.SystemClock
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacConnectionTestResult
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ConnectException
import kotlin.system.measureTimeMillis

/**
 * ENC-387 taxonomy coverage for the connection tester against the scripted
 * interceptor stub (house pattern): one test per diagnostic case, including
 * a dashboard password rejected on /mcp and a slow throttled 401.
 */
class CacConnectionTesterPortImplTest {
    private val server = StubCacServer()
    private val settingsPort = FakeSettingsPort()
    private val credentialPort = FakeCacCredentialPort()
    private val telemetryEventPort = FakeTelemetryEventPort()
    private val tester =
        CacConnectionTesterPortImpl(
            client = CacMcpClient(server.okHttpClient),
            endpointResolver =
                CacEndpointResolver(
                    settingsPort,
                    credentialPort,
                    FirebaseIdTokenProvider { null },
                    CacGatewayUrlProvider { null },
                    CacDaemonOverrideProvider { null },
                ),
            loggingPort = FakeLoggingPort(),
            telemetryEventPort = telemetryEventPort,
            clock = SystemClock(),
        )

    private suspend fun seedStored(
        url: String = "https://daemon.example.com",
        password: String? = CAC_TEST_PASSWORD,
    ) {
        settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = url)))
        password?.let { credentialPort.saveCacMcpPassword(it) }
    }

    private fun enqueueEnvList() {
        server.enqueueToolText(
            requestId = 2,
            text = """[{"name":"stratum","status":"published","version":3},{"name":"default","status":"approved","version":1}]""",
        )
    }

    @Test
    fun `stored config handshake and env list succeed with environments`() =
        runTest {
            seedStored()
            server.enqueueHandshake()
            enqueueEnvList()

            val result = tester.testConnection(CacConnectionTestRequest())

            val success = result as CacConnectionTestResult.Success
            assertEquals(listOf("stratum", "default"), success.environments.map { it.name })
            assertEquals(null, success.diagnostic)
            assertEquals(3, server.requests.size)
            assertTrue(server.requests.all { it.authorization == "Bearer " + CAC_TEST_PASSWORD })
            assertTrue(server.requests.all { it.url == "https://daemon.example.com/mcp" })
        }

    @Test
    fun `draft url and entered password are used on the wire instead of stored values`() =
        runTest {
            seedStored(url = "https://stored.example.com", password = "stored-secret")
            server.enqueueHandshake()
            enqueueEnvList()

            val result =
                tester.testConnection(
                    CacConnectionTestRequest(url = "https://other.example.com", enteredPassword = "entered-secret"),
                )

            assertTrue(result is CacConnectionTestResult.Success)
            assertTrue(server.requests.all { it.url == "https://other.example.com/mcp" })
            assertTrue(server.requests.all { it.authorization == "Bearer entered-secret" })
        }

    @Test
    fun `blank draft fields fall back to stored config on the wire`() =
        runTest {
            seedStored()
            server.enqueueHandshake()
            enqueueEnvList()

            val result = tester.testConnection(CacConnectionTestRequest(url = " ", enteredPassword = " "))

            assertTrue(result is CacConnectionTestResult.Success)
            assertTrue(server.requests.all { it.url == "https://daemon.example.com/mcp" })
            assertTrue(server.requests.all { it.authorization == "Bearer " + CAC_TEST_PASSWORD })
        }

    @Test
    fun `dashboard password on mcp returning 401 maps to UNAUTHORIZED`() =
        runTest {
            seedStored(password = "dashboard-password")
            server.enqueue(StubResponse(code = 401))

            val result = tester.testConnection(CacConnectionTestRequest())

            assertEquals(
                CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                result,
            )
            assertEquals(1, server.requests.size)
        }

    @Test
    fun `slow throttled 401 still maps to UNAUTHORIZED`() =
        runTest {
            seedStored()
            server.enqueue(StubResponse(code = 401, delayMs = 1_500))

            val elapsed =
                measureTimeMillis {
                    assertEquals(
                        CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                        tester.testConnection(CacConnectionTestRequest()),
                    )
                }

            assertTrue(elapsed >= 1_400, "expected the delayed response to be awaited, elapsed: " + elapsed)
        }

    @Test
    fun `unreachable host maps to UNREACHABLE`() =
        runTest {
            seedStored()
            server.failure = ConnectException("Connection refused")

            val result = tester.testConnection(CacConnectionTestRequest())

            assertEquals(
                CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNREACHABLE),
                result,
            )
        }

    @Test
    fun `non-MCP answer maps to NOT_MCP_ENDPOINT`() =
        runTest {
            seedStored()
            server.enqueue(StubResponse(code = 200, body = "<html>not an mcp server</html>"))

            val result = tester.testConnection(CacConnectionTestRequest())

            assertEquals(
                CacConnectionTestResult.Failure(CacConnectionDiagnostic.NOT_MCP_ENDPOINT),
                result,
            )
        }

    @Test
    fun `http draft url maps to INVALID_URL without any http call`() =
        runTest {
            seedStored()

            val result = tester.testConnection(CacConnectionTestRequest(url = "http://daemon.example.com"))

            assertEquals(
                CacConnectionTestResult.Failure(CacConnectionDiagnostic.INVALID_URL),
                result,
            )
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `nothing configured maps to NOT_CONFIGURED without any http call`() =
        runTest {
            val result = tester.testConnection(CacConnectionTestRequest())

            assertEquals(
                CacConnectionTestResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED),
                result,
            )
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `env list failure after good handshake degrades to empty success`() =
        runTest {
            seedStored()
            server.enqueueHandshake()
            server.enqueueToolText(requestId = 2, text = "env boom", isError = true)

            val result = tester.testConnection(CacConnectionTestRequest())

            assertEquals(
                CacConnectionTestResult.Success(
                    environments = emptyList(),
                    diagnostic = CacConnectionDiagnostic.ENV_LIST_FAILED,
                ),
                result,
            )
        }

    @Test
    fun `successful connection test emits one SUCCESS operation outcome`() =
        runTest {
            seedStored()
            server.enqueueHandshake()
            enqueueEnvList()

            val result = tester.testConnection(CacConnectionTestRequest())

            assertTrue(result is CacConnectionTestResult.Success)
            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("cac.connection.test", outcome.operationName)
            assertEquals(OperationOutcomeKind.SUCCESS, outcome.outcome)
            assertEquals(null, outcome.failureClass)
            assertEquals(null, outcome.errorType)
        }

    @Test
    fun `unauthorized connection test emits one EXPECTED failure with bounded error type`() =
        runTest {
            seedStored(password = "dashboard-password")
            server.enqueue(StubResponse(code = 401))

            val result = tester.testConnection(CacConnectionTestRequest())

            assertEquals(
                CacConnectionTestResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                result,
            )
            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            val outcome = outcomes.single()
            assertEquals("cac.connection.test", outcome.operationName)
            assertEquals(OperationOutcomeKind.FAILURE, outcome.outcome)
            assertEquals(FailureClassification.EXPECTED, outcome.failureClass)
            assertEquals(OperationErrorType.AUTH_UNAUTHENTICATED, outcome.errorType)
            assertEquals("cac_connection_unauthorized", outcome.errorMessage)
        }

    @Test
    fun `env list degraded success emits SUCCESS not failure`() =
        runTest {
            seedStored()
            server.enqueueHandshake()
            server.enqueueToolText(requestId = 2, text = "env boom", isError = true)

            val result = tester.testConnection(CacConnectionTestRequest())

            assertTrue(result is CacConnectionTestResult.Success)
            val outcomes = telemetryEventPort.emittedOperationOutcomes
            assertEquals(1, outcomes.size)
            assertEquals(OperationOutcomeKind.SUCCESS, outcomes.single().outcome)
        }

    @Test
    fun `telemetry emit failure warns locally and still returns the result`() =
        runTest {
            val loggingPort = FakeLoggingPort()
            val failingTester =
                CacConnectionTesterPortImpl(
                    client = CacMcpClient(server.okHttpClient),
                    endpointResolver =
                        CacEndpointResolver(
                            settingsPort,
                            credentialPort,
                            FirebaseIdTokenProvider { null },
                            CacGatewayUrlProvider { null },
                            CacDaemonOverrideProvider { null },
                        ),
                    loggingPort = loggingPort,
                    telemetryEventPort = FakeTelemetryEventPort().apply { emitFailure = IllegalStateException("db exploded") },
                    clock = SystemClock(),
                )
            seedStored()
            server.enqueueHandshake()
            enqueueEnvList()

            val result = failingTester.testConnection(CacConnectionTestRequest())

            assertTrue(result is CacConnectionTestResult.Success)
            assertEquals(1, loggingPort.warningCalls.size)
        }

    @Test
    fun `malformed env list payload degrades to empty success`() =
        runTest {
            seedStored()
            server.enqueueHandshake()
            server.enqueueToolText(requestId = 2, text = "not json at all")

            val result = tester.testConnection(CacConnectionTestRequest())

            assertEquals(
                CacConnectionTestResult.Success(
                    environments = emptyList(),
                    diagnostic = CacConnectionDiagnostic.ENV_LIST_FAILED,
                ),
                result,
            )
        }
}
