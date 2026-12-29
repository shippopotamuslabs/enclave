package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.core.infrastructure.data.remote.telemetry.FirebaseIdTokenProvider
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestMergeability
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestRef
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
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
            CacEndpointResolver(
                provider,
                CacGatewayUrlProvider { BASE },
                CacDaemonOverrideProvider { null },
            ),
        )

    private val port = portWith(FirebaseIdTokenProvider { "test-id-token" })
    private val mergeReadyRef = GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, 42)
    private val mergeBlockedRef = GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, 43)
    private val missingRef = GitHubSessionPullRequestRef(GitHubPrFixtures.SESSION_ID, 99)

    @Test
    fun listPayload_mapsSummariesAndSendsBearerWithoutTenantQuery() =
        runTest {
            server.enqueue(StubResponse(200, listJson(summaryJson())))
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
            val result = port.fetchSessionPullRequestDetail(mergeReadyRef)
            assertTrue(result is GitHubPrResult.Success)
            val detail = (result as GitHubPrResult.Success).value
            assertEquals(GitHubPullRequestMergeability.Mergeable, detail.pullRequest.mergeability)
            assertEquals(listOf("README.md"), detail.pullRequest.files.map { it.path })
            assertEquals(
                "new line",
                detail.diffs
                    .single()
                    .hunks
                    .single()
                    .lines
                    .single { it.text == "new line" }
                    .text,
            )
            assertEquals(
                "unit-tests",
                detail.checksAndReview.checks.runs
                    .single()
                    .name,
            )
            assertEquals(1, detail.checksAndReview.review.conversationCount)
            val req = server.requests.single()
            assertEquals("$BASE/api/sessions/${GitHubPrFixtures.SESSION_ID}/pull-requests/42", req.url)
        }

    @Test
    fun merge_postsEmptyBodyAndReturnsMergedPullRequest() =
        runTest {
            server.enqueue(StubResponse(200, mergeJson()))
            val result = port.mergePullRequest(mergeReadyRef)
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
            val result = port.mergePullRequest(mergeBlockedRef)
            assertEquals(GitHubPrResult.MergeBlocked(GitHubMergeBlockReason.CHECKS_FAILING), result)
            assertEquals(2, server.requests.size)
            assertEquals("POST", server.requests[0].method)
            assertEquals("GET", server.requests[1].method)
        }

    @Test
    fun daemonErrors_areNeverASuccessfulPullRequest() =
        runTest {
            server.enqueue(StubResponse(401, """{"error":"unauthorized: dashboard auth required"}"""))
            server.enqueue(StubResponse(401, """{"error":"unauthorized: dashboard auth required"}"""))
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED, OperationErrorType.AUTH_UNAUTHENTICATED),
                port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID),
            )
            server.enqueue(StubResponse(404, """{"error":"unknown session"}"""))
            assertEquals(GitHubPrResult.NotFound, port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID))
            server.enqueue(StubResponse(404, """{"error":"unknown pull request"}"""))
            assertEquals(GitHubPrResult.NotFound, port.fetchPullRequest(missingRef))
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
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.HTTP_5XX),
                port.fetchSessionLinkedPullRequests(GitHubPrFixtures.SESSION_ID),
            )
            server.enqueue(StubResponse(429, """{"error":"rate limited"}"""))
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO, OperationErrorType.RATE_LIMITED),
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

    private companion object {
        const val BASE = "https://daemon.example.com"
    }
}
