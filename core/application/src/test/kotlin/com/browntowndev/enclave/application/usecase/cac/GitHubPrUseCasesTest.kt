package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeGitHubPrPort
import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.GitHubMergeBlockReason
import com.browntowndev.enclave.domain.model.cac.GitHubPrResult
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequest
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestRef
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GitHubPrUseCasesTest {
    private val port = FakeGitHubPrPort()
    private val fetchSession = FetchSessionLinkedPullRequestsUseCase(port)
    private val list = ListGitHubPullRequestsUseCase(port)
    private val fetch = FetchGitHubPullRequestUseCase(port)
    private val diffs = FetchGitHubPullRequestFileDiffsUseCase(port)
    private val checks = FetchGitHubPullRequestChecksAndReviewUseCase(port)
    private val merge = MergeGitHubPullRequestUseCase(port)

    @Test
    fun `session list fetch diffs and checks succeed against fixtures`() =
        runTest {
            val session = fetchSession("  ${GitHubPrFixtures.SESSION_ID}  ")
            assertEquals(
                GitHubPrResult.Success(listOf(GitHubPrFixtures.mergeReadyPullRequest)),
                session,
            )
            assertEquals(
                GitHubPrResult.Success(emptyList<GitHubPullRequest>()),
                fetchSession(GitHubPrFixtures.EMPTY_SESSION_ID),
            )

            val listed = list("  ${GitHubPrFixtures.REPO_SLUG}  ", "  ${GitHubPrFixtures.HEAD_BRANCH}  ")
            assertTrue(listed is GitHubPrResult.Success)
            assertEquals(2, (listed as GitHubPrResult.Success).value.size)

            assertEquals(
                GitHubPrResult.Success(GitHubPrFixtures.mergeReadyPullRequest),
                fetch(GitHubPrFixtures.mergeReadyRef),
            )
            assertEquals(
                GitHubPrResult.Success(GitHubPrFixtures.mergeReadyDiffs),
                diffs(GitHubPrFixtures.mergeReadyRef),
            )
            assertEquals(
                GitHubPrResult.Success(GitHubPrFixtures.passingChecksAndReview),
                checks(GitHubPrFixtures.mergeReadyRef),
            )
        }

    @Test
    fun `blank or malformed inputs return InvalidInput`() =
        runTest {
            assertEquals(GitHubPrResult.InvalidInput, fetchSession("  "))
            assertEquals(GitHubPrResult.InvalidInput, list("not-a-slug", "branch"))
            assertEquals(GitHubPrResult.InvalidInput, list(GitHubPrFixtures.REPO_SLUG, " "))
            val badRef = GitHubPullRequestRef("owner/repo", 0)
            assertEquals(GitHubPrResult.InvalidInput, fetch(badRef))
            assertEquals(GitHubPrResult.InvalidInput, diffs(badRef))
            assertEquals(GitHubPrResult.InvalidInput, checks(badRef))
            assertEquals(GitHubPrResult.InvalidInput, merge(badRef))
        }

    @Test
    fun `unknown session or pull request returns NotFound`() =
        runTest {
            assertEquals(GitHubPrResult.NotFound, fetchSession("missing-session"))
            val missing = GitHubPullRequestRef(GitHubPrFixtures.REPO_SLUG, 99)
            assertEquals(GitHubPrResult.NotFound, fetch(missing))
            assertEquals(GitHubPrResult.NotFound, diffs(missing))
            assertEquals(GitHubPrResult.NotFound, checks(missing))
            assertEquals(GitHubPrResult.NotFound, merge(missing))
        }

    @Test
    fun `merge succeeds when GitHub reports mergeable and refuses blocked rules`() =
        runTest {
            val merged = merge(GitHubPrFixtures.mergeReadyRef)
            assertTrue(merged is GitHubPrResult.Success)
            assertEquals(GitHubPullRequestState.MERGED, (merged as GitHubPrResult.Success).value.state)

            assertEquals(
                GitHubPrResult.MergeBlocked(GitHubMergeBlockReason.CHECKS_FAILING),
                merge(GitHubPrFixtures.mergeBlockedRef),
            )
            val stillOpen = fetch(GitHubPrFixtures.mergeBlockedRef) as GitHubPrResult.Success
            assertEquals(GitHubPullRequestState.OPEN, stillOpen.value.state)
        }

    @Test
    fun `port failures pass through every use case`() =
        runTest {
            port.failWith = CacConnectionDiagnostic.UNAUTHORIZED
            assertEquals(GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), fetchSession(GitHubPrFixtures.SESSION_ID))
            assertEquals(
                GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED),
                list(GitHubPrFixtures.REPO_SLUG, GitHubPrFixtures.HEAD_BRANCH),
            )
            assertEquals(GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), fetch(GitHubPrFixtures.mergeReadyRef))
            assertEquals(GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), diffs(GitHubPrFixtures.mergeReadyRef))
            assertEquals(GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), checks(GitHubPrFixtures.mergeReadyRef))
            assertEquals(GitHubPrResult.Failure(CacConnectionDiagnostic.UNAUTHORIZED), merge(GitHubPrFixtures.mergeReadyRef))
        }

    @Test
    fun `disconnected GitHub returns NotConnected`() =
        runTest {
            port.notConnected = true
            assertEquals(GitHubPrResult.NotConnected, fetchSession(GitHubPrFixtures.SESSION_ID))
            assertEquals(GitHubPrResult.NotConnected, merge(GitHubPrFixtures.mergeReadyRef))
        }
}
