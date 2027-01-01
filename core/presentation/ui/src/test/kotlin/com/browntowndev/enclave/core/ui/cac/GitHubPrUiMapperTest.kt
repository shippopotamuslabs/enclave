package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.GitHubPullRequestState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GitHubPrUiMapperTest {
    @Test
    fun `merge ready fixture maps to ready merge and open header`() {
        val pullRequest = GitHubPrFixtures.mergeReadyPullRequest
        val header = pullRequest.toHeaderUi()
        assertEquals(pullRequest.title, header.title)
        assertEquals(GitHubPrLifecycleUi.Open, header.state)
        assertEquals(GitHubPrFixtures.REPO_SLUG, header.repoSlug)
        assertEquals(42, header.number)
        assertEquals(GitHubPrMergeContentUi.Ready, pullRequest.toMergeUi())
        val rows = pullRequest.files.map { file ->
            file.toRowUi(diff = GitHubPrFixtures.mergeReadyDiffs.firstOrNull { it.path == file.path })
        }
        assertEquals(2, rows.size)
        assertEquals(GitHubPrFileStatusUi.Added, rows.first().status)
    }

    @Test
    fun `blocked fixture maps to checks failing merge block`() {
        val merge = GitHubPrFixtures.mergeBlockedPullRequest.toMergeUi()
        assertEquals(
            GitHubPrMergeContentUi.Blocked(GitHubPrMergeBlockReasonUi.ChecksFailing),
            merge,
        )
    }

    @Test
    fun `merged pull request maps to already merged block`() {
        val merged =
            GitHubPrFixtures.mergeReadyPullRequest.copy(state = GitHubPullRequestState.MERGED)
        assertEquals(
            GitHubPrMergeContentUi.Blocked(GitHubPrMergeBlockReasonUi.AlreadyMerged),
            merged.toMergeUi(),
        )
        assertEquals(GitHubPrLifecycleUi.Merged, merged.toHeaderUi().state)
    }

    @Test
    fun `checks review and diffs map from fixtures`() {
        val passing = GitHubPrFixtures.passingChecksAndReview
        assertEquals(GitHubPrChecksOverallUi.Passing, passing.checks.toUi().overall)
        assertEquals(GitHubPrReviewDecisionUi.Approved, passing.review.toUi().decision)
        val failing = GitHubPrFixtures.failingChecksAndReview
        assertEquals(GitHubPrChecksOverallUi.Failing, failing.checks.toUi().overall)
        assertEquals(GitHubPrReviewDecisionUi.ChangesRequested, failing.review.toUi().decision)
        val rows = GitHubPrFixtures.mergeReadyPullRequest.files.map { file ->
            file.toRowUi(
                diff = GitHubPrFixtures.mergeReadyDiffs.firstOrNull { it.path == file.path },
                expanded = true,
            )
        }
        assertEquals(2, rows.size)
        assertTrue(rows[1].truncated)
        assertEquals(GitHubPrDiffLineKindUi.Added, rows[0].hunks.first().lines.first().kind)
        assertEquals(GitHubPrDiffLineKindUi.Removed, rows[1].hunks.first().lines[1].kind)
        // Line numbers derive from the hunk headers (ENC-1427).
        val removed = rows[1].hunks.first().lines[1]
        assertEquals(2, removed.oldLineNumber)
        assertEquals(null, removed.newLineNumber)
    }
}
