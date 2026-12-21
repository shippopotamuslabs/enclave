package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.infrastructure.data.repository.InMemoryPreferencesDataStore
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

private const val TEST_DASHBOARD_BASE = "https://cac.test"
private const val TEST_MCP_URL = "https://gateway.test/mcp"
private const val TEST_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

@DisplayName("CacEnvironmentManagementPortImpl")
class CacEnvironmentManagementPortImplTest {
    private val server = StubCacServer()
    private val dataStore = InMemoryPreferencesDataStore()
    private val port =
        CacEnvironmentManagementPortImpl(
            okHttpClient = server.okHttpClient,
            endpointResolver =
                CacEndpointResolver(
                    idTokenProvider = FirebaseIdTokenProvider { "fb-id-token" },
                    gatewayUrlProvider = CacGatewayUrlProvider { TEST_MCP_URL },
                    daemonOverrideProvider = CacDaemonOverrideProvider { null },
                ),
            mcpClient = CacMcpClient(server.okHttpClient),
            dataStore = dataStore,
            baseUrl = TEST_DASHBOARD_BASE,
        )

    private val draft =
        CacEnvironmentDraft(
            name = "enclave-dev",
            repoSlug = "shippopotamuslabs/enclave",
            computeSpec = CacComputeSpec.Medium,
            setupScript = "./scripts/setup.sh",
        )

    private fun enqueueMcpHandshake() {
        server.enqueue(
            StubResponse(
                200,
                """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-11-25","capabilities":{"tools":{}}}}""",
            ),
        )
        server.enqueue(StubResponse(202, ""))
    }

    private fun enqueueMcpToolResult(
        id: Int,
        payloadJson: String,
    ) {
        val escaped = Json.encodeToString(kotlinx.serialization.serializer<String>(), payloadJson)
        server.enqueue(
            StubResponse(
                200,
                """{"jsonrpc":"2.0","id":$id,"result":{"content":[{"type":"text","text":$escaped}],"isError":false}}""",
            ),
        )
    }

    private fun envJson(
        name: String = "enclave-dev",
        status: String = "pending_approval",
        version: Int = 0,
        repo: String? = "shippopotamuslabs/enclave",
        scriptRevision: Int? = 2,
        scriptSha: String? = TEST_SHA,
        pendingRevision: Int? = 2,
        pendingSha: String? = TEST_SHA,
        approvedRevision: Int? = null,
        approvedSha: String? = null,
        checkpointRef: String? = null,
        publishError: String? = null,
        setupSessionId: String? = "setup-1",
        setupSessionLive: Boolean = true,
        curated: Boolean = false,
        archived: Boolean = false,
    ): String {
        val repoJson = repo?.let { "\"$it\"" } ?: "null"
        val shaJson = scriptSha?.let { "\"$it\"" } ?: "null"
        val pShaJson = pendingSha?.let { "\"$it\"" } ?: "null"
        val aShaJson = approvedSha?.let { "\"$it\"" } ?: "null"
        val cpJson = checkpointRef?.let { "\"$it\"" } ?: "null"
        val errJson = publishError?.let { """{"message":"$it"}""" } ?: "null"
        val sidJson = setupSessionId?.let { "\"$it\"" } ?: "null"
        return """
            {
              "name": "$name",
              "status": "$status",
              "version": $version,
              "repo": $repoJson,
              "current_script": "./scripts/setup.sh",
              "script_revision": ${scriptRevision ?: "null"},
              "script_sha256": $shaJson,
              "pending_script_revision": ${pendingRevision ?: "null"},
              "pending_script_sha256": $pShaJson,
              "approved_script_revision": ${approvedRevision ?: "null"},
              "approved_script_sha256": $aShaJson,
              "published_checkpoint_ref": $cpJson,
              "last_publish_error": $errJson,
              "setup_session_id": $sidJson,
              "setup_session_live": $setupSessionLive,
              "curated": $curated,
              "archived": $archived
            }
            """.trimIndent()
    }

