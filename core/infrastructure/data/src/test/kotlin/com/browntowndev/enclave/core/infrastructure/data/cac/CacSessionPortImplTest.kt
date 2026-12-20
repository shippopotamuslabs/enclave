package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

@DisplayName("CacSessionPortImpl")
class CacSessionPortImplTest {
    private lateinit var server: StubCacServer
    private lateinit var settingsPort: FakeSettingsPort
    private lateinit var credentialPort: FakeCacCredentialPort
    private lateinit var port: CacSessionPortImpl
    private var idToken: String? = null
    private var idTokenFailure: Throwable? = null
    private var gatewayUrl: String? = null
    private var daemonOverride: CacDaemonOverride? = null

    @BeforeEach
    fun setup() {
        server = StubCacServer()
        settingsPort = FakeSettingsPort()
        credentialPort = FakeCacCredentialPort()
        idToken = null
        idTokenFailure = null
        gatewayUrl = null
        daemonOverride = null
        port =
            CacSessionPortImpl(
                CacMcpClient(server.okHttpClient),
                CacEndpointResolver(
                    settingsPort,
                    credentialPort,
                    FirebaseIdTokenProvider {
                        idTokenFailure?.let { failure -> throw failure }
                        idToken
                    },
                    CacGatewayUrlProvider { gatewayUrl },
                    CacDaemonOverrideProvider { daemonOverride },
                ),
            )
    }

    @Test
    fun `missing gateway throws NotConfigured without any HTTP`() =
        runTest {
            idToken = TEST_ID_TOKEN

            assertThrows<CacRemoteException.NotConfigured> { port.listSessions() }
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `stored daemon url is ignored in favor of the gateway`() =
        runTest {
            settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = "https://daemon.example.com")))
            credentialPort.saveCacMcpPassword(CAC_TEST_PASSWORD)
            idToken = TEST_ID_TOKEN
            gatewayUrl = TEST_GATEWAY_URL
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "[]")

            port.listSessions()

            assertTrue(server.requests.all { it.url == TEST_GATEWAY_URL })
            assertTrue(server.requests.all { it.authorization == "Bearer $TEST_ID_TOKEN" })
        }

    @Test
    fun `getState decodes the folded payload`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(
                requestId = 2,
                text =
                    """
                    {"session_id":"s1","status":"running","environment":"stratum","project":"p","provider":"local","created_at":null,"last_activity_at":"2026-01-01T00:01:00Z","todos":[],"processes":[],"waiting":null,"completion":null,"failure":null}
                    """.trimIndent(),
            )

            val state = port.getState("s1")

            assertEquals("s1", state.sessionId)
            assertEquals(CacSessionStatus.RUNNING, state.status)
            assertEquals("stratum", state.environment)
        }

    @Test
    fun `unknown session maps to SessionGone`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "unknown session s-missing", isError = true)

            val error = assertThrows<CacRemoteException.SessionGone> { port.getState("s-missing") }

            assertEquals("s-missing", error.sessionId)
        }

    @Test
    fun `background execute returns Background outcome`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(
                requestId = 2,
                text = "{\"stdout\":\"\",\"stderr\":\"\",\"exit_code\":0,\"process_id\":\"p-9\",\"pid\":777}",
            )

            val outcome = port.execute(sessionId = "s1", command = "make test", background = true)

            assertEquals(CacExecOutcome.Background(processId = "p-9"), outcome)
            val lastRequestBody = server.requests.last().body
            assertTrue(lastRequestBody.contains("\"background\":true"))
        }

    @Test
    fun `gateway is the default endpoint when no daemon url is configured`() =
        runTest {
            idToken = TEST_ID_TOKEN
            gatewayUrl = TEST_GATEWAY_URL
            // A stored password exists but must never be consulted in gateway mode.
            credentialPort.saveCacMcpPassword(CAC_TEST_PASSWORD)
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "[]")

            val sessions = port.listSessions()

            assertTrue(sessions.isEmpty())
            assertTrue(server.requests.isNotEmpty())
            assertTrue(server.requests.all { it.url == TEST_GATEWAY_URL })
            assertTrue(server.requests.all { it.authorization == "Bearer $TEST_ID_TOKEN" })
        }

    @Test
    fun `token fetch failure maps to TransportIo without any HTTP`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL
            idTokenFailure = IllegalStateException("token refresh exploded")

            val error = assertThrows<CacRemoteException.TransportIo> { port.listSessions() }

            assertTrue(error.cause is IllegalStateException)
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `signed out throws NotConfigured in gateway mode without any HTTP`() =
        runTest {
            gatewayUrl = TEST_GATEWAY_URL

            assertThrows<CacRemoteException.NotConfigured> { port.listSessions() }
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `underivable gateway url throws NotConfigured without any HTTP`() =
        runTest {
            idToken = TEST_ID_TOKEN

            assertThrows<CacRemoteException.NotConfigured> { port.listSessions() }
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `debug override talks to the daemon with the override password`() =
        runTest {
            daemonOverride =
                CacDaemonOverride(
                    mcpUrl = "https://daemon.example.com/mcp",
                    bearerToken = CAC_TEST_PASSWORD,
                )
            idToken = TEST_ID_TOKEN
            gatewayUrl = TEST_GATEWAY_URL
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "[]")

            port.listSessions()

            assertTrue(server.requests.all { it.url == "https://daemon.example.com/mcp" })
            assertTrue(server.requests.all { it.authorization == "Bearer $CAC_TEST_PASSWORD" })
        }

    private fun configureValidEndpoint() {
        idToken = TEST_ID_TOKEN
        gatewayUrl = TEST_GATEWAY_URL
    }

    private companion object {
        const val TEST_ID_TOKEN = "test-firebase-id-token"
        const val TEST_GATEWAY_URL = "https://us-central1-test-project.cloudfunctions.net/cacGateway"
    }
}
