package com.browntowndev.enclave.core.infrastructure.data.cac

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.infrastructure.data.repository.InMemoryPreferencesDataStore
import com.browntowndev.enclave.domain.model.cac.CacComputeSpec
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentApprovalSummary
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentDraft
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

private const val TEST_DASHBOARD_BASE = "https://cac.test"
private const val TEST_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

@DisplayName("CacEnvironmentManagementPortImpl")
class CacEnvironmentManagementPortImplTest {
    private val server = StubCacServer()
    private val dataStore = InMemoryPreferencesDataStore()
    private val resolver =
        CacEndpointResolver(
            idTokenProvider = FirebaseIdTokenProvider { "fb-id-token" },
            gatewayUrlProvider = CacGatewayUrlProvider { TEST_DASHBOARD_BASE },
            daemonOverrideProvider = CacDaemonOverrideProvider { null },
        )
    private val port =
        CacEnvironmentManagementPortImpl(
            okHttpClient = server.okHttpClient,
            endpointResolver = resolver,
            mcpClient = CacMcpClient(server.okHttpClient, resolver),
            dataStore = dataStore,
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

            val summary = port.saveEnvironmentDraft(draft) as CacEnvironmentApprovalSummary.Daemon

            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, summary.status)
            assertEquals(2, summary.scriptRevision)
            assertEquals(TEST_SHA, summary.scriptHash)
            assertEquals("2:$TEST_SHA", summary.revisionToken)
            assertEquals("Bearer fb-id-token", server.requests[1].authorization)
            val setScriptBody = Json.parseToJsonElement(server.requests[4].body).jsonObject
            assertEquals(
                "env.set_script",
                setScriptBody["params"]
                    ?.jsonObject
                    ?.get("name")
                    ?.jsonPrimitive
                    ?.content,
            )
            val requestApprovalBody = Json.parseToJsonElement(server.requests[5].body).jsonObject
            assertEquals(
                "env.request_approval",
                requestApprovalBody["params"]
                    ?.jsonObject
                    ?.get("name")
                    ?.jsonPrimitive
                    ?.content,
            )
        }

    @Test
    fun `save clears local draft and falls back to approval payload when post-submit refetch fails`() =
        runTest {
            server.enqueue(StubResponse(404, """{"error":"unknown environment"}"""))
            server.enqueue(StubResponse(201, """{"ok":true,"session_id":"setup-1","environment":"enclave-dev"}"""))
            enqueueMcpHandshake()
            enqueueMcpToolResult(
                2,
                """{"environment":"enclave-dev","script_revision":2,"script_sha256":"$TEST_SHA","status":"draft"}""",
            )
            enqueueMcpToolResult(
                3,
                """{"environment":"enclave-dev","status":"pending_approval","script_revision":2,"script_sha256":"$TEST_SHA"}""",
            )
            server.enqueue(StubResponse(500, """{"error":"boom"}"""))

            val summary = port.saveEnvironmentDraft(draft) as CacEnvironmentApprovalSummary.Daemon
            assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, summary.status)
            assertEquals("2:$TEST_SHA", summary.revisionToken)

            server.enqueue(StubResponse(404, """{"error":"unknown environment"}"""))
            assertNull(port.getEnvironmentForApproval("enclave-dev"))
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
        }

    @Test
    fun `save failure caches unsubmitted local draft and offline reads fall back to it`() =
        runTest {
            server.enqueue(StubResponse(404, """{"error":"unknown environment"}"""))
            server.enqueue(StubResponse(400, """{"error":"github sign-in required"}"""))

            val thrown =
                assertThrows<CacRemoteException.DaemonError> {
                    port.saveEnvironmentDraft(draft)
                }
            assertEquals("github sign-in required", thrown.errorMessage)

            server.enqueue(StubResponse(500, """{"error":"offline"}"""))
            val cached = port.getEnvironmentForApproval("enclave-dev") as CacEnvironmentApprovalSummary.LocalDraft
            assertEquals(CacEnvironmentStatus.DRAFT, cached.status)
            assertEquals(CacComputeSpec.Medium, cached.computeSpec)

            server.enqueue(StubResponse(500, """{"error":"offline"}"""))
            assertEquals(listOf(cached), port.listEnvironments())
        }

    @Test
    fun `approve and publish treat POST success as success even when follow-up GET fails`() =
        runTest {
            server.enqueue(StubResponse(201, """{"ok":true,"type":"env.approved","environment":"enclave-dev"}"""))
            server.enqueue(StubResponse(500, """{"error":"temporary"}"""))
            val approved = port.approveEnvironment("enclave-dev", "2:$TEST_SHA") as CacEnvironmentApprovalSummary.Daemon
            assertEquals(CacEnvironmentStatus.APPROVED, approved.status)
            assertEquals("2:$TEST_SHA", approved.revisionToken)

            server.enqueue(StubResponse(202, """{"ok":true,"status":"publishing","target_version":1}"""))
            server.enqueue(StubResponse(500, """{"error":"temporary"}"""))
            val publishing = port.publishEnvironment("enclave-dev", "2:$TEST_SHA") as CacEnvironmentApprovalSummary.Daemon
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
            val published = envs[0] as CacEnvironmentApprovalSummary.Daemon
            assertEquals(3, published.version)
            assertEquals("chk-123", published.checkpointRef)
            val broken = envs[1] as CacEnvironmentApprovalSummary.Daemon
            assertEquals("exit code 1", broken.publishError)
            val local = envs[2] as CacEnvironmentApprovalSummary.LocalDraft
            assertEquals(CacEnvironmentStatus.DRAFT, local.status)
        }

    @Test
    fun `encodeDashboardPathSegment encodes dot segments defensively`() {
        assertEquals("%2E", encodeDashboardPathSegment("."))
        assertEquals("%2E%2E", encodeDashboardPathSegment(".."))
    }

    @Test
    fun `partial pending revision fields do not fall back to mismatched script revision or sha`() =
        runTest {
            server.enqueue(
                StubResponse(
                    200,
                    envJson(
                        status = "pending_approval",
                        scriptRevision = 1,
                        scriptSha = TEST_SHA,
                        pendingRevision = 2,
                        pendingSha = null,
                    ),
                ),
            )
            val summary = port.getEnvironmentForApproval("enclave-dev") as CacEnvironmentApprovalSummary.Daemon
            assertNull(summary.scriptRevision)
            assertEquals("", summary.scriptHash)
            assertEquals("", summary.revisionToken)
        }

    @Test
    fun `createEnvironment posts environment and repo then returns refetched summary`() =
        runTest {
            server.enqueue(
                StubResponse(
                    201,
                    """{"ok":true,"session_id":"setup-9","environment":"enclave-dev","repo":"shippopotamuslabs/enclave"}""",
                ),
            )
            server.enqueue(StubResponse(200, envJson(status = "draft")))

            val summary = port.createEnvironment("enclave-dev", "shippopotamuslabs/enclave") as CacEnvironmentApprovalSummary.Daemon

            assertEquals(CacEnvironmentStatus.DRAFT, summary.status)
            assertEquals("shippopotamuslabs/enclave", summary.repoSlug)
            assertEquals("Bearer fb-id-token", server.requests[0].authorization)
            val postBody = Json.parseToJsonElement(server.requests[0].body).jsonObject
            assertEquals("enclave-dev", postBody["environment"]?.jsonPrimitive?.content)
            assertEquals("shippopotamuslabs/enclave", postBody["repo"]?.jsonPrimitive?.content)
        }

    @Test
    fun `createEnvironment falls back to draft summary when refetch fails`() =
        runTest {
            server.enqueue(
                StubResponse(
                    201,
                    """{"ok":true,"session_id":"setup-9","environment":"enclave-dev","repo":"shippopotamuslabs/enclave"}""",
                ),
            )
            server.enqueue(StubResponse(500, """{"error":"boom"}"""))

            val summary = port.createEnvironment("enclave-dev", "shippopotamuslabs/enclave") as CacEnvironmentApprovalSummary.Daemon

            assertEquals(CacEnvironmentStatus.DRAFT, summary.status)
            assertEquals("enclave-dev", summary.name)
            assertEquals("shippopotamuslabs/enclave", summary.repoSlug)
            assertEquals("", summary.scriptHash)
            assertEquals("", summary.revisionToken)
        }

    @Test
    fun `listEnvironmentBranches decodes response and encodes environment name segment`() =
        runTest {
            server.enqueue(
                StubResponse(
                    200,
                    """{"environment":"enclave-dev","repo":"shippopotamuslabs/enclave","default_branch":"main","branches":[{"name":"main","sha":"abc1234567","protected":true},{"name":"feat/checkpoint","sha":"def8901234","protected":false}]}""",
                ),
            )

            val result = port.listEnvironmentBranches("enclave-dev")

            assertTrue(server.requests[0].url.endsWith("/api/environments/enclave-dev/branches"))
            assertEquals("enclave-dev", result.environment)
            assertEquals("shippopotamuslabs/enclave", result.repo)
            assertEquals("main", result.defaultBranch)
            assertEquals(2, result.branches.size)
            assertEquals("main", result.branches[0].name)
            assertEquals("abc1234567", result.branches[0].sha)
            assertEquals(true, result.branches[0].isProtected)
            assertEquals("feat/checkpoint", result.branches[1].name)
            assertEquals(false, result.branches[1].isProtected)
        }
}