    @Test
    fun `save creates setup session over HTTP, writes script and requests approval over MCP, and returns daemon summary`() =
        runTest {
            server.enqueue(StubResponse(404, """{"error":"unknown environment"}"""))
            server.enqueue(
                StubResponse(
                    201,
                    """{"ok":true,"session_id":"setup-1","environment":"enclave-dev","repo":"shippopotamuslabs/enclave"}""",
                ),
            )
            enqueueMcpHandshake()
            enqueueMcpToolResult(
                2,
                """{"environment":"enclave-dev","script_revision":2,"script_sha256":"$TEST_SHA","status":"draft"}""",
            )
            enqueueMcpToolResult(
                3,
                """{"environment":"enclave-dev","status":"pending_approval","script_revision":2,"script_sha256":"$TEST_SHA"}""",
            )
            server.enqueue(StubResponse(200, envJson()))

            val summary = port.saveEnvironmentDraft(draft)

            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, summary.status)
            assertEquals(2, summary.scriptRevision)
            assertEquals(TEST_SHA, summary.scriptHash)
            assertEquals("2:$TEST_SHA", summary.revisionToken)
            assertNull(summary.computeSpec)
            assertFalse(summary.isLocalDraftOnly)

            assertEquals("GET", server.requests[0].method)
            assertEquals("$TEST_DASHBOARD_BASE/api/environments/enclave-dev", server.requests[0].url)
            assertEquals("POST", server.requests[1].method)
            assertEquals("$TEST_DASHBOARD_BASE/api/environments", server.requests[1].url)
            assertEquals("Bearer fb-id-token", server.requests[1].authorization)
            assertTrue(server.requests[1].body.contains("\"repo\":\"shippopotamuslabs/enclave\""))
            val setScriptBody = Json.parseToJsonElement(server.requests[4].body).jsonObject
            assertEquals("env.set_script", setScriptBody["params"]?.jsonObject?.get("name")?.jsonPrimitive?.content)
            val requestApprovalBody = Json.parseToJsonElement(server.requests[5].body).jsonObject
            assertEquals(
                "env.request_approval",
                requestApprovalBody["params"]?.jsonObject?.get("name")?.jsonPrimitive?.content,
            )
        }

    @Test
    fun `save reuses live setup session without spawning a new VM`() =
        runTest {
            server.enqueue(
                StubResponse(200, envJson(status = "draft", setupSessionId = "live-sid", setupSessionLive = true)),
            )
            enqueueMcpHandshake()
            enqueueMcpToolResult(
                2,
                """{"environment":"enclave-dev","script_revision":2,"script_sha256":"$TEST_SHA","status":"draft"}""",
            )
            enqueueMcpToolResult(
                3,
                """{"environment":"enclave-dev","status":"pending_approval","script_revision":2,"script_sha256":"$TEST_SHA"}""",
            )
            server.enqueue(StubResponse(200, envJson()))

            port.saveEnvironmentDraft(draft)

            assertTrue(server.requests.none { it.method == "POST" && it.url.endsWith("/api/environments") })
            val setScriptArgs =
                Json.parseToJsonElement(server.requests[3].body).jsonObject["params"]?.jsonObject?.get("arguments")?.jsonObject
            assertEquals("live-sid", setScriptArgs?.get("session_id")?.jsonPrimitive?.content)
        }

    @Test
    fun `save failure caches unsubmitted local draft without fake hash or approval and rethrows error`() =
        runTest {
            server.enqueue(StubResponse(404, """{"error":"unknown environment"}"""))
            server.enqueue(StubResponse(400, """{"error":"github sign-in required"}"""))

            val thrown =
                assertThrows<CacRemoteException.DaemonError> {
                    port.saveEnvironmentDraft(draft)
                }
            assertEquals("github sign-in required", thrown.errorMessage)

            server.enqueue(StubResponse(404, """{"error":"unknown environment"}"""))
            val cached = port.getEnvironmentForApproval("enclave-dev")
            assertEquals(CacEnvironmentStatus.DRAFT, cached?.status)
            assertEquals("", cached?.scriptHash)
            assertEquals("", cached?.revisionToken)
            assertTrue(cached?.isLocalDraftOnly == true)
        }

    @Test
    fun `approve and publish send revision and sha256 over HTTP and map 409 conflict to IllegalStateException`() =
        runTest {
            server.enqueue(
                StubResponse(201, """{"ok":true,"type":"env.approved","environment":"enclave-dev"}"""),
            )
            server.enqueue(
                StubResponse(
                    200,
                    envJson(
                        status = "approved",
                        pendingRevision = null,
                        pendingSha = null,
                        approvedRevision = 2,
                        approvedSha = TEST_SHA,
                    ),
                ),
            )
            val approved = port.approveEnvironment("enclave-dev", "2:$TEST_SHA")
            assertEquals(CacEnvironmentStatus.APPROVED, approved.status)
            assertEquals("2:$TEST_SHA", approved.revisionToken)
            assertTrue(server.requests[0].body.contains("\"script_revision\":2"))
            assertTrue(server.requests[0].body.contains("\"script_sha256\":\"$TEST_SHA\""))

            server.enqueue(StubResponse(202, """{"ok":true,"status":"publishing","target_version":1}"""))
            server.enqueue(
                StubResponse(
                    200,
                    envJson(status = "publishing", version = 0, approvedRevision = 2, approvedSha = TEST_SHA),
                ),
            )
            val publishing = port.publishEnvironment("enclave-dev", "2:$TEST_SHA")
            assertEquals(CacEnvironmentStatus.PUBLISHING, publishing.status)

            server.enqueue(StubResponse(409, """{"error":"pending script changed"}"""))
            assertThrows<IllegalStateException> {
                port.approveEnvironment("enclave-dev", "2:$TEST_SHA")
            }
            assertThrows<IllegalStateException> {
                port.approveEnvironment("enclave-dev", "malformed-token")
            }
        }

    @Test
    fun `listEnvironments filters curated and archived, lets daemon win, and ignores legacy local approvals`() =
        runTest {
            dataStore.edit { prefs ->
                prefs[stringPreferencesKey("cac_environment_draft_enclave-dev")] =
                    """{"name":"enclave-dev","repoSlug":"o/r","computeKind":"SMALL","vcpu":2,"ramGb":4,"setupScript":"old","scriptHash":"fake","revisionToken":"fake","status":"APPROVED"}"""
                prefs[stringPreferencesKey("cac_environment_draft_local-only")] =
                    """{"name":"local-only","repoSlug":"o/r","computeKind":"SMALL","vcpu":2,"ramGb":4,"setupScript":"echo hi","scriptHash":"fake","revisionToken":"fake","status":"APPROVED"}"""
            }
            server.enqueue(
                StubResponse(
                    200,
                    "[" +
                        envJson(name = "enclave-dev", status = "published", version = 3, checkpointRef = "chk-123") +
                        "," +
                        envJson(name = "node-typescript", status = "published", curated = true) +
                        "," +
                        envJson(name = "old-env", status = "published", archived = true) +
                        "," +
                        envJson(name = "broken-env", status = "approved", publishError = "exit code 1") +
                        "]",
                ),
            )

            val envs = port.listEnvironments()
            assertEquals(listOf("enclave-dev", "broken-env", "local-only"), envs.map { it.name })
            assertEquals(3, envs[0].version)
            assertEquals("chk-123", envs[0].checkpointRef)
            assertFalse(envs[0].isLocalDraftOnly)
            assertEquals("exit code 1", envs[1].publishError)
            assertTrue(envs[2].isLocalDraftOnly)
            assertEquals(CacEnvironmentStatus.DRAFT, envs[2].status)
            assertEquals("", envs[2].scriptHash)
            assertEquals("", envs[2].revisionToken)
        }
}
