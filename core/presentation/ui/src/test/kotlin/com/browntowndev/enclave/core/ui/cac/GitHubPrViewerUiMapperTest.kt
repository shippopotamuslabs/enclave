package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.GitHubSessionPullRequestDetail
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GitHubPrViewerUiMapperTest {
    @Test
    fun mergeReadyDetail_mapsHeaderChecksReviewAndEnabledMerge() {
        val ui = mergeReadyDetail().toViewerUi(expandedPaths = setOf("README.md"))
        assertEquals(GitHubPrFixtures.mergeReadyPullRequest.title, ui.header.title)
        assertEquals(GitHubPrChecksOverallUi.Passing, ui.checks.overall)
        assertEquals(GitHubPrReviewDecisionUi.Approved, ui.review.decision)
        assertEquals(GitHubPrMergeContentUi.Ready, ui.merge)
        assertEquals(2, ui.files.size)
        assertTrue(ui.diffs.single { it.path == "README.md" }.expanded)
        assertFalse(ui.truncated)
    }

    @Test
    fun checksFailingDetail_mapsBlockedMergeAndFailingChecks() {
        val ui = checksFailingDetail().toViewerUi()
        assertEquals(GitHubPrChecksOverallUi.Failing, ui.checks.overall)
        assertEquals(
            GitHubPrMergeContentUi.Blocked(GitHubPrMergeBlockReasonUi.ChecksFailing),
            ui.merge,
        )
        assertEquals(GitHubPrReviewDecisionUi.ChangesRequested, ui.review.decision)
    }
}

internal fun mergeReadyDetail(): GitHubSessionPullRequestDetail =
    GitHubSessionPullRequestDetail(
        pullRequest = GitHubPrFixtures.mergeReadyPullRequest,
        diffs = GitHubPrFixtures.mergeReadyDiffs,
        checksAndReview = GitHubPrFixtures.passingChecksAndReview,
    )

internal fun checksFailingDetail(): GitHubSessionPullRequestDetail =
    GitHubSessionPullRequestDetail(
        pullRequest = GitHubPrFixtures.mergeBlockedPullRequest,
        diffs = GitHubPrFixtures.mergeReadyDiffs,
        checksAndReview = GitHubPrFixtures.failingChecksAndReview,
    )
