package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.UnknownHostException

@DisplayName("CacMcpClient")
class CacMcpClientTest {
    private lateinit var server: StubCacServer
    private lateinit var client: CacMcpClient

    @BeforeEach
    fun setup() {
        server = StubCacServer()
        client = CacMcpClient(server.okHttpClient, noRefreshResolver())
    }

    /** Resolver whose fresh-token read always comes back empty: the client never retries. */
    private fun noRefreshResolver() =
        CacEndpointResolver(
            FirebaseIdTokenProvider { null },
            CacGatewayUrlProvider { null },
            CacDaemonOverrideProvider { null },
        )

    /** Client whose resolver counts force-refreshes and hands out [freshToken] for the retry. */
    private fun refreshingClient(freshToken: String): Pair<CacMcpClient, () -> Int> {
        var freshCalls = 0
        val provider =
            object : FirebaseIdTokenProvider {
                override suspend fun idToken(): String? = "stale-token"

                override suspend fun freshIdToken(): String? {
                    freshCalls++
                    return freshToken
                }
            }
        val refreshing =
            CacMcpClient(
                server.okHttpClient,
                CacEndpointResolver(
                    provider,
                    CacGatewayUrlProvider { CAC_TEST_ENDPOINT.mcpUrl },
                    CacDaemonOverrideProvider { null },
                ),
            )
        return refreshing to { freshCalls }
    }

    @Test
    fun `handshake then tool call sends initialize initialized and tools call`() =
        runTest {
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "{\"ok\":true}")

            val text = client.callTool(CAC_TEST_ENDPOINT, "session.get_state", argumentsOfSession("s1"))

