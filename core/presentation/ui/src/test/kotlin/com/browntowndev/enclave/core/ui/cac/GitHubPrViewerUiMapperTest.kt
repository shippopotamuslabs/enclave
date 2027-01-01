package com.browntowndev.enclave.core.ui.cac

import com.browntowndev.enclave.core.testing.GitHubPrFixtures
import com.browntowndev.enclave.domain.model.cac.GitHubFileDiff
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
        assertEquals(2, ui.rows.size)
        assertTrue(ui.rows.single { it.path == "README.md" }.expanded)
        assertFalse(ui.truncated)
    }

    @Test
    fun rows_join_file_facts_with_diff_hunks() {
        val ui = mergeReadyDetail().toViewerUi(expandedPaths = setOf("README.md"))
        val readme = ui.rows.single { it.path == "README.md" }
        assertEquals("README.md", readme.fileName)
        assertEquals(null, readme.directory)
        assertEquals(GitHubPrFileStatusUi.Modified, readme.status)
        assertEquals(2, readme.additions)
        assertEquals(1, readme.deletions)
        assertTrue(readme.truncated)
        assertEquals(1, readme.hunks.size)

        val added = ui.rows.single { it.path == "core/domain/GitHubPullRequest.kt" }
        assertEquals("GitHubPullRequest.kt", added.fileName)
        assertEquals("core/domain", added.directory)
        assertEquals(GitHubPrFileStatusUi.Added, added.status)
        assertEquals(12, added.additions)
        assertFalse(added.expanded)
    }

    @Test
    fun orphan_diff_without_file_entry_appends_a_modified_row() {
        val detail =
            mergeReadyDetail().copy(
                diffs =
                    GitHubPrFixtures.mergeReadyDiffs +
                        GitHubFileDiff(path = "orphan.kt", hunks = emptyList(), truncated = false),
            )
        val ui = detail.toViewerUi()
        assertEquals(3, ui.rows.size)
        val orphan = ui.rows.last()
        assertEquals("orphan.kt", orphan.path)
        assertEquals(GitHubPrFileStatusUi.Modified, orphan.status)
        assertEquals(0, orphan.additions)
        assertEquals(0, orphan.deletions)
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
