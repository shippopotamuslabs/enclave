package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.testing.CacWorkingDiffFixtures
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.GitHubDiffLineKind
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacWorkingDiffPortImplTest {
    private val server = StubCacServer()

    private fun portWith(provider: FirebaseIdTokenProvider) =
        CacWorkingDiffPortImpl(
            server.okHttpClient,
            CacEndpointResolver(
                provider,
                CacGatewayUrlProvider { BASE },
                CacDaemonOverrideProvider { null },
            ),
        )

    private val port = portWith(FirebaseIdTokenProvider { "test-id-token" })

    @Test
    fun dirtyPayload_mapsFilesAndSendsBearerWithoutTenantQuery() =
        runTest {
            server.enqueue(StubResponse(200, dirtyJson()))
            val result = port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID)
            assertTrue(result is CacWorkingDiffResult.Success)
            val diff = (result as CacWorkingDiffResult.Success).value
            assertFalse(diff.clean)
            assertEquals(listOf("README.md"), diff.files.map { it.path })
            assertEquals(
                "new line",
                diff.files
                    .single()
                    .hunks
                    .single()
                    .lines
                    .single { it.kind == GitHubDiffLineKind.ADDED }
                    .text,
            )
            val req = server.requests.single()
            assertEquals("GET", req.method)
            assertEquals("$BASE/api/sessions/${CacWorkingDiffFixtures.SESSION_ID}/working-diff", req.url)
            assertEquals("Bearer test-id-token", req.authorization)
            assertFalse(req.url.contains("tenantId"))
        }

    @Test
    fun cleanPayload_isSuccessWithEmptyFiles() =
        runTest {
            server.enqueue(StubResponse(200, cleanJson()))
            val result = port.fetchWorkingDiff(CacWorkingDiffFixtures.CLEAN_SESSION_ID)
            assertEquals(true, (result as CacWorkingDiffResult.Success).value.clean)
            assertTrue(result.value.files.isEmpty())
        }

    @Test
    fun truncatedPayload_keepsTruncatedFlag() =
        runTest {
            server.enqueue(StubResponse(200, truncatedJson()))
            val result = port.fetchWorkingDiff(CacWorkingDiffFixtures.TRUNCATED_SESSION_ID)
            val diff = (result as CacWorkingDiffResult.Success).value
            assertTrue(diff.truncated)
            assertTrue(diff.files.single().truncated)
            assertTrue(
                diff.files
                    .single()
                    .hunks
                    .isEmpty(),
            )
        }

    @Test
    fun daemonErrors_areNeverACleanTree() =
        runTest {
            server.enqueue(StubResponse(401, """{"error":"unauthorized: dashboard auth required"}"""))
            server.enqueue(StubResponse(401, """{"error":"unauthorized: dashboard auth required"}"""))
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, OperationErrorType.AUTH_UNAUTHENTICATED),
                port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID),
            )
            server.enqueue(StubResponse(404, """{"error":"unknown session"}"""))
            assertEquals(CacWorkingDiffResult.NotFound, port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID))
            server.enqueue(StubResponse(409, """{"error":"session workspace is unavailable"}"""))
            assertEquals(
                CacWorkingDiffResult.WorkspaceUnavailable,
                port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID),
            )
            server.enqueue(StubResponse(409, """{"error":"session has no git baseline"}"""))
            assertEquals(CacWorkingDiffResult.NoGitBaseline, port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID))
            server.enqueue(StubResponse(500, """{"error":"git diff failed"}"""))
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX),
                port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID),
            )
            server.enqueue(StubResponse(429, """{"error":"rate limited"}"""))
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.RATE_LIMITED),
                port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID),
            )
        }

    @Test
    fun malformedOrInconsistentCleanPayload_isFailure() =
        runTest {
            server.enqueue(StubResponse(200, "not json"))
            assertTrue(port.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID) is CacWorkingDiffResult.Failure)
            server.enqueue(
                StubResponse(
                    200,
                    cleanJson().replace("\"clean\":true", "\"clean\":true").replace("\"files\":[]", "\"files\":[${fileJson()}]"),
                ),
            )
            assertTrue(port.fetchWorkingDiff(CacWorkingDiffFixtures.CLEAN_SESSION_ID) is CacWorkingDiffResult.Failure)
        }

    @Test
    fun signedOut_isNotConfiguredAndNoRequestSent() =
        runTest {
            val signedOut = portWith(FirebaseIdTokenProvider { null })
            assertEquals(
                CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED),
                signedOut.fetchWorkingDiff(CacWorkingDiffFixtures.SESSION_ID),
            )
            assertTrue(server.requests.isEmpty())
        }

    private fun dirtyJson(): String =
        """
        {"session_id":"${CacWorkingDiffFixtures.SESSION_ID}","base_ref":"${CacWorkingDiffFixtures.BASE_SHA}","base_sha":"${CacWorkingDiffFixtures.BASE_SHA}","head_sha":"${CacWorkingDiffFixtures.HEAD_SHA}","clean":false,"truncated":false,"file_max_bytes":65536,"total_max_bytes":524288,"files":[${fileJson()}]}
        """.trimIndent()

    private fun cleanJson(): String =
        """
        {"session_id":"${CacWorkingDiffFixtures.CLEAN_SESSION_ID}","base_ref":"${CacWorkingDiffFixtures.BASE_SHA}","base_sha":"${CacWorkingDiffFixtures.BASE_SHA}","head_sha":"${CacWorkingDiffFixtures.BASE_SHA}","clean":true,"truncated":false,"file_max_bytes":65536,"total_max_bytes":524288,"files":[]}
        """.trimIndent()

    private fun truncatedJson(): String =
        """
        {"session_id":"${CacWorkingDiffFixtures.TRUNCATED_SESSION_ID}","base_ref":"${CacWorkingDiffFixtures.BASE_SHA}","base_sha":"${CacWorkingDiffFixtures.BASE_SHA}","head_sha":"${CacWorkingDiffFixtures.HEAD_SHA}","clean":false,"truncated":true,"file_max_bytes":65536,"total_max_bytes":524288,"files":[{"path":"README.md","old_path":null,"status":"modified","additions":1,"deletions":1,"binary":false,"diff":"","truncated":true}]}
        """.trimIndent()

    private fun fileJson(): String {
        val diff =
            "@@ -1,3 +1,3 @@\\n # Enclave\\n-old line\\n+new line\\n"
        return """{"path":"README.md","old_path":null,"status":"modified","additions":1,"deletions":1,"binary":false,"diff":"$diff","truncated":false}"""
    }

    private companion object {
        const val BASE = "https://daemon.example.com"
    }
}