            assertEquals("{\"ok\":true}", text)
            assertEquals(3, server.requests.size)
            assertTrue(server.requests[0].body.contains("\"initialize\""))
            assertTrue(server.requests[0].body.contains("\"2025-11-25\""))
            assertTrue(server.requests[1].body.contains("notifications/initialized"))
            assertTrue(server.requests[2].body.contains("tools/call"))
            assertTrue(server.requests[2].body.contains("session.get_state"))
            assertTrue(server.requests.all { it.url.endsWith("/mcp") })
            assertTrue(server.requests.all { it.authorization == "Bearer $CAC_TEST_PASSWORD" })
            assertTrue(server.requests.all { it.method == "POST" })
        }

    @Test
    fun `second call skips the handshake`() =
        runTest {
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "one")
            server.enqueueToolText(requestId = 3, text = "two")

            client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
            val second = client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})

            assertEquals("two", second)
            assertEquals(4, server.requests.size)
        }

    @Test
    fun `initialize version mismatch maps to NotMcpEndpoint`() =
        runTest {
            server.enqueue(StubResponse(code = 200, body = initializeResultJson(id = 1, protocolVersion = "2024-11-05")))

            assertThrows<CacRemoteException.NotMcpEndpoint> {
                client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
            }
        }

    @Test
    fun `initialize without tools capability maps to NotMcpEndpoint`() =
        runTest {
            server.enqueue(StubResponse(code = 200, body = initializeResultJson(id = 1, includeToolsCapability = false)))

            assertThrows<CacRemoteException.NotMcpEndpoint> {
                client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
            }
        }

    @Test
    fun `401 maps to Unauthorized and never leaks the password`() =
        runTest {
            server.enqueue(StubResponse(code = 401, body = "{\"error\":\"unauthorized: mcp token required\"}"))

            val error =
                assertThrows<CacRemoteException.Unauthorized> {
                    client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
                }

            assertFalse(error.message.orEmpty().contains(CAC_TEST_PASSWORD))
            assertFalse(error.toString().contains(CAC_TEST_PASSWORD))
        }

    @Test
    fun `401 force-refreshes the token and retries exactly once to success`() =
        runTest {
            val (refreshing, freshCalls) = refreshingClient(freshToken = "fresh-token")
            server.enqueue(StubResponse(code = 401, body = "{\"error\":\"unauthorized\"}"))
            server.enqueueHandshake(nextRequestId = 2)
            server.enqueueToolText(requestId = 3, text = "{\"ok\":true}")
            val staleEndpoint = CacEndpoint(mcpUrl = CAC_TEST_ENDPOINT.mcpUrl, bearerToken = "stale-token")

            val text = refreshing.callTool(staleEndpoint, "session.list", buildJsonObject {})

            assertEquals("{\"ok\":true}", text)
            assertEquals(1, freshCalls())
            val initializeRequests = server.requests.filter { it.body.contains("\"initialize\"") }
            assertEquals(2, initializeRequests.size)
            assertEquals("Bearer stale-token", initializeRequests[0].authorization)
            assertEquals("Bearer fresh-token", initializeRequests[1].authorization)
            assertEquals(1, server.requests.count { it.body.contains("tools/call") })
        }

    @Test
    fun `401 twice surfaces Unauthorized after exactly one retry`() =
        runTest {
            val (refreshing, freshCalls) = refreshingClient(freshToken = "fresh-token")
            server.enqueue(StubResponse(code = 401, body = "{\"error\":\"unauthorized\"}"))
            server.enqueue(StubResponse(code = 401, body = "{\"error\":\"unauthorized\"}"))
            val staleEndpoint = CacEndpoint(mcpUrl = CAC_TEST_ENDPOINT.mcpUrl, bearerToken = "stale-token")

            assertThrows<CacRemoteException.Unauthorized> {
                refreshing.callTool(staleEndpoint, "session.list", buildJsonObject {})
            }

            assertEquals(1, freshCalls())
            assertEquals(2, server.requests.size)
            assertEquals("Bearer fresh-token", server.requests[1].authorization)
        }

    @Test
    fun `non-401 failure never refreshes and never retries`() =
        runTest {
            val (refreshing, freshCalls) = refreshingClient(freshToken = "fresh-token")
            server.enqueue(StubResponse(code = 500, body = "{\"error\":\"boom\"}"))
            val staleEndpoint = CacEndpoint(mcpUrl = CAC_TEST_ENDPOINT.mcpUrl, bearerToken = "stale-token")

            assertThrows<CacRemoteException.TransportIo> {
                refreshing.callTool(staleEndpoint, "session.list", buildJsonObject {})
            }

            assertEquals(0, freshCalls())
            assertEquals(1, server.requests.size)
        }

    @Test
    fun `405 maps to NotMcpEndpoint`() =
        runTest {
            server.enqueue(StubResponse(code = 405, body = "{\"error\":\"method not allowed\"}"))

            assertThrows<CacRemoteException.NotMcpEndpoint> {
                client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
            }
        }

    @Test
    fun `413 maps to TransportIo`() =
        runTest {
            server.enqueue(StubResponse(code = 413, body = "{\"error\":\"request body too large\"}"))

            assertThrows<CacRemoteException.TransportIo> {
                client.callTool(CAC_TEST_ENDPOINT, "session.write", buildJsonObject {})
            }
        }

    @Test
    fun `non-JSON 200 response maps to NotMcpEndpoint`() =
        runTest {
            server.enqueue(StubResponse(code = 200, body = "<html><body>not an mcp server</body></html>"))

            assertThrows<CacRemoteException.NotMcpEndpoint> {
                client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
            }
        }

    @Test
    fun `isError tool result maps to DaemonError verbatim`() =
        runTest {
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueueToolText(requestId = 2, text = "environment stratum is not published (status: draft)", isError = true)

            val error =
                assertThrows<CacRemoteException.DaemonError> {
                    client.callTool(CAC_TEST_ENDPOINT, "session.create", buildJsonObject {})
                }

            assertEquals("environment stratum is not published (status: draft)", error.errorMessage)
        }

    @Test
    fun `JSON-RPC error maps to DaemonError`() =
        runTest {
            server.enqueueHandshake(nextRequestId = 1)
            server.enqueue(
                StubResponse(
                    code = 200,
                    body =
                        buildJsonObject {
                            put("jsonrpc", "2.0")
                            put("id", 2)
                            put(
                                "error",
                                buildJsonObject {
                                    put("code", -32601)
                                    put("message", "method not found: tools/call")
                                },
                            )
                        }.toString(),
                ),
            )

            val error =
                assertThrows<CacRemoteException.DaemonError> {
                    client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
                }

            assertEquals("method not found: tools/call", error.errorMessage)
        }

    @Test
    fun `unknown host maps to Unreachable`() =
        runTest {
            server.failure = UnknownHostException("daemon.example.com")

            assertThrows<CacRemoteException.Unreachable> {
                client.callTool(CAC_TEST_ENDPOINT, "session.list", buildJsonObject {})
            }
        }

    @Test
    fun `tool outside allowlist is rejected client-side without any HTTP`() =
        runTest {
            assertThrows<IllegalArgumentException> {
                client.callTool(CAC_TEST_ENDPOINT, "env.publish", buildJsonObject {})
            }
            assertThrows<IllegalArgumentException> {
                client.callTool(CAC_TEST_ENDPOINT, "env.setup_start", buildJsonObject {})
            }
            assertThrows<IllegalArgumentException> {
                client.callTool(CAC_TEST_ENDPOINT, "env.set_script", buildJsonObject {})
            }
            assertThrows<IllegalArgumentException> {
                client.callTool(CAC_TEST_ENDPOINT, "env.request_approval", buildJsonObject {})
            }
            assertThrows<IllegalArgumentException> {
                client.callTool(CAC_TEST_ENDPOINT, "session.set_waiting", buildJsonObject {})
            }
            assertThrows<IllegalArgumentException> {
                client.callEnvironmentSetupTool(CAC_TEST_ENDPOINT, "env.publish", buildJsonObject {})
            }
            assertThrows<IllegalArgumentException> {
                client.callEnvironmentSetupTool(CAC_TEST_ENDPOINT, "session.exec", buildJsonObject {})
            }

            assertTrue(server.requests.isEmpty())
        }
}
