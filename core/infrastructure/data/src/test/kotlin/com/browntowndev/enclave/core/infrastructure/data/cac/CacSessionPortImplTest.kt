package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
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
    private lateinit var port: CacSessionPortImpl
    private var idToken: String? = null
    private var idTokenFailure: Throwable? = null
    private var gatewayUrl: String? = null
    private var daemonOverride: CacEndpoint? = null

    @BeforeEach
    fun setup() {
        server = StubCacServer()
        idToken = null
        idTokenFailure = null
        gatewayUrl = null
        daemonOverride = null
        val resolver =
            CacEndpointResolver(
                FirebaseIdTokenProvider {
                    idTokenFailure?.let { failure -> throw failure }
                    idToken
                },
                CacGatewayUrlProvider { gatewayUrl },
                CacDaemonOverrideProvider { daemonOverride },
            )
        port = CacSessionPortImpl(CacMcpClient(server.okHttpClient, resolver), resolver)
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
                CacEndpoint(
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

    @Test
    fun `stop decodes checkpoint metadata from session stop response`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(
                requestId = 2,
                text =
                    """
                    {
                      "ok": true,
                      "stopped": "session-1",
                      "status": "stopped",
                      "checkpoint_id": "chk-42",
                      "expires_at": "2027-02-01T12:00:00.000Z"
                    }
                    """.trimIndent(),
            )

            val result = port.stop("session-1")

            assertEquals("chk-42", result.checkpointId)
            assertEquals("2027-02-01T12:00:00.000Z", result.expiresAt)
        }

    @Test
    fun `stop propagates DaemonError when checkpoint capture fails`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(
                requestId = 2,
                text = """{"ok":false,"error":"capture failed","code":"checkpoint_capture_failed","session_id":"session-1"}""",
                isError = true,
            )

            var thrown: CacRemoteException? = null
            try {
                port.stop("session-1")
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertTrue(thrown is CacRemoteException.DaemonError)
        }

    @Test
    fun `stop throws DaemonError for ok false payload without isError`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(
                requestId = 2,
                text = """{"ok":false,"status":"checkpoint_capture_failed"}""",
            )

            val error = assertThrows<CacRemoteException.DaemonError> { port.stop("session-1") }

            assertTrue(error.errorMessage.contains("checkpoint_capture_failed"), error.errorMessage)
        }

    @Test
    fun `listSessionCheckpoints sends filters and decodes checkpoint summaries`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(
                requestId = 2,
                text =
                    """
                    [
                      {
                        "checkpoint_id": "chk-1",
                        "session_id": "session-1",
                        "environment": "stratum",
                        "repo": "shippopotamuslabs/enclave",
                        "branch": "feat/checkpoints",
                        "head_commit": "abc1234",
                        "title": "Checkpoint work",
                        "taken_at": "2027-01-01T10:00:00Z",
                        "last_activity_at": "2027-01-01T10:05:00Z",
                        "expires_at": "2027-01-31T10:00:00Z",
                        "dirty_at_capture": true
                      }
                    ]
                    """.trimIndent(),
            )

            val list = port.listSessionCheckpoints(environment = "stratum", branch = "feat/checkpoints")

            assertEquals(1, list.size)
            assertEquals("chk-1", list[0].checkpointId)
            assertEquals("feat/checkpoints", list[0].branch)
            assertEquals("abc1234", list[0].headCommit)
            assertEquals(true, list[0].dirtyAtCapture)
            val body = server.requests[2].body
            assertTrue(body.contains("checkpoint.list"))
            assertTrue(body.contains("stratum"))
            assertTrue(body.contains("feat/checkpoints"))
        }

    @Test
    fun `createSession forwards branch and checkpoint_id and maps structured checkpoint errors`() =
        runTest {
            configureValidEndpoint()
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(
                requestId = 2,
                text =
                    """{"ok":false,"code":"checkpoint_expired","error":"expired","checkpoint_id":"chk-old","expires_at":"2027-01-01T00:00:00Z"}""",
                isError = true,
            )

            var expired: CacRemoteException.CheckpointExpired? = null
            try {
                port.createSession(
                    CacCreateSessionRequest(
                        environment = "stratum",
                        project = "enclave",
                        branch = "main",
                        checkpointId = "chk-old",
                    ),
                )
            } catch (error: CacRemoteException.CheckpointExpired) {
                expired = error
            }
            assertEquals("chk-old", expired?.checkpointId)
            assertEquals("2027-01-01T00:00:00Z", expired?.expiresAt)
            assertTrue(server.requests[2].body.contains("checkpoint_id"))
            assertTrue(server.requests[2].body.contains("branch"))

            server.enqueueToolText(
                requestId = 3,
                text = """{"ok":false,"code":"checkpoint_restore_failed","error":"fork failed","checkpoint_id":"chk-bad"}""",
                isError = true,
            )
            var restoreFailed: CacRemoteException.CheckpointRestoreFailed? = null
            try {
                port.createSession(CacCreateSessionRequest(environment = "stratum", checkpointId = "chk-bad"))
            } catch (error: CacRemoteException.CheckpointRestoreFailed) {
                restoreFailed = error
            }
            assertEquals("chk-bad", restoreFailed?.checkpointId)
            assertEquals("fork failed", restoreFailed?.detail)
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
