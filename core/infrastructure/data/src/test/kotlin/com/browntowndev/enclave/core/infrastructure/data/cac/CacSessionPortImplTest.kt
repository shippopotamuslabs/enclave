package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.repository.SettingsData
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

    @BeforeEach
    fun setup() {
        server = StubCacServer()
        settingsPort = FakeSettingsPort()
        credentialPort = FakeCacCredentialPort()
        port = CacSessionPortImpl(CacMcpClient(server.okHttpClient), settingsPort, credentialPort)
    }

    @Test
    fun `missing daemon url throws NotConfigured without any HTTP`() =
        runTest {
            credentialPort.saveCacMcpPassword(CAC_TEST_PASSWORD)

            assertThrows<CacRemoteException.NotConfigured> { port.listSessions() }
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `missing password throws NotConfigured without any HTTP`() =
        runTest {
            settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = "https://daemon.example.com")))

            assertThrows<CacRemoteException.NotConfigured> { port.listSessions() }
            assertTrue(server.requests.isEmpty())
        }

    @Test
    fun `http daemon url throws InvalidUrl without any HTTP`() =
        runTest {
            settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = "http://daemon.example.com:8734")))
            credentialPort.saveCacMcpPassword(CAC_TEST_PASSWORD)

            assertThrows<CacRemoteException.InvalidUrl> { port.listSessions() }
            assertTrue(server.requests.isEmpty())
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

    private suspend fun configureValidEndpoint() {
        settingsPort.seed(SettingsData(cacConfig = CacConfig(daemonUrl = "https://daemon.example.com")))
        credentialPort.saveCacMcpPassword(CAC_TEST_PASSWORD)
    }
}
