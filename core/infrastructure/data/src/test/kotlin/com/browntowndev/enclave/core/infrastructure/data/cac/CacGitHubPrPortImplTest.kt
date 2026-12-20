package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.testing.FakeCacCredentialPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacGitHubPrPortImplTest {
    private val server = StubCacServer()

    private fun portWith(provider: FirebaseIdTokenProvider) =
        CacGitHubPrPortImpl(
            server.okHttpClient,
            CacEndpointResolver(FakeSettingsPort(), FakeCacCredentialPort(), provider, CacGatewayUrlProvider { null }),
            BASE,
        )

    private val port = portWith(FirebaseIdTokenProvider { "test-id-token" })

    @Test
    fun listPayload_mapsSummariesAndSendsBearerWithoutTenantQuery() =
        runTest {
            server.enqueue(StubResponse(200, listJson()))
            val result = port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID)
            assertTrue(result is GitHubPrResult.Success)
            val pullRequests = (result as GitHubPrResult.Success).value
            assertEquals(listOf(42), pullRequests.map { it.ref.number })
            assertEquals(GitHubPullRequestMergeability.Unknown, pullRequests.single().mergeability)
            val req = server.requests.single()
            assertEquals("GET", req.method)
            assertEquals("$BASE/api/sessions/${GitHubPrFixtures.SESSION_ID}/pull-requests", req.url)
            assertEquals("Bearer test-id-token", req.authorization)
            assertFalse(req.url.contains("tenantId"))
        }

    @Test
    fun emptyList_isSuccess() =
        runTest {
            server.enqueue(StubResponse(200, emptyListJson()))
            val result = port.fetchSessionLinkedPullRequests(GitHubPrFixtures.EMPTY_SESSION_ID)
            assertEquals(GitHubPrResult.Success(emptyList<GitHubPullRequest>()), result)
        }

    @Test
    fun detailPayload_mapsFilesDiffsChecksAndReview() =
        runTest {
            server.enqueue(StubResponse(200, detailJson(mergeable = true, mergeBlockReason = "null")))
            val result = port.fetchSessionPullRequestDetail(GitHubPrFixtures.SESSION_ID, 42)
            assertTrue(result is GitHubPrResult.Success)
            val detail = (result as GitHubPrResult.Success).value
            assertEquals(GitHubPullRequestMergeability.Mergeable, detail.pullRequest.mergeability)
            assertEquals(listOf("README.md"), detail.pullRequest.files.map { it.path })
            assertEquals("new line", detail.diffs.single().hunks.single().lines.single { it.text == "new line" }.text)
            assertEquals("unit-tests", detail.checksAndReview.checks.runs.single().name)
            assertEquals(1, detail.checksAndReview.review.conversationCount)
            val req = server.requests.single()
            assertEquals("$BASE/api/sessions/${GitHubPrFixtures.SESSION_ID}/pull-requests/42", req.url)
        }

    @Test
    fun merge_postsEmptyBodyAndReturnsMergedPullRequest() =
        runTest {
            server.enqueue(StubResponse(200, mergeJson()))
            val result = port.mergePullRequest(GitHubPrFixtures.SESSION_ID, 42)
            assertTrue(result is GitHubPrResult.Success)
            assertEquals(GitHubPullRequestState.MERGED, (result as GitHubPrResult.Success).value.state)
            val req = server.requests.single()
            assertEquals("POST", req.method)
            assertEquals("$BASE/api/sessions/${GitHubPrFixtures.SESSION_ID}/pull-requests/42/merge", req.url)
            assertEquals("Bearer test-id-token", req.authorization)
        }

    @Test
    fun blockedMerge_refreshesDetailAndReturnsMergeBlocked() =
        runTest {
            server.enqueue(StubResponse(409, """{"error":"pull request is not mergeable"}"""))
            server.enqueue(
                StubResponse(
                    200,
                    detailJson(number = 43, mergeable = false, mergeBlockReason = "\"checks_failing\""),
                ),
            )
            val result = port.mergePullRequest(GitHubPrFixtures.SESSION_ID, 43)
            assertEquals(GitHubPrResult.MergeBlocked(GitHubMergeBlockReason.CHECKS_FAILING), result)
            assertEquals(2, server.requests.size)
            assertEquals("POST", server.requests[0].method)
            assertEquals("GET", server.requests[1].method)
        }

    @Test
    fun daemonErrors_areNeverASuccessfulPullRequest() =
        runTest {
            server.enqueue(StubResponse(401, """{"error":"unauthorized: dashboard auth required"}"""))
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID),
            )
            server.enqueue(StubResponse(404, """{"error":"unknown session"}"""))
            assertEquals(GitHubPrResult.NotFound, port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID))
            server.enqueue(StubResponse(404, """{"error":"unknown pull request"}"""))
            assertEquals(GitHubPrResult.NotFound, port.fetchPullRequest(GitHubPrFixtures.SESSION_ID, 99))
            server.enqueue(StubResponse(409, """{"error":"session has no bound repository"}"""))
            assertEquals(
                GitHubPrResult.NoBoundRepository,
                port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID),
            )
            server.enqueue(StubResponse(409, """{"error":"session has no head branch"}"""))
            assertEquals(GitHubPrResult.NoHeadBranch, port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID))
            server.enqueue(StubResponse(409, """{"error":"github app minting is not configured on the daemon"}"""))
            assertEquals(GitHubPrResult.NotConnected, port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID))
            server.enqueue(StubResponse(500, """{"error":"github request failed"}"""))
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO),
                port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID),
            )
        }

    @Test
    fun malformedPayload_isFailure() =
        runTest {
            server.enqueue(StubResponse(200, "not json"))
            assertTrue(port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID) is GitHubPrResult.Failure)
            server.enqueue(StubResponse(200, listJson().replace(GitHubPrFixtures.SESSION_ID, "other-session")))
            assertTrue(port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID) is GitHubPrResult.Failure)
        }

    @Test
    fun signedOut_isNotConfiguredAndNoRequestSent() =
        runTest {
            val signedOut = portWith(FirebaseIdTokenProvider { null })
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED),
                signedOut.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID),
            )
            assertTrue(server.requests.isEmpty())
        }

    private fun listJson(): String =
        """
        {"session_id":"${GitHubPrFixtures.SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","head_branch":"${GitHubPrFixtures.HEAD_BRANCH}","pull_requests":[${summaryJson()}]}
        """.trimIndent()

    private fun emptyListJson(): String =
        """
        {"session_id":"${GitHubPrFixtures.EMPTY_SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","head_branch":"${GitHubPrFixtures.HEAD_BRANCH}","pull_requests":[]}
        """.trimIndent()

    private fun summaryJson(
        number: Int = 42,
        state: String = "open",
    ): String =
        """{"number":$number,"title":"Ready","state":"$state","draft":false,"merged":false,"html_url":"https://github.com/shippopotamuslabs/enclave/pull/$number","author":"octocat","base_ref":"main","head_ref":"${GitHubPrFixtures.HEAD_BRANCH}","head_sha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}"""

    private fun detailJson(
        number: Int = 42,
        mergeable: Boolean,
        mergeBlockReason: String,
        state: String = "open",
        merged: Boolean = false,
    ): String {
        val diff = "@@ -1,3 +1,3 @@\\n # Enclave\\n-old line\\n+new line\\n"
        return """
            {"number":$number,"title":"Ready","state":"$state","draft":false,"merged":$merged,"html_url":"https://github.com/shippopotamuslabs/enclave/pull/$number","author":"octocat","base_ref":"main","head_ref":"${GitHubPrFixtures.HEAD_BRANCH}","head_sha":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","session_id":"${GitHubPrFixtures.SESSION_ID}","repo":"${GitHubPrFixtures.REPO_SLUG}","body":"Slice 1","body_truncated":false,"body_max_bytes":65536,"base_sha":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","mergeable":$mergeable,"mergeable_state":"clean","merge_block_reason":$mergeBlockReason,"checks":{"overall":"passing","available":true,"truncated":false,"runs":[{"name":"unit-tests","status":"completed","conclusion":"success"}]},"review":{"decision":"approved","conversation_count":1,"unresolved_conversation_count":0,"reviews":[]},"truncated":false,"file_max_bytes":65536,"total_max_bytes":524288,"files":[{"path":"README.md","old_path":null,"status":"modified","additions":1,"deletions":1,"binary":false,"diff":"$diff","truncated":false}]}
            """.trimIndent()
    }

    private fun mergeJson(): String =
        """
        {"ok":true,"merged":true,"sha":"cccccccccccccccccccccccccccccccccccccccc","message":"Pull Request successfully merged","pull_request":${detailJson(mergeable = false, mergeBlockReason = "\"already_merged\"", state = "merged", merged = true)}}
        """.trimIndent()

    private companion object {
        const val BASE = "https://daemon.example.com"
    }
}
